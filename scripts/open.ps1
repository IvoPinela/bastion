# Opens everything: Google Drive and the local AI if they are not running, the API and
# the web app (in a minimised window; closing it stops them), then the browser.
# -NoBrowser starts everything quietly, as when Windows starts.
param([int]$Port = 8610, [switch]$NoBrowser)

$url = "http://127.0.0.1:$Port"

function Test-App {
    try {
        Invoke-WebRequest $url -UseBasicParsing -TimeoutSec 2 | Out-Null
        Invoke-WebRequest 'http://127.0.0.1:8000/health' -UseBasicParsing -TimeoutSec 2 | Out-Null
        $true
    } catch { $false }
}

if (-not (Get-Process GoogleDriveFS -ErrorAction SilentlyContinue)) {
    $drive = Get-ChildItem "$env:ProgramFiles\Google\Drive File Stream\*\GoogleDriveFS.exe" `
        -ErrorAction SilentlyContinue | Sort-Object LastWriteTime -Descending | Select-Object -First 1
    if ($drive) { Start-Process $drive.FullName }
}

$ollama = Join-Path $env:LOCALAPPDATA 'Programs\Ollama\ollama app.exe'
if ((Test-Path $ollama) -and -not (Get-Process ollama -ErrorAction SilentlyContinue)) {
    Start-Process $ollama -WindowStyle Hidden
}

if (-not (Test-App)) {
    $start = Join-Path $PSScriptRoot 'start.ps1'
    Start-Process powershell -WindowStyle Minimized -ArgumentList `
        '-NoProfile', '-ExecutionPolicy', 'Bypass', '-File', "`"$start`"", '-Port', $Port
    foreach ($attempt in 1..60) {
        Start-Sleep -Seconds 1
        if (Test-App) { break }
    }
}

if (Test-App) {
    if (-not $NoBrowser) { Start-Process $url }
} else {
    Add-Type -AssemblyName System.Windows.Forms
    [System.Windows.Forms.MessageBox]::Show(
        'Bastion did not start. See the minimised PowerShell window for the reason.',
        'Bastion') | Out-Null
}
