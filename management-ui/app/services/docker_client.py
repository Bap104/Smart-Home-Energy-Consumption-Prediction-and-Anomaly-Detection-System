import http.client
import json
import os
import socket
from typing import Any, Dict, Optional


class UnixHTTPConnection(http.client.HTTPConnection):
    def __init__(self, unix_socket_path: str, timeout: float = 4.0):
        super().__init__("localhost", timeout=timeout)
        self.unix_socket_path = unix_socket_path

    def connect(self) -> None:
        sock = socket.socket(socket.AF_UNIX, socket.SOCK_STREAM)
        sock.settimeout(self.timeout)
        sock.connect(self.unix_socket_path)
        self.sock = sock


def _docker_request(method: str, path: str, socket_path: str = "/var/run/docker.sock") -> Optional[Any]:
    if not os.path.exists(socket_path):
        return None
    conn = UnixHTTPConnection(socket_path, timeout=4.0)
    try:
        conn.request(method, path)
        resp = conn.getresponse()
        body = resp.read().decode("utf-8", errors="replace")
        if resp.status >= 400:
            return {"_error_status": resp.status, "_body": body}
        if not body:
            return {}
        return json.loads(body)
    except Exception:
        return None
    finally:
        conn.close()


def get_container_states(socket_path: str = "/var/run/docker.sock") -> Dict[str, Dict[str, Any]]:
    """Inspect real Docker container status and health for smarthome-* containers."""
    data = _docker_request("GET", "/containers/json?all=true", socket_path)
    if not isinstance(data, list):
        return {}

    result: Dict[str, Dict[str, Any]] = {}
    for item in data:
        names = item.get("Names") or []
        for raw_name in names:
            name = raw_name.lstrip("/")
            if not name.startswith("smarthome-"):
                continue
            state = (item.get("State") or "").lower()
            status_text = item.get("Status") or ""
            health = None
            if "(healthy)" in status_text:
                health = "healthy"
            elif "(health: starting)" in status_text:
                health = "starting"
            elif "(unhealthy)" in status_text:
                health = "unhealthy"
            result[name] = {
                "id": item.get("Id", "")[:12],
                "state": state,
                "status_text": status_text,
                "health": health,
            }
    return result


def restart_container(container_name: str, socket_path: str = "/var/run/docker.sock") -> bool:
    resp = _docker_request("POST", f"/containers/{container_name}/restart?t=5", socket_path)
    return resp is not None and "_error_status" not in resp


def start_container(container_name: str, socket_path: str = "/var/run/docker.sock") -> bool:
    resp = _docker_request("POST", f"/containers/{container_name}/start", socket_path)
    return resp is not None and "_error_status" not in resp
