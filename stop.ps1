$ErrorActionPreference = "Stop"
$Dir = Split-Path -Parent $MyInvocation.MyCommand.Path
Set-Location $Dir

Write-Host "Dang dung toan bo service (giu nguyen volume du lieu)..."
docker compose --profile sender down
Write-Host "Da dung he thong an toan."
