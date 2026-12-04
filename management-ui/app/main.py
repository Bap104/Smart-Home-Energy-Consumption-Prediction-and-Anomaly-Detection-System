import hmac
import logging
from datetime import datetime, timezone
from pathlib import Path
from typing import List, Optional

from fastapi import FastAPI, Form, HTTPException, Request
from fastapi.responses import HTMLResponse, JSONResponse, RedirectResponse
from fastapi.templating import Jinja2Templates
from itsdangerous import BadSignature, SignatureExpired, URLSafeTimedSerializer
from pydantic import BaseModel

from app.config import settings
from app.services import infra
from app.services.docker_client import restart_container

app = FastAPI(title="Smart Home Energy Management Portal", docs_url=None, redoc_url=None)
templates = Jinja2Templates(directory=str(Path(__file__).parent / "templates"))

SESSION_COOKIE = "smarthome_session"
SESSION_MAX_AGE = 86400

log_dir = Path(settings.log_dir)
log_dir.mkdir(parents=True, exist_ok=True)
audit_logger = logging.getLogger("management-audit")
audit_logger.setLevel(logging.INFO)
if not audit_logger.handlers:
    fh = logging.FileHandler(log_dir / "management-audit.log", encoding="utf-8")
    fh.setFormatter(logging.Formatter("%(asctime)s [AUDIT] %(message)s", "%Y-%m-%d %H:%M:%S"))
    audit_logger.addHandler(fh)


def _serializer() -> URLSafeTimedSerializer:
    secret = settings.session_secret or "fallback-dev-only-secret"
    return URLSafeTimedSerializer(secret, salt="smarthome-portal-auth")


def _get_current_user(request: Request) -> Optional[str]:
    token = request.cookies.get(SESSION_COOKIE)
    if not token:
        return None
    try:
        data = _serializer().loads(token, max_age=SESSION_MAX_AGE)
        return data.get("user")
    except (BadSignature, SignatureExpired):
        return None


def _require_auth(request: Request) -> str:
    user = _get_current_user(request)
    if not user:
        raise HTTPException(status_code=401, detail="Chưa đăng nhập hoặc phiên làm việc đã hết hạn.")
    return user


def _audit(user: str, action: str, detail: str) -> None:
    audit_logger.info("user=%s action=%s detail=%s", user, action, detail)


class SpeedupRequest(BaseModel):
    speedup: float


class ResetCheckpointRequest(BaseModel):
    confirm: bool


class ArimaUpdateRequest(BaseModel):
    house_id: int
    order: List[int]
    confirm: bool


@app.get("/api/health")
def health():
    return {"status": "ok", "time": datetime.now(timezone.utc).isoformat()}


@app.get("/login", response_class=HTMLResponse)
def login_page(request: Request):
    if _get_current_user(request):
        return RedirectResponse(url="/", status_code=302)
    return templates.TemplateResponse(request=request, name="login.html", context={"error": None})


@app.post("/login")
def login_submit(request: Request, username: str = Form(...), password: str = Form(...)):
    user_ok = hmac.compare_digest(username.strip(), settings.admin_user)
    pass_ok = bool(settings.admin_password) and hmac.compare_digest(password, settings.admin_password)
    if not (user_ok and pass_ok):
        _audit(username.strip() or "unknown", "LOGIN_FAILED", "Sai thông tin đăng nhập")
        return templates.TemplateResponse(
            request=request,
            name="login.html",
            context={"error": "Tên đăng nhập hoặc mật khẩu không chính xác."},
            status_code=401,
        )

    token = _serializer().dumps({"user": username.strip()})
    _audit(username.strip(), "LOGIN_SUCCESS", "Đăng nhập thành công vào Management Portal")
    resp = RedirectResponse(url="/", status_code=302)
    resp.set_cookie(
        key=SESSION_COOKIE,
        value=token,
        httponly=True,
        samesite="lax",
        max_age=SESSION_MAX_AGE,
    )
    return resp


@app.post("/logout")
def logout(request: Request):
    user = _get_current_user(request)
    if user:
        _audit(user, "LOGOUT", "Đăng xuất khỏi hệ thống")
    resp = RedirectResponse(url="/login", status_code=302)
    resp.delete_cookie(SESSION_COOKIE)
    return resp


@app.get("/", response_class=HTMLResponse)
def dashboard_page(request: Request):
    user = _get_current_user(request)
    if not user:
        return RedirectResponse(url="/login", status_code=302)
    return templates.TemplateResponse(
        request=request,
        name="index.html",
        context={
            "user": user,
            "project_name": settings.project_name,
            "grafana_port": settings.grafana_external_port,
        },
    )


@app.get("/api/overview")
def api_overview(request: Request):
    _require_auth(request)
    return infra.get_system_overview()


@app.get("/api/mysql")
def api_mysql(request: Request):
    _require_auth(request)
    try:
        return infra.get_mysql_summary()
    except Exception as exc:
        raise HTTPException(status_code=503, detail=f"Lỗi kết nối MySQL: {exc}")


