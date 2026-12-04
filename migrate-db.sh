#!/usr/bin/env bash
set -euo pipefail

DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$DIR"

FORCE="false"
if [[ "${1:-}" == "--force" ]]; then
  FORCE="true"
fi

if [[ ! -f ".env" ]]; then
  echo "[LOI] Khong tim thay file .env. Hay sao chep .env.example thanh .env va dien day du thong tin."
  exit 1
fi

set -a
# shellcheck disable=SC1091
source .env
set +a

for var in DB_HOST DB_PORT DB_NAME DB_USER DB_PASSWORD DB_ROOT_PASSWORD OLD_DB_HOST OLD_DB_PORT OLD_DB_NAME OLD_DB_USER OLD_DB_PASSWORD; do
  if [[ -z "${!var:-}" ]]; then
    echo "[LOI] Thieu bien moi truong bat buoc: $var"
    exit 1
  fi
done

if ! command -v docker >/dev/null 2>&1; then
  echo "[LOI] Docker chua duoc cai dat hoac khong nam trong PATH."
  exit 1
fi

SRC_HOST="$OLD_DB_HOST"
if [[ "$SRC_HOST" == "127.0.0.1" || "$SRC_HOST" == "localhost" ]]; then
  SRC_HOST="host.docker.internal"
fi

BACKUP_DIR="$DIR/database/migrations/backups"
mkdir -p "$BACKUP_DIR"
TIMESTAMP="$(date +%Y%m%d_%H%M%S)"
BACKUP_FILE="$BACKUP_DIR/${OLD_DB_NAME}_backup_${TIMESTAMP}.sql"

echo "=================================================================="
echo "  MIGRATION DATABASE AN TOAN: ${OLD_DB_NAME} -> ${DB_NAME}"
echo "=================================================================="
echo "[1/7] Kiem tra ket noi database nguon (${SRC_HOST}:${OLD_DB_PORT}/${OLD_DB_NAME})..."
if ! docker run --rm --add-host=host.docker.internal:host-gateway mysql:8.0 \
  mysql -h "$SRC_HOST" -P "$OLD_DB_PORT" -u "$OLD_DB_USER" -p"$OLD_DB_PASSWORD" \
  -e "SELECT 1;" "$OLD_DB_NAME" >/dev/null 2>&1; then
  echo "[LOI] Khong the ket noi toi database nguon ${OLD_DB_NAME} tai ${SRC_HOST}:${OLD_DB_PORT}."
  echo "      He thong moi van co the khoi tao doc lap bang database/init.sql khi chay docker compose up -d."
  exit 1
fi

echo "[2/7] Kiem tra ket noi database dich (${DB_NAME})..."
if ! docker compose exec -T mysql mysql -h 127.0.0.1 -u root -p"$DB_ROOT_PASSWORD" -e "SELECT 1;" >/dev/null 2>&1; then
  echo "[LOI] Container mysql dich chua san sang. Hay chay 'docker compose up -d mysql' truoc."
  exit 1
fi

echo "[3/7] Khoi tao database & schema dich neu chua ton tai..."
docker compose exec -T mysql mysql -h 127.0.0.1 -u root -p"$DB_ROOT_PASSWORD" \
  -e "CREATE DATABASE IF NOT EXISTS \`${DB_NAME}\` CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci; GRANT ALL PRIVILEGES ON \`${DB_NAME}\`.* TO '${DB_USER}'@'%'; FLUSH PRIVILEGES;"
docker compose exec -T mysql mysql -h 127.0.0.1 -u root -p"$DB_ROOT_PASSWORD" "$DB_NAME" < "$DIR/database/init.sql"

echo "[4/7] Kiem tra du lieu hien co trong database dich..."
EXISTING_ROWS="$(docker compose exec -T mysql mysql -N -s -h 127.0.0.1 -u root -p"$DB_ROOT_PASSWORD" "$DB_NAME" -e "
SELECT (
  (SELECT COUNT(*) FROM house) +
  (SELECT COUNT(*) FROM plug) +
  (SELECT COUNT(*) FROM house_pred_debs2014) +
  (SELECT COUNT(*) FROM plug_pred_debs2014) +
  (SELECT COUNT(*) FROM house_pred_mangal) +
  (SELECT COUNT(*) FROM house_pred_arima)
);")"
EXISTING_CHECKPOINT="$(docker compose exec -T mysql mysql -N -s -h 127.0.0.1 -u root -p"$DB_ROOT_PASSWORD" "$DB_NAME" -e "SELECT value FROM config WHERE id='checkpoint';")"

