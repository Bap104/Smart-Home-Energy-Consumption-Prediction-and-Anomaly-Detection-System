import json
import os
import re
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Dict, List, Optional, Tuple

import pymysql
import redis
import requests

from app.config import settings
from app.services.docker_client import get_container_states

TABLES = [
    "house",
    "plug",
    "house_pred_arima",
    "house_pred_debs2014",
    "plug_pred_debs2014",
    "house_pred_mangal",
    "config",
]


def get_mysql_conn():
    return pymysql.connect(
        host=settings.db_host,
        port=settings.db_port,
        user=settings.db_user,
        password=settings.db_password,
        database=settings.db_name,
        charset="utf8mb4",
        connect_timeout=3,
        read_timeout=5,
        write_timeout=5,
        cursorclass=pymysql.cursors.DictCursor,
    )


def get_redis_client():
    return redis.Redis(
        host=settings.redis_host,
        port=settings.redis_port,
        decode_responses=True,
        socket_connect_timeout=3,
        socket_timeout=3,
    )


def _rmq_get(path: str) -> Tuple[bool, Any, Optional[str]]:
    url = f"http://{settings.rabbitmq_host}:{settings.rabbitmq_mgmt_port}/api{path}"
    try:
        resp = requests.get(
            url,
            auth=(settings.rabbitmq_user, settings.rabbitmq_password),
            timeout=3.0,
        )
        if resp.status_code == 200:
            return True, resp.json(), None
        return False, None, f"HTTP {resp.status_code}"
    except Exception as exc:
        return False, None, str(exc)


def read_env_speedup() -> float:
    env_path = Path(settings.env_file_path)
    if env_path.exists():
        for line in env_path.read_text(encoding="utf-8", errors="replace").splitlines():
            stripped = line.strip()
            if stripped.startswith("DEBS_SPEEDUP="):
                try:
                    return float(stripped.split("=", 1)[1].strip())
                except ValueError:
                    pass
    return settings.debs_speedup


def write_env_speedup(new_speedup: float) -> None:
    env_path = Path(settings.env_file_path)
    if not env_path.exists():
        raise FileNotFoundError(f"Không tìm thấy tệp cấu hình môi trường: {env_path}")
    lines = env_path.read_text(encoding="utf-8", errors="replace").splitlines()
    found = False
    new_lines = []
    for line in lines:
        if line.strip().startswith("DEBS_SPEEDUP="):
            new_lines.append(f"DEBS_SPEEDUP={new_speedup}")
            found = True
        else:
            new_lines.append(line)
    if not found:
        new_lines.append(f"DEBS_SPEEDUP={new_speedup}")
    env_path.write_text("\n".join(new_lines) + "\n", encoding="utf-8")


def read_sender_status_file() -> Dict[str, Any]:
    path = Path(settings.log_dir) / "sender-status.json"
    if not path.exists():
        return {}
    try:
        return json.loads(path.read_text(encoding="utf-8"))
    except Exception:
        return {}


def _map_container_status(
    container_info: Optional[Dict[str, Any]],
    live_ok: Optional[bool] = None,
    has_recent_error: bool = False,
) -> Tuple[str, str]:
    """Return (Vietnamese status label, detail text) using live probes & container states."""
    if live_ok is True:
        if has_recent_error:
            return "Có lỗi", "Dịch vụ phản hồi nhưng phát hiện lỗi trong log gần đây"
        return "Đang hoạt động", "Kết nối trực tiếp ổn định"
    if live_ok is False:
        if container_info:
            state = container_info.get("state", "")
            health = container_info.get("health")
            if state == "running" and health == "starting":
                return "Đang khởi động", container_info.get("status_text", "Đang khởi động")
            if state in ("exited", "dead", "created"):
                return "Không hoạt động", container_info.get("status_text", "Container đã dừng")
            if health == "unhealthy":
                return "Có lỗi", container_info.get("status_text", "Healthcheck thất bại")
        return "Mất kết nối", "Không thể kết nối tới dịch vụ"

    if container_info:
        state = container_info.get("state", "")
        health = container_info.get("health")
        status_text = container_info.get("status_text", "")
        if state == "running":
            if health == "starting":
                return "Đang khởi động", status_text
            if health == "unhealthy":
                return "Có lỗi", status_text
            if has_recent_error:
                return "Có lỗi", "Container đang chạy nhưng có lỗi trong log"
            return "Đang hoạt động", status_text
        if state == "restarting":
            return "Đang khởi động", status_text
        if state in ("exited", "dead", "created", "paused"):
            return "Không hoạt động", status_text
    return "Không hoạt động", "Chưa phát hiện tiến trình đang chạy"