@app.get("/api/redis")
def api_redis(request: Request, pattern: str = "*", limit: int = 80):
    _require_auth(request)
    try:
        return infra.get_redis_summary(pattern=pattern, limit=limit)
    except Exception as exc:
        raise HTTPException(status_code=503, detail=f"Lỗi kết nối Redis: {exc}")


@app.get("/api/rabbitmq")
def api_rabbitmq(request: Request):
    _require_auth(request)
    return infra.get_rabbitmq_summary()


@app.get("/api/sender")
def api_sender(request: Request):
    _require_auth(request)
    try:
        return infra.get_sender_summary()
    except Exception as exc:
        raise HTTPException(status_code=503, detail=f"Lỗi kiểm tra Sender: {exc}")


@app.post("/api/sender/speedup")
def api_sender_speedup(request: Request, body: SpeedupRequest):
    user = _require_auth(request)
    if body.speedup < 0 or body.speedup > 10000:
        raise HTTPException(status_code=400, detail="DEBS_SPEEDUP phải nằm trong khoảng 0 đến 10000.")
    try:
        infra.write_env_speedup(body.speedup)
        summary = infra.get_sender_summary()
        _audit(user, "UPDATE_SPEEDUP", f"speedup={body.speedup} running={summary['running']}")
        if summary["running"]:
            msg = (
                f"Đã lưu DEBS_SPEEDUP={body.speedup} vào tệp .env. "
                f"Tiến trình Sender hiện tại vẫn đang chạy ở tốc độ {summary['active_speedup']}x — "
                "cần khởi động lại Sender để áp dụng tốc độ mới."
            )
        else:
            msg = f"Đã lưu DEBS_SPEEDUP={body.speedup} vào .env. Sẽ áp dụng ở lần khởi chạy Sender tiếp theo."
        return {"ok": True, "message": msg, "sender": summary}
    except Exception as exc:
        raise HTTPException(status_code=500, detail=str(exc))


@app.post("/api/sender/restart")
def api_sender_restart(request: Request):
    user = _require_auth(request)
    ok = restart_container("smarthome-sender", settings.docker_socket)
    if not ok:
        raise HTTPException(
            status_code=409,
            detail="Không thể khởi động lại container smarthome-sender tự động. Hãy chạy ./stream.sh trên máy chủ.",
        )
    _audit(user, "RESTART_SENDER", "Khởi động lại container smarthome-sender")
    return {"ok": True, "message": "Đã gửi lệnh khởi động lại Sender."}


@app.post("/api/sender/reset-checkpoint")
def api_sender_reset(request: Request, body: ResetCheckpointRequest):
    user = _require_auth(request)
    if not body.confirm:
        raise HTTPException(status_code=400, detail="Cần xác nhận trước khi reset checkpoint.")
    try:
        prev_cp = infra.reset_checkpoint_safely()
        _audit(user, "RESET_CHECKPOINT", f"previous_checkpoint={prev_cp} new_checkpoint=0")
        return {
            "ok": True,
            "message": f"Đã reset checkpoint từ {prev_cp} về 0 an toàn. Không xóa dữ liệu lịch sử.",
        }
    except RuntimeError as exc:
        raise HTTPException(status_code=409, detail=str(exc))
    except Exception as exc:
        raise HTTPException(status_code=500, detail=str(exc))


@app.get("/api/arima/params")
def api_arima_get(request: Request):
    _require_auth(request)
    try:
        return {"params": infra.get_arima_params()}
    except Exception as exc:
        raise HTTPException(status_code=503, detail=f"Lỗi đọc cấu hình ARIMA: {exc}")


@app.post("/api/arima/params")
def api_arima_update(request: Request, body: ArimaUpdateRequest):
    user = _require_auth(request)
    if not body.confirm:
        raise HTTPException(status_code=400, detail="Cần xác nhận trước khi lưu tham số ARIMA.")
    try:
        updated = infra.update_arima_param(body.house_id, body.order)
        _audit(user, "UPDATE_ARIMA_PARAMS", f"house_id={body.house_id} order={body.order}")
        return {
            "ok": True,
            "message": (
                f"Đã lưu cấu hình ARIMA {body.order} cho nhà {body.house_id}. "
                "ARIMA Worker sẽ nạp tham số mới khi khởi tạo mô hình hoặc ở chu kỳ retrain mỗi 15 phút."
            ),
            "params": updated,
        }
    except ValueError as exc:
        raise HTTPException(status_code=400, detail=str(exc))
    except Exception as exc:
        raise HTTPException(status_code=500, detail=str(exc))


@app.get("/api/anomalies")
def api_anomalies(request: Request, limit: int = 100):
    _require_auth(request)
    return infra.get_anomaly_events(limit=limit)


@app.get("/api/logs")
def api_logs(request: Request, service: str = "aggregator", level: str = "ALL", limit: int = 120):
    _require_auth(request)
    try:
        return infra.get_service_logs(service=service, level=level, limit=limit)
    except ValueError as exc:
        raise HTTPException(status_code=400, detail=str(exc))
