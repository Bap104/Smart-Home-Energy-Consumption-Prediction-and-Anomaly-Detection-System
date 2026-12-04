#!/usr/bin/env bash
set -euo pipefail

DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$DIR"

echo "[1/4] Unit test common-lib (Maven JUnit 5)..."
docker run --rm -v "$(pwd)/common-lib:/work" -w /work maven:3.9-eclipse-temurin-17 mvn -B test

echo "[2/4] Unit test Python modules (arima-worker & management-ui)..."
docker run --rm -v "$(pwd)/arima-worker/tests:/app/tests" smart-home-energy-system-arima-worker pytest -v /app/tests
docker run --rm -v "$(pwd)/management-ui/tests:/app/tests" smart-home-energy-system-management-ui python -m pytest -v /app/tests

echo "[3/4] Integration tests (MySQL 7 tables & Redis key/AOF)..."
python3 -m unittest -v tests/integration/test_live_integration.py

echo "[4/4] End-to-End tests (Grafana, RabbitMQ, Management Portal, Logs)..."
python3 tests/e2e/verify_e2e.py