def _tail_has_error(service_name: str, tail_lines: int = 30) -> bool:
    log_path = Path(settings.log_dir) / f"{service_name}.log"
    if not log_path.exists():
        return False
    try:
        lines = log_path.read_text(encoding="utf-8", errors="replace").splitlines()[-tail_lines:]
        for line in reversed(lines):
            if " ERROR " in line or " - ERROR - " in line:
                return True
        return False
    except Exception:
        return False


def get_system_overview() -> Dict[str, Any]:
    containers = get_container_states(settings.docker_socket)

    # Probe MySQL
    mysql_ok = False
    mysql_detail = ""
    try:
        conn = get_mysql_conn()
        with conn.cursor() as cur:
            cur.execute("SELECT 1 AS ok")
            cur.fetchone()
        conn.close()
        mysql_ok = True
    except Exception as exc:
        mysql_detail = str(exc)

    # Probe Redis
    redis_ok = False
    redis_detail = ""
    try:
        r = get_redis_client()
        redis_ok = bool(r.ping())
    except Exception as exc:
        redis_detail = str(exc)

    # Probe RabbitMQ
    rmq_ok, rmq_overview, rmq_err = _rmq_get("/overview")
    _, queues_data, _ = _rmq_get("/queues")
    queue_consumers: Dict[str, int] = {}
    if isinstance(queues_data, list):
        for q in queues_data:
            queue_consumers[q.get("name", "")] = int(q.get("consumers", 0))

    # Probe Grafana
    grafana_ok = False
    try:
        g_resp = requests.get(f"{settings.grafana_url}/api/health", timeout=2.5)
        grafana_ok = g_resp.status_code == 200
    except Exception:
        grafana_ok = False

    # Sender runtime check
    sender_file = read_sender_status_file()
    sender_c = containers.get("smarthome-sender")
    if sender_c and sender_c.get("state") == "running":
        sender_status, sender_detail = _map_container_status(sender_c, None, _tail_has_error("sender"))
    elif sender_file.get("running") is True:
        sender_status, sender_detail = "Đang hoạt động", f"Đang phát (speedup={sender_file.get('speedup')}x)"
    elif sender_file.get("finished") is True:
        sender_status, sender_detail = "Không hoạt động", "Đã phát xong tập dữ liệu"
    else:
        sender_status, sender_detail = "Không hoạt động", "Chưa chạy (khởi chạy qua stream.sh hoặc Portal)"

    def worker_entry(key: str, label: str, container_name: str, queue_hint: Optional[str] = None) -> Dict[str, Any]:
        c_info = containers.get(container_name)
        has_err = _tail_has_error(key)
        # If docker socket unavailable, infer activity via RabbitMQ consumer or fresh log
        live_hint = None
        if c_info is None and queue_hint and rmq_ok:
            if queue_consumers.get(queue_hint, 0) > 0:
                live_hint = True
        status, detail = _map_container_status(c_info, live_hint, has_err)
        return {
            "id": key,
            "name": label,
            "status": status,
            "detail": detail,
            "consumers": queue_consumers.get(queue_hint) if queue_hint else None,
        }

    mysql_status, mysql_msg = _map_container_status(containers.get("smarthome-mysql"), mysql_ok)
    if not mysql_ok and mysql_detail:
        mysql_msg = mysql_detail
    redis_status, redis_msg = _map_container_status(containers.get("smarthome-redis"), redis_ok)
    if not redis_ok and redis_detail:
        redis_msg = redis_detail
    rmq_status, rmq_msg = _map_container_status(containers.get("smarthome-rabbitmq"), rmq_ok)
    if not rmq_ok and rmq_err:
        rmq_msg = rmq_err
    graf_status, graf_msg = _map_container_status(containers.get("smarthome-grafana"), grafana_ok)

    components = [
        {"id": "mysql", "name": "MySQL 8.0", "status": mysql_status, "detail": mysql_msg},
        {"id": "redis", "name": "Redis Cache", "status": redis_status, "detail": redis_msg},
        {"id": "rabbitmq", "name": "RabbitMQ Broker", "status": rmq_status, "detail": rmq_msg},
        {"id": "grafana", "name": "Grafana Dashboard", "status": graf_status, "detail": graf_msg},
        {"id": "sender", "name": "Sender", "status": sender_status, "detail": sender_detail},
        worker_entry("aggregator", "Aggregator", "smarthome-aggregator", "measurement"),
        worker_entry("predictor", "Predictor DEBS 2014", "smarthome-predictor", "houseAvgMeasurement"),
        worker_entry("predictor-mangal", "Predictor Mangal", "smarthome-predictor-mangal", "houseAvgMeasurementMangal"),
        worker_entry("arima-worker", "ARIMA Worker", "smarthome-arima-worker", None),
        worker_entry("anomaly-detection", "Anomaly Detection", "smarthome-anomaly-detection", "measurementToCheckAnomaly"),
    ]

    return {
        "components": components,
        "rabbitmq_overview": {
            "connected": rmq_ok,
            "version": rmq_overview.get("rabbitmq_version") if isinstance(rmq_overview, dict) else None,
            "queue_totals": rmq_overview.get("queue_totals") if isinstance(rmq_overview, dict) else None,
            "object_totals": rmq_overview.get("object_totals") if isinstance(rmq_overview, dict) else None,
        },
        "checked_at": datetime.now(timezone.utc).isoformat(),
    }


