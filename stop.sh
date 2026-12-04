#!/usr/bin/env bash
set -euo pipefail

DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$DIR"

if ! command -v docker >/dev/null 2>&1; then
  echo "[LOI] Docker khong co trong PATH."
  exit 1
fi

echo "Dang dung toan bo service (giu nguyen volume du lieu)..."
docker compose --profile sender down
echo "Da dung he thong an toan."