if [[ "${EXISTING_ROWS:-0}" -gt 0 || "${EXISTING_CHECKPOINT:-0}" != "0" ]]; then
  echo "[CANH BAO] Database dich '${DB_NAME}' da co du lieu (${EXISTING_ROWS} ban ghi do luong/du doan, checkpoint=${EXISTING_CHECKPOINT})."
  if [[ "$FORCE" != "true" ]]; then
    read -r -p "Ban co chac chan muon ghi de/cap nhat du lieu tu '${OLD_DB_NAME}'? (nhap 'yes' de tiep tuc): " CONFIRM
    if [[ "$CONFIRM" != "yes" ]]; then
      echo "Da huy migration theo yeu cau. Khong co thay doi nao duoc thuc hien."
      exit 0
    fi
  fi
fi

echo "[5/7] Sao luu du lieu nguon (chi doc) ra file: $BACKUP_FILE"
docker run --rm --add-host=host.docker.internal:host-gateway mysql:8.0 \
  mysqldump -h "$SRC_HOST" -P "$OLD_DB_PORT" -u "$OLD_DB_USER" -p"$OLD_DB_PASSWORD" \
  --single-transaction --no-tablespaces --no-create-info --replace --skip-triggers \
  "$OLD_DB_NAME" house plug house_pred_arima house_pred_debs2014 plug_pred_debs2014 house_pred_mangal config \
  > "$BACKUP_FILE"

if [[ ! -s "$BACKUP_FILE" ]]; then
  echo "[LOI] File backup rong. Huy nhap du lieu de bao ve database dich."
  exit 1
fi

echo "[6/7] Nhap du lieu vao database dich '${DB_NAME}'..."
docker compose exec -T mysql mysql -h 127.0.0.1 -u root -p"$DB_ROOT_PASSWORD" "$DB_NAME" < "$BACKUP_FILE"

echo "[7/7] Doi chieu so luong ban ghi va gia tri seed giua nguon va dich..."
COUNT_QUERY="
SELECT 'house' AS tbl, COUNT(*) AS cnt FROM house
UNION ALL SELECT 'plug', COUNT(*) FROM plug
UNION ALL SELECT 'house_pred_arima', COUNT(*) FROM house_pred_arima
UNION ALL SELECT 'house_pred_debs2014', COUNT(*) FROM house_pred_debs2014
UNION ALL SELECT 'plug_pred_debs2014', COUNT(*) FROM plug_pred_debs2014
UNION ALL SELECT 'house_pred_mangal', COUNT(*) FROM house_pred_mangal
UNION ALL SELECT 'config', COUNT(*) FROM config;
"

echo "--- Nguon (${OLD_DB_NAME}) ---"
docker run --rm --add-host=host.docker.internal:host-gateway mysql:8.0 \
  mysql -h "$SRC_HOST" -P "$OLD_DB_PORT" -u "$OLD_DB_USER" -p"$OLD_DB_PASSWORD" "$OLD_DB_NAME" -e "$COUNT_QUERY"

echo "--- Dich (${DB_NAME}) ---"
docker compose exec -T mysql mysql -h 127.0.0.1 -u root -p"$DB_ROOT_PASSWORD" "$DB_NAME" -e "$COUNT_QUERY"

echo "--- Kiem tra checkpoint & arima_params tai dich ---"
docker compose exec -T mysql mysql -h 127.0.0.1 -u root -p"$DB_ROOT_PASSWORD" "$DB_NAME" -e "SELECT id, LEFT(value, 120) AS value_preview FROM config;"

echo ""
echo "[THANH CONG] Migration hoan tat an toan. Ban sao luu duoc luu tai: $BACKUP_FILE"
