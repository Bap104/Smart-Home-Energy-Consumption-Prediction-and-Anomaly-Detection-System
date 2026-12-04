#!/usr/bin/env bash
set -euo pipefail

DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$DIR"

if [[ ! -f ".env" ]]; then
  echo "[LOI] Khong tim thay file .env."
  exit 1
fi

set -a
# shellcheck disable=SC1091
source .env
set +a

echo "=== Trang thai Container ==="
docker compose ps

echo ""
echo "=== Thong ke 7 bang MySQL (${DB_NAME}) ==="
docker compose exec -T mysql mysql -u"$DB_USER" -p"$DB_PASSWORD" "$DB_NAME" -e "
SELECT 'house' AS ten_bang, COUNT(*) AS so_ban_ghi FROM house
UNION ALL SELECT 'plug', COUNT(*) FROM plug
UNION ALL SELECT 'house_pred_debs2014', COUNT(*) FROM house_pred_debs2014
UNION ALL SELECT 'plug_pred_debs2014', COUNT(*) FROM plug_pred_debs2014
UNION ALL SELECT 'house_pred_mangal', COUNT(*) FROM house_pred_mangal
UNION ALL SELECT 'house_pred_arima', COUNT(*) FROM house_pred_arima
UNION ALL SELECT 'config', COUNT(*) FROM config;
SELECT id, LEFT(value, 100) AS gia_tri FROM config;
" 2>/dev/null || echo "[CANH BAO] Chua the truy van MySQL."

echo ""
echo "=== So sanh du doan moi nhat (Thuc te vs DEBS2014 vs Mangal vs ARIMA) ==="
docker compose exec -T mysql mysql -u"$DB_USER" -p"$DB_PASSWORD" "$DB_NAME" -e "
SELECT
    h.house_id,
    h.slice,
    h.start_time,
    ROUND(h.avg_load, 2) AS thuc_te_w,
    ROUND(d.avg_load, 2) AS debs2014_w,
    ROUND(m.avg_load, 2) AS mangal_w,
    ROUND(m.weight, 4) AS mangal_weight,
    ROUND(a.avg_load, 2) AS arima_w
FROM house h
LEFT JOIN house_pred_debs2014 d ON h.house_id = d.house_id AND h.window_size = d.window_size AND h.slice = d.slice
LEFT JOIN house_pred_mangal m ON h.house_id = m.house_id AND h.window_size = m.window_size AND h.slice = m.slice
LEFT JOIN house_pred_arima a ON h.house_id = a.house_id AND h.window_size = a.window_size AND h.slice = a.slice
ORDER BY h.slice DESC
LIMIT 10;
" 2>/dev/null || true
