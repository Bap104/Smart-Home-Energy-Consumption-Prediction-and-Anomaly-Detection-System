$ErrorActionPreference = "Stop"
$Dir = Split-Path -Parent $MyInvocation.MyCommand.Path
Set-Location $Dir

if (-not (Get-Command docker -ErrorAction SilentlyContinue)) {
    Write-Host "[LOI] Docker chua duoc cai dat hoac khong co trong PATH." -ForegroundColor Red
    exit 1
}

docker info *> $null
if ($LASTEXITCODE -ne 0) {
    Write-Host "[LOI] Docker Desktop chua chay. Hay khoi dong Docker Desktop truoc." -ForegroundColor Red
    exit 1
}

docker compose version *> $null
if ($LASTEXITCODE -ne 0) {
    Write-Host "[LOI] Docker Compose v2 khong kha dung." -ForegroundColor Red
    exit 1
}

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

$required = @("DB_NAME","DB_USER","DB_PASSWORD","DB_ROOT_PASSWORD","REDIS_EXTERNAL_PORT","RABBITMQ_USER","RABBITMQ_PASSWORD","GRAFANA_PORT","MANAGEMENT_PORT")
foreach ($v in $required) {
    if ([string]::IsNullOrEmpty([System.Environment]::GetEnvironmentVariable($v))) {
        Write-Host "[LOI] Thieu bien moi truong bat buoc trong .env: $v" -ForegroundColor Red
        exit 1
    }
}

New-Item -ItemType Directory -Force -Path (Join-Path $Dir "logs") | Out-Null

Write-Host "=================================================================="
Write-Host "  SMART HOME ENERGY SYSTEM - KHOI DONG HE THONG"
Write-Host "=================================================================="
Write-Host "[1/3] Khoi dong ha tang va cac worker..."
docker compose up -d

Write-Host "[2/3] Cho MySQL san sang..."
for ($i = 0; $i -lt 30; $i++) {
    docker compose exec -T mysql mysqladmin ping -h 127.0.0.1 -u"$($env:DB_USER)" "-p$($env:DB_PASSWORD)" --silent *> $null
    if ($LASTEXITCODE -eq 0) { break }
    Start-Sleep -Seconds 2
}

Write-Host "[3/3] Trang thai service:"
docker compose ps

Write-Host ""
Write-Host "==================================================================" -ForegroundColor Green
Write-Host "  HE THONG DA SAN SANG!" -ForegroundColor Green
Write-Host "  - Web Management Portal: http://localhost:$($env:MANAGEMENT_PORT)"
Write-Host "  - Grafana Dashboard:     http://localhost:$($env:GRAFANA_PORT)"
Write-Host "  - RabbitMQ Management:   http://localhost:$($env:RABBITMQ_MANAGEMENT_PORT)"
Write-Host "  - MySQL Database:        localhost:$($env:DB_EXTERNAL_PORT) (db: $($env:DB_NAME))"
Write-Host "  - Redis Cache:           localhost:$($env:REDIS_EXTERNAL_PORT)"
Write-Host "==================================================================" -ForegroundColor Green
