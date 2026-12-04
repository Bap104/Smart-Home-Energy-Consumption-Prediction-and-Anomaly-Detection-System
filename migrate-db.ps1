param(
    [switch]$Force
)

$ErrorActionPreference = "Stop"
$Dir = Split-Path -Parent $MyInvocation.MyCommand.Path
Set-Location $Dir

if (-not (Test-Path ".env")) {
    Write-Host "[LOI] Khong tim thay file .env. Hay sao chep .env.example thanh .env." -ForegroundColor Red
    exit 1
}

Get-Content ".env" | ForEach-Object {
    $line = $_.Trim()
    if ($line -and -not $line.StartsWith("#") -and $line.Contains("=")) {
        $parts = $line.Split("=", 2)
        [System.Environment]::SetEnvironmentVariable($parts[0].Trim(), $parts[1].Trim(), "Process")
    }
}

$required = @("DB_HOST","DB_PORT","DB_NAME","DB_USER","DB_PASSWORD","DB_ROOT_PASSWORD","OLD_DB_HOST","OLD_DB_PORT","OLD_DB_NAME","OLD_DB_USER","OLD_DB_PASSWORD")
foreach ($v in $required) {
    if ([string]::IsNullOrEmpty([System.Environment]::GetEnvironmentVariable($v))) {
        Write-Host "[LOI] Thieu bien moi truong bat buoc: $v" -ForegroundColor Red
        exit 1
    }
}

$SrcHost = $env:OLD_DB_HOST
if ($SrcHost -eq "127.0.0.1" -or $SrcHost -eq "localhost") {
    $SrcHost = "host.docker.internal"
}

$BackupDir = Join-Path $Dir "database\migrations\backups"
New-Item -ItemType Directory -Force -Path $BackupDir | Out-Null
$Timestamp = Get-Date -Format "yyyyMMdd_HHmmss"
$BackupFile = Join-Path $BackupDir "$($env:OLD_DB_NAME)_backup_${Timestamp}.sql"

Write-Host "=================================================================="
Write-Host "  MIGRATION DATABASE AN TOAN: $($env:OLD_DB_NAME) -> $($env:DB_NAME)"
Write-Host "=================================================================="

Write-Host "[1/7] Kiem tra ket noi database nguon ($SrcHost`:$($env:OLD_DB_PORT)/$($env:OLD_DB_NAME))..."
docker run --rm --add-host=host.docker.internal:host-gateway mysql:8.0 `
    mysql -h $SrcHost -P $env:OLD_DB_PORT -u $env:OLD_DB_USER "-p$($env:OLD_DB_PASSWORD)" `
    -e "SELECT 1;" $env:OLD_DB_NAME | Out-Null

Write-Host "[2/7] Kiem tra ket noi database dich ($($env:DB_NAME))..."
docker compose exec -T mysql mysql -h 127.0.0.1 -u root "-p$($env:DB_ROOT_PASSWORD)" -e "SELECT 1;" | Out-Null

Write-Host "[3/7] Khoi tao database & schema dich neu chua ton tai..."
docker compose exec -T mysql mysql -h 127.0.0.1 -u root "-p$($env:DB_ROOT_PASSWORD)" `
    -e "CREATE DATABASE IF NOT EXISTS ``$($env:DB_NAME)`` CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci; GRANT ALL PRIVILEGES ON ``$($env:DB_NAME)``.* TO '$($env:DB_USER)'@'%'; FLUSH PRIVILEGES;"
Get-Content -Raw (Join-Path $Dir "database\init.sql") | docker compose exec -T mysql mysql -h 127.0.0.1 -u root "-p$($env:DB_ROOT_PASSWORD)" $env:DB_NAME

Write-Host "[4/7] Kiem tra du lieu hien co trong database dich..."
$ExistingRows = docker compose exec -T mysql mysql -N -s -h 127.0.0.1 -u root "-p$($env:DB_ROOT_PASSWORD)" $env:DB_NAME -e "SELECT ((SELECT COUNT(*) FROM house)+(SELECT COUNT(*) FROM plug)+(SELECT COUNT(*) FROM house_pred_debs2014)+(SELECT COUNT(*) FROM plug_pred_debs2014)+(SELECT COUNT(*) FROM house_pred_mangal)+(SELECT COUNT(*) FROM house_pred_arima));"
$ExistingCheckpoint = docker compose exec -T mysql mysql -N -s -h 127.0.0.1 -u root "-p$($env:DB_ROOT_PASSWORD)" $env:DB_NAME -e "SELECT value FROM config WHERE id='checkpoint';"

if ([int]$ExistingRows -gt 0 -or $ExistingCheckpoint -ne "0") {
    Write-Host "[CANH BAO] Database dich '$($env:DB_NAME)' da co du lieu ($ExistingRows ban ghi, checkpoint=$ExistingCheckpoint)." -ForegroundColor Yellow
    if (-not $Force) {
        $Confirm = Read-Host "Ban co chac chan muon ghi de/cap nhat du lieu tu '$($env:OLD_DB_NAME)'? (nhap 'yes' de tiep tuc)"
        if ($Confirm -ne "yes") {
            Write-Host "Da huy migration."
            exit 0
        }
    }
}

Write-Host "[5/7] Sao luu du lieu nguon (chi doc) ra file: $BackupFile"
$DumpOut = docker run --rm --add-host=host.docker.internal:host-gateway mysql:8.0 `
    mysqldump -h $SrcHost -P $env:OLD_DB_PORT -u $env:OLD_DB_USER "-p$($env:OLD_DB_PASSWORD)" `
    --single-transaction --no-tablespaces --no-create-info --replace --skip-triggers `
    $env:OLD_DB_NAME house plug house_pred_arima house_pred_debs2014 plug_pred_debs2014 house_pred_mangal config
[System.IO.File]::WriteAllText($BackupFile, ($DumpOut -join "`n"), [System.Text.UTF8Encoding]::new($false))

Write-Host "[6/7] Nhap du lieu vao database dich..."
Get-Content -Raw $BackupFile | docker compose exec -T mysql mysql -h 127.0.0.1 -u root "-p$($env:DB_ROOT_PASSWORD)" $env:DB_NAME

Write-Host "[7/7] Doi chieu so luong ban ghi..."
$CountQuery = "SELECT 'house' AS tbl, COUNT(*) AS cnt FROM house UNION ALL SELECT 'plug', COUNT(*) FROM plug UNION ALL SELECT 'house_pred_arima', COUNT(*) FROM house_pred_arima UNION ALL SELECT 'house_pred_debs2014', COUNT(*) FROM house_pred_debs2014 UNION ALL SELECT 'plug_pred_debs2014', COUNT(*) FROM plug_pred_debs2014 UNION ALL SELECT 'house_pred_mangal', COUNT(*) FROM house_pred_mangal UNION ALL SELECT 'config', COUNT(*) FROM config;"
docker compose exec -T mysql mysql -h 127.0.0.1 -u root "-p$($env:DB_ROOT_PASSWORD)" $env:DB_NAME -e $CountQuery
docker compose exec -T mysql mysql -h 127.0.0.1 -u root "-p$($env:DB_ROOT_PASSWORD)" $env:DB_NAME -e "SELECT id, LEFT(value, 120) AS value_preview FROM config;"

Write-Host "[THANH CONG] Migration hoan tat an toan." -ForegroundColor Green
