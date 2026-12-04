#!/usr/bin/env python3
"""
End-to-end verification script for Smart Home Energy System (stdlib only).
Checks MySQL (7 tables), Redis, RabbitMQ, Grafana, Management Portal, and logs.
"""
import base64
import http.cookiejar
import json
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path


def load_env(env_path: Path) -> dict:
    env = {}
    for line in env_path.read_text(encoding="utf-8").splitlines():
        line = line.strip()
        if line and not line.startswith("#") and "=" in line:
            k, v = line.split("=", 1)
            env[k.strip()] = v.strip()
    return env


def basic_auth_header(user: str, password: str) -> str:
    token = base64.b64encode(f"{user}:{password}".encode("utf-8")).decode("ascii")
    return f"Basic {token}"


def http_get_json(url: str, headers: dict = None, opener=None):
    req = urllib.request.Request(url, headers=headers or {}, method="GET")
    open_fn = opener.open if opener else urllib.request.urlopen
    with open_fn(req, timeout=8) as resp:
        return resp.status, json.loads(resp.read().decode("utf-8"))


def main():
    root = Path(__file__).resolve().parents[2]
    env = load_env(root / ".env")

    mgmt_port = env.get("MANAGEMENT_PORT", "8080")
    grafana_port = env.get("GRAFANA_PORT", "3003")
    rmq_mgmt_port = env.get("RABBITMQ_MANAGEMENT_PORT", "15673")

    base_portal = f"http://127.0.0.1:{mgmt_port}"
    base_grafana = f"http://127.0.0.1:{grafana_port}"
    base_rmq = f"http://127.0.0.1:{rmq_mgmt_port}"

    print("[1/5] Verifying Grafana API & Provisioning...")
    st, g_health = http_get_json(f"{base_grafana}/api/health")
    assert st == 200 and g_health.get("database") == "ok", f"Grafana health failed: {g_health}"
    g_headers = {"Authorization": basic_auth_header(env["GRAFANA_ADMIN_USER"], env["GRAFANA_ADMIN_PASSWORD"])}
    _, ds = http_get_json(f"{base_grafana}/api/datasources/uid/smarthome-mysql", headers=g_headers)
    ds_db = ds.get("jsonData", {}).get("database") or ds.get("database")
    assert ds_db == env["DB_NAME"], f"Unexpected Grafana datasource DB: {ds}"
    # Verify Grafana can execute a real SQL query against the new MySQL database
    q_req = urllib.request.Request(
        f"{base_grafana}/api/ds/query",
        data=json.dumps({
            "queries": [{
                "refId": "A",
                "datasource": {"type": "mysql", "uid": "smarthome-mysql"},
                "rawSql": "SELECT COUNT(*) AS cnt FROM house;",
                "format": "table",
            }],
            "from": "now-1h",
            "to": "now",
        }).encode("utf-8"),
        headers={**g_headers, "Content-Type": "application/json"},
        method="POST",
    )
    with urllib.request.urlopen(q_req, timeout=8) as q_resp:
        q_data = json.loads(q_resp.read().decode("utf-8"))
        assert q_resp.status == 200
        frames = q_data["results"]["A"]["frames"]
        assert frames[0]["data"]["values"][0][0] > 0, f"Grafana query returned 0 rows: {q_data}"
    _, dash = http_get_json(f"{base_grafana}/api/dashboards/uid/smarthome-energy-vi", headers=g_headers)
    assert "Hệ Thống Năng Lượng Nhà Thông Minh" in dash["dashboard"]["title"]
    print("  -> Grafana OK (Datasource + Live SQL Query + Vietnamese Dashboard provisioned)")

    print("[2/5] Verifying RabbitMQ Exchanges, Queues & Consumers...")
    rmq_headers = {"Authorization": basic_auth_header(env["RABBITMQ_USER"], env["RABBITMQ_PASSWORD"])}
    _, queues = http_get_json(f"{base_rmq}/api/queues", headers=rmq_headers)
    q_map = {q["name"]: q for q in queues}
    for required_q in [
        "measurement",
        "measurementToCheckAnomaly",
        "plugAvgMeasurement",
        "houseAvgMeasurement",
        "houseAvgMeasurementMangal",
    ]:
        assert required_q in q_map, f"Missing queue: {required_q}"
        assert q_map[required_q]["consumers"] >= 1, f"No consumer on queue: {required_q}"
    _, exchanges = http_get_json(f"{base_rmq}/api/exchanges", headers=rmq_headers)
    ex_names = {e["name"] for e in exchanges}
    for required_ex in [
        "measurement",
        "plugAvgMeasurement",
        "houseAvgMeasurement",
        "housePrediction",
        "plugPrediction",
    ]:
        assert required_ex in ex_names, f"Missing exchange: {required_ex}"
    print("  -> RabbitMQ OK (5 exchanges & 5 queues with active consumers)")

    print("[3/5] Verifying Management Portal Auth & All Endpoints...")
    try:
        http_get_json(f"{base_portal}/api/overview")
        raise AssertionError("Unauthenticated /api/overview should fail with 401")
    except urllib.error.HTTPError as err:
        assert err.code == 401

    cj = http.cookiejar.CookieJar()
    opener = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(cj))
    form_data = urllib.parse.urlencode({
        "username": env["MANAGEMENT_ADMIN_USER"],
        "password": env["MANAGEMENT_ADMIN_PASSWORD"],
    }).encode("utf-8")
    login_req = urllib.request.Request(f"{base_portal}/login", data=form_data, method="POST")
    with opener.open(login_req, timeout=8) as resp:
        assert resp.status == 200

    _, overview = http_get_json(f"{base_portal}/api/overview", opener=opener)
    comp_map = {c["id"]: c["status"] for c in overview["components"]}
    assert len(comp_map) == 10
    for cid in ["mysql", "redis", "rabbitmq", "grafana", "aggregator", "predictor", "predictor-mangal", "arima-worker", "anomaly-detection"]:
        assert comp_map[cid] == "Đang hoạt động", f"Component {cid} not active: {comp_map[cid]}"
    print("  -> Overview OK (All 9 always-on services active + sender tracked)")

    _, mysql_info = http_get_json(f"{base_portal}/api/mysql", opener=opener)
    tbl_counts = {t["table"]: t["row_count"] for t in mysql_info["tables"]}
    assert len(tbl_counts) == 7
    for tbl, cnt in tbl_counts.items():
        assert cnt > 0, f"Table {tbl} has 0 rows!"
    print(f"  -> MySQL 7 tables OK: {tbl_counts}")

    _, redis_info = http_get_json(f"{base_portal}/api/redis?pattern=house/*&limit=20", opener=opener)
    assert redis_info["connected"] is True
    assert redis_info["house_keys"] > 0 and redis_info["plug_keys"] > 0
    print(f"  -> Redis OK (total={redis_info['total_keys']}, house={redis_info['house_keys']}, plug={redis_info['plug_keys']})")

    _, sender_info = http_get_json(f"{base_portal}/api/sender", opener=opener)
    assert sender_info["checkpoint"] > 0
    print(f"  -> Sender OK (checkpoint={sender_info['checkpoint']}, progress={sender_info['progress_pct']}%)")

    _, arima_info = http_get_json(f"{base_portal}/api/arima/params", opener=opener)
    assert len(arima_info["params"]) == 40
    bad_req = urllib.request.Request(
        f"{base_portal}/api/arima/params",
        data=json.dumps({"house_id": 99, "order": [1, 0, 1], "confirm": True}).encode("utf-8"),
        headers={"Content-Type": "application/json"},
        method="POST",
    )
    try:
        opener.open(bad_req, timeout=8)
        raise AssertionError("Out-of-range house_id should return 400")
    except urllib.error.HTTPError as err:
        assert err.code == 400
    print("  -> ARIMA Config OK (40 houses + validation guard)")

    _, anomalies = http_get_json(f"{base_portal}/api/anomalies?limit=20", opener=opener)
    assert anomalies["log_file_exists"] is True
    assert anomalies["total_events_returned"] > 0
    print(f"  -> Anomaly Detection OK ({anomalies['total_events_returned']} real JSON events parsed)")

    _, logs = http_get_json(f"{base_portal}/api/logs?service=management-audit&limit=20", opener=opener)
    assert logs["exists"] is True and len(logs["lines"]) > 0
    print("  -> Audit & Service Logs OK")

    print("[4/5] Verifying No Secrets Leaked in Portal HTML...")
    with opener.open(urllib.request.Request(f"{base_portal}/", method="GET"), timeout=8) as resp:
        html = resp.read().decode("utf-8")
    for secret_key in ["DB_PASSWORD", "RABBITMQ_PASSWORD", "MANAGEMENT_ADMIN_PASSWORD"]:
        assert env[secret_key] not in html, f"Secret {secret_key} leaked in HTML!"
    print("  -> Security check OK")

    print("[5/5] All End-to-End checks PASSED!")


if __name__ == "__main__":
    main()