def get_mysql_summary() -> Dict[str, Any]:
    conn = get_mysql_conn()
    try:
        table_stats = []
        with conn.cursor() as cur:
            for tbl in TABLES:
                cur.execute(f"SELECT COUNT(*) AS cnt FROM `{tbl}`")
                cnt = int(cur.fetchone()["cnt"])
                last_updated = None
                if tbl != "config":
                    cur.execute(f"SELECT MAX(updated_at) AS max_upd FROM `{tbl}`")
                    row = cur.fetchone()
                    if row and row["max_upd"]:
                        last_updated = row["max_upd"].isoformat()
                table_stats.append({
                    "table": tbl,
                    "row_count": cnt,
                    "last_updated": last_updated,
                })

            cur.execute(
                """
                SELECT
                    h.house_id,
                    h.window_size,
                    h.slice,
                    h.start_time,
                    ROUND(h.avg_load, 3) AS actual_load,
                    ROUND(d.avg_load, 3) AS debs2014_pred,
                    ROUND(m.avg_load, 3) AS mangal_pred,
                    ROUND(m.weight, 4) AS mangal_weight,
                    ROUND(a.avg_load, 3) AS arima_pred
                FROM house h
                LEFT JOIN house_pred_debs2014 d
                    ON h.house_id = d.house_id AND h.window_size = d.window_size AND h.slice = d.slice
                LEFT JOIN house_pred_mangal m
                    ON h.house_id = m.house_id AND h.window_size = m.window_size AND h.slice = m.slice
                LEFT JOIN house_pred_arima a
                    ON h.house_id = a.house_id AND h.window_size = a.window_size AND h.slice = a.slice
                ORDER BY h.slice DESC, h.house_id ASC
                LIMIT 20
                """
            )
            comparisons = []
            for r in cur.fetchall():
                r["start_time"] = r["start_time"].isoformat() if r["start_time"] else None
                comparisons.append(r)

            cur.execute(
                """
                SELECT
                    (SELECT ROUND(AVG(ABS(h.avg_load - p.avg_load)), 2)
                     FROM house h JOIN house_pred_debs2014 p
                       ON h.house_id=p.house_id AND h.window_size=p.window_size AND h.start_time=p.start_time) AS mae_debs2014,
                    (SELECT ROUND(AVG(ABS(h.avg_load - p.avg_load)), 2)
                     FROM house h JOIN house_pred_mangal p
                       ON h.house_id=p.house_id AND h.window_size=p.window_size AND h.start_time=p.start_time) AS mae_mangal,
                    (SELECT ROUND(AVG(ABS(h.avg_load - p.avg_load)), 2)
                     FROM house h JOIN house_pred_arima p
                       ON h.house_id=p.house_id AND h.window_size=p.window_size AND h.start_time=p.start_time) AS mae_arima
                """
            )
            mae = cur.fetchone()

        return {
            "connected": True,
            "database": settings.db_name,
            "host": settings.db_host,
            "port": settings.db_port,
            "tables": table_stats,
            "comparisons": comparisons,
            "mae": mae,
        }
    finally:
        conn.close()


