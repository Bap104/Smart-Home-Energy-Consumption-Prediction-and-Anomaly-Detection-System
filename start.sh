#!/usr/bin/env bash
set -euo pipefail

DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$DIR"

if ! command -v docker >/dev/null 2>&1; then
  echo "[LOI] Docker chua duoc cai dat hoac khong co trong PATH."
  exit 1
fi

if ! docker info >/dev/null 2>&1; then
  echo "[LOI] Docker Desktop/Daemon chua chay. Hay khoi dong Docker truoc."
  exit 1
fi

if ! docker compose version >/dev/null 2>&1; then
  echo "[LOI] Docker Compose v2 khong kha dung."
  exit 1
fi

if [[ ! -f ".env" ]]; then
  echo "[LOI] Khong tim thay file .env. Hay chay: cp .env.example .env va cap nhat mat khau."
  exit 1
fi

set -a
# shellcheck disable=SC1091
source .env
set +a

for var in DB_NAME DB_USER DB_PASSWORD DB_ROOT_PASSWORD REDIS_EXTERNAL_PORT RABBITMQ_USER RABBITMQ_PASSWORD GRAFANA_PORT MANAGEMENT_PORT; do
  if [[ -z "${!var:-}" ]]; then
    echo "[LOI] Thieu bien moi truong bat buoc trong .env: $var"
    exit 1
  fi
done

mkdir -p "$DIR/logs"

echo "=================================================================="
echo "  SMART HOME ENERGY SYSTEM - KHOI DONG HE THONG"
echo "=================================================================="
echo "[1/3] Khoi dong ha tang va cac worker phan tich..."
docker compose up -d

echo "[2/3] Cho MySQL san sang..."
for i in $(seq 1 30); do
  if docker compose exec -T mysql mysqladmin ping -h 127.0.0.1 -u"$DB_USER" -p"$DB_PASSWORD" --silent >/dev/null 2>&1; then
    break
  fi
  sleep 2
done

echo "[3/3] Trang thai cac service:"
docker compose ps

echo ""
echo "=================================================================="
echo "  HE THONG DA SAN SANG!"
echo "=================================================================="
echo "  - Web Management Portal: http://localhost:${MANAGEMENT_PORT}"
echo "  - Grafana Dashboard:     http://localhost:${GRAFANA_PORT}"
echo "  - RabbitMQ Management:   http://localhost:${RABBITMQ_MANAGEMENT_PORT:-15672}"
echo "  - MySQL Database:        localhost:${DB_EXTERNAL_PORT:-3307} (db: ${DB_NAME})"
echo "  - Redis Cache:           localhost:${REDIS_EXTERNAL_PORT}"
echo ""
echo "  Lenh van hanh:"
echo "    ./stream.sh [speedup]  -> Bat dau stream du lieu (mac dinh 10.0x)"
echo "    ./status.sh            -> Kiem tra trang thai va so lieu 7 bang MySQL"
echo "    ./stop.sh              -> Dung an toan (giu nguyen volume du lieu)"
echo "=================================================================="
