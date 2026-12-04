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

SPEEDUP="${1:-${DEBS_SPEEDUP:-10.0}}"

echo "Bat dau phat luong du lieu tu data/house-0.csv voi he so toc do: ${SPEEDUP}x..."
echo "Nhan Ctrl+C de dung bat ky luc nao (checkpoint se duoc luu tu dong)."
echo ""

docker compose run --rm -e DEBS_SPEEDUP="${SPEEDUP}" sender