def get_redis_summary(pattern: str = "*", limit: int = 80) -> Dict[str, Any]:
    r = get_redis_client()
    pong = r.ping()
    info = r.info("memory")
    dbsize = r.dbsize()

    house_count = 0
    plug_count = 0
    for _ in r.scan_iter(match="house/*", count=1000):
        house_count += 1
    for _ in r.scan_iter(match="plug/*", count=1000):
        plug_count += 1

    safe_pattern = pattern.strip() or "*"
    matched_keys: List[Dict[str, Any]] = []
    for k in r.scan_iter(match=safe_pattern, count=500):
        matched_keys.append({"key": k, "value": r.get(k)})
        if len(matched_keys) >= max(1, min(limit, 200)):
            break

    return {
        "connected": bool(pong),
        "host": settings.redis_host,
        "port": settings.redis_port,
        "total_keys": dbsize,
        "house_keys": house_count,
        "plug_keys": plug_count,
        "used_memory_human": info.get("used_memory_human"),
        "pattern": safe_pattern,
        "keys": matched_keys,
    }


def get_rabbitmq_summary() -> Dict[str, Any]:
    ok_q, queues, q_err = _rmq_get("/queues")
    ok_e, exchanges, _ = _rmq_get("/exchanges")
    q_list = []
    if ok_q and isinstance(queues, list):
        for q in queues:
            q_list.append({
                "name": q.get("name"),
                "durable": q.get("durable"),
                "messages": q.get("messages", 0),
                "messages_ready": q.get("messages_ready", 0),
                "consumers": q.get("consumers", 0),
                "state": q.get("state"),
            })
    ex_list = []
    if ok_e and isinstance(exchanges, list):
        for ex in exchanges:
            name = ex.get("name", "")
            if name and not name.startswith("amq."):
                ex_list.append({
                    "name": name,
                    "type": ex.get("type"),
                    "durable": ex.get("durable"),
                })
    return {
        "connected": ok_q,
        "error": q_err,
        "queues": q_list,
        "exchanges": ex_list,
    }


def get_sender_summary() -> Dict[str, Any]:
    conn = get_mysql_conn()
    try:
        with conn.cursor() as cur:
            cur.execute("SELECT value FROM config WHERE id = 'checkpoint'")
            row = cur.fetchone()
            checkpoint = int(row["value"]) if row and row["value"] is not None else 0
    finally:
        conn.close()

    csv_path = Path(settings.debs_data_file)
    file_size = csv_path.stat().st_size if csv_path.exists() else 0
    progress_pct = round((checkpoint / file_size) * 100.0, 2) if file_size > 0 else 0.0

    containers = get_container_states(settings.docker_socket)
    sender_c = containers.get("smarthome-sender")
    status_file = read_sender_status_file()

    is_running = False
    if sender_c is not None:
        is_running = sender_c.get("state") == "running"
    elif status_file.get("running") is True:
        is_running = True

    configured_speedup = read_env_speedup()
    active_speedup = status_file.get("speedup") if is_running else None
    restart_required = bool(
        is_running and active_speedup is not None and abs(float(active_speedup) - float(configured_speedup)) > 1e-9
    )

    return {
        "running": is_running,
        "finished": bool(status_file.get("finished", False)) and not is_running,
        "checkpoint": checkpoint,
        "file_path": str(csv_path),
        "file_size": file_size,
        "progress_pct": min(100.0, progress_pct),
        "configured_speedup": configured_speedup,
        "active_speedup": active_speedup,
        "restart_required": restart_required,
        "sent_count": status_file.get("sentCount", 0),
        "docker_control_available": os.path.exists(settings.docker_socket),
        "updated_at": status_file.get("updatedAt"),
    }


def reset_checkpoint_safely() -> int:
    summary = get_sender_summary()
    if summary["running"]:
        raise RuntimeError(
            "Sender đang hoạt động! Không thể reset checkpoint đồng thời với tiến trình Sender đang chạy."
        )
    conn = get_mysql_conn()
    try:
        with conn.cursor() as cur:
            cur.execute("UPDATE config SET value = '0' WHERE id = 'checkpoint'")
        conn.commit()
    finally:
        conn.close()
    return summary["checkpoint"]


