# Starts the API and the web app on this computer and, when Tailscale is signed in,
# makes the web app reachable over HTTPS from your own devices only.
# Both servers listen on 127.0.0.1: nothing is opened on the local network.
#   .\scripts\start.ps1          start
#   .\scripts\start.ps1 -Off     stop sharing through Tailscale
param([int]$Port = 8550, [switch]$Off)

$root = Split-Path $PSScriptRoot -Parent
$python = Join-Path $root '.venv\Scripts\python.exe'
$tailscale = Join-Path $env:ProgramFiles 'Tailscale\tailscale.exe'

if ($Off) {
    & $tailscale serve reset
    Write-Host 'Sharing stopped.'
    return
}

$signedIn = $false
if (Test-Path $tailscale) {
    $status = & $tailscale status --json 2>$null | ConvertFrom-Json
    $signedIn = $status.BackendState -eq 'Running'
}
if ($signedIn) {
    & $tailscale serve --bg $Port
    # The Android app talks to the API, which checks the sign-in of every request.
    & $tailscale serve --bg --https=8444 8000
    Write-Host "`nOn the phone, with Tailscale on, open: https://$($status.Self.DNSName.TrimEnd('.'))`n"
} else {
    Write-Host 'Tailscale is not signed in: the app is only reachable on this computer.'
}
Write-Host "On this computer: http://127.0.0.1:$Port  (Ctrl+C stops the servers)"

Set-Location $root
$api = Start-Process $python -ArgumentList '-m', 'uvicorn', 'app.main:app', '--app-dir', 'backend' `
    -NoNewWindow -PassThru
try {
    $env:FLET_FORCE_WEB_SERVER = 'true'
    & $python client\main.py --port $Port
} finally {
    Stop-Process -Id $api.Id -ErrorAction SilentlyContinue
}
