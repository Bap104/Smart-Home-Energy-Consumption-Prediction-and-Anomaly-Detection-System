import json
import os
import tempfile
from pathlib import Path

from fastapi.testclient import TestClient


def test_health_and_auth_protection(monkeypatch):
    monkeypatch.setenv("MANAGEMENT_ADMIN_USER", "admin")
    monkeypatch.setenv("MANAGEMENT_ADMIN_PASSWORD", "secret123")
    monkeypatch.setenv("MANAGEMENT_SESSION_SECRET", "test-secret-key")

    from app.main import app
    client = TestClient(app)

    r_health = client.get("/api/health")
    assert r_health.status_code == 200
    assert r_health.json()["status"] == "ok"

    # Unauthenticated API access must return 401
    r_unauth = client.get("/api/overview")
    assert r_unauth.status_code == 401


def test_anomaly_log_parser(tmp_path, monkeypatch):
    log_file = tmp_path / "anomaly-detection.log"
    log_file.write_text(
        '2026-12-04 12:00:01 [pool-1] INFO  AnomalyDetectionModel - {"houseId":0,"percentage":25.0,"oldPercentage":0.0,"cntPlugGreaterThanGlobal":2,"cntPlugInHouse":8,"ts_stop":1377986700}\n',
        encoding="utf-8",
    )
    from app.config import Settings
    from app.services import infra

    monkeypatch.setattr(infra, "settings", Settings(log_dir=str(tmp_path)))
    res = infra.get_anomaly_events()
    assert res["log_file_exists"] is True
    assert res["total_events_returned"] == 1
    assert res["events"][0]["houseId"] == 0
    assert res["events"][0]["percentage"] == 25.0
