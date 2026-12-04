$ErrorActionPreference = "Stop"
$Dir = Split-Path -Parent $MyInvocation.MyCommand.Path
Set-Location $Dir

if (-not (Test-Path ".env")) {
    Write-Host "[LOI] Khong tim thay file .env." -ForegroundColor Red
    exit 1
}

Get-Content ".env" | ForEach-Object {
    $line = $_.Trim()
    if ($line -and -not $line.StartsWith("#") -and $line.Contains("=")) {
        $parts = $line.Split("=", 2)
        [System.Environment]::SetEnvironmentVariable($parts[0].Trim(), $parts[1].Trim(), "Process")
    }
}

Write-Host "=== Trang thai Container ==="
docker compose ps

Write-Host ""
Write-Host "=== Thong ke 7 bang MySQL ($($env:DB_NAME)) ==="
$q1 = "SELECT 'house' AS ten_bang, COUNT(*) AS so_ban_ghi FROM house UNION ALL SELECT 'plug', COUNT(*) FROM plug UNION ALL SELECT 'house_pred_debs2014', COUNT(*) FROM house_pred_debs2014 UNION ALL SELECT 'plug_pred_debs2014', COUNT(*) FROM plug_pred_debs2014 UNION ALL SELECT 'house_pred_mangal', COUNT(*) FROM house_pred_mangal UNION ALL SELECT 'house_pred_arima', COUNT(*) FROM house_pred_arima UNION ALL SELECT 'config', COUNT(*) FROM config; SELECT id, LEFT(value, 100) AS gia_tri FROM config;"
docker compose exec -T mysql mysql -u"$($env:DB_USER)" "-p$($env:DB_PASSWORD)" $env:DB_NAME -e $q1

Write-Host ""
Write-Host "=== So sanh du doan moi nhat ==="
$q2 = "SELECT h.house_id, h.slice, h.start_time, ROUND(h.avg_load, 2) AS thuc_te_w, ROUND(d.avg_load, 2) AS debs2014_w, ROUND(m.avg_load, 2) AS mangal_w, ROUND(m.weight, 4) AS mangal_weight, ROUND(a.avg_load, 2) AS arima_w FROM house h LEFT JOIN house_pred_debs2014 d ON h.house_id = d.house_id AND h.window_size = d.window_size AND h.slice = d.slice LEFT JOIN house_pred_mangal m ON h.house_id = m.house_id AND h.window_size = m.window_size AND h.slice = m.slice LEFT JOIN house_pred_arima a ON h.house_id = a.house_id AND h.window_size = a.window_size AND h.slice = a.slice ORDER BY h.slice DESC LIMIT 10;"
docker compose exec -T mysql mysql -u"$($env:DB_USER)" "-p$($env:DB_PASSWORD)" $env:DB_NAME -e $q2