def get_arima_params() -> Dict[str, List[int]]:
    conn = get_mysql_conn()
    try:
        with conn.cursor() as cur:
            cur.execute("SELECT value FROM config WHERE id = 'arima_params'")
            row = cur.fetchone()
            if not row or not row["value"]:
                return {}
            return json.loads(row["value"])
    finally:
        conn.close()


def update_arima_param(house_id: int, order: List[int]) -> Dict[str, List[int]]:
    if not (0 <= house_id <= 39):
        raise ValueError("Mã nhà (house_id) phải nằm trong khoảng 0 đến 39.")
    if not isinstance(order, list) or len(order) != 3 or not all(isinstance(x, int) and 0 <= x <= 10 for x in order):
        raise ValueError("Tham số ARIMA phải là mảng 3 số nguyên không âm [p, d, q] với mỗi giá trị từ 0 đến 10.")

    conn = get_mysql_conn()
    try:
        with conn.cursor() as cur:
            cur.execute("SELECT value FROM config WHERE id = 'arima_params'")
            row = cur.fetchone()
            params = json.loads(row["value"]) if row and row["value"] else {}
            params[str(house_id)] = order
            cur.execute("UPDATE config SET value = %s WHERE id = 'arima_params'", (json.dumps(params),))
        conn.commit()
        return params
    finally:
        conn.close()


_LOG_LINE_RE = re.compile(r"^(\d{4}-\d{2}-\d{2}\s+\d{2}:\d{2}:\d{2})\s+\[.*?\]\s+(\w+)\s+\S+\s+-\s+(\{.*\})$")


def get_anomaly_events(limit: int = 100) -> Dict[str, Any]:
    log_path = Path(settings.log_dir) / "anomaly-detection.log"
    events: List[Dict[str, Any]] = []
    raw_lines: List[str] = []
    if log_path.exists():
        lines = log_path.read_text(encoding="utf-8", errors="replace").splitlines()
        raw_lines = lines[-100:]
        for line in reversed(lines):
            m = _LOG_LINE_RE.match(line.strip())
            if m:
                logged_at, level, json_str = m.groups()
                try:
                    payload = json.loads(json_str)
                    ts_stop = payload.get("ts_stop")
                    data_time = (
                        datetime.fromtimestamp(ts_stop, tz=timezone.utc).strftime("%Y-%m-%d %H:%M:%S UTC")
                        if ts_stop is not None
                        else None
                    )
                    events.append({
                        "logged_at": logged_at,
                        "level": level,
                        "houseId": payload.get("houseId"),
                        "percentage": round(float(payload.get("percentage", 0.0)), 2),
                        "oldPercentage": (
                            round(float(payload["oldPercentage"]), 2)
                            if payload.get("oldPercentage") is not None
                            else None
                        ),
                        "cntPlugGreaterThanGlobal": payload.get("cntPlugGreaterThanGlobal"),
                        "cntPlugInHouse": payload.get("cntPlugInHouse"),
                        "ts_stop": ts_stop,
                        "data_time": data_time,
                    })
                except Exception:
                    continue
            if len(events) >= limit:
                break

    return {
        "log_file_exists": log_path.exists(),
        "total_events_returned": len(events),
        "events": events,
        "raw_lines": list(reversed(raw_lines[-40:])),
    }


def get_service_logs(service: str = "aggregator", level: str = "ALL", limit: int = 120) -> Dict[str, Any]:
    allowed = {
        "sender",
        "aggregator",
        "predictor",
        "predictor-mangal",
        "arima-worker",
        "anomaly-detection",
        "management-audit",
    }
    if service not in allowed:
        raise ValueError("Tên dịch vụ log không hợp lệ.")
    log_path = Path(settings.log_dir) / f"{service}.log"
    if not log_path.exists():
        return {"service": service, "exists": False, "lines": []}

    lines = log_path.read_text(encoding="utf-8", errors="replace").splitlines()
    if level == "ERROR":
        lines = [ln for ln in lines if " ERROR " in ln or " - ERROR - " in ln or " WARN " in ln or " - WARNING - " in ln]
    return {
        "service": service,
        "exists": True,
        "lines": list(reversed(lines[-limit:])),
    }
