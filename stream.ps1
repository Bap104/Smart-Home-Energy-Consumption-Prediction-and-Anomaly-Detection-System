param(
    [string]$Speedup = ""
)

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

if ([string]::IsNullOrEmpty($Speedup)) {
    $Speedup = if ($env:DEBS_SPEEDUP) { $env:DEBS_SPEEDUP } else { "10.0" }
}

Write-Host "Bat dau phat luong du lieu tu data/house-0.csv voi he so toc do: ${Speedup}x..."
docker compose run --rm -e DEBS_SPEEDUP="$Speedup" sender
