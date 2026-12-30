<#
.SYNOPSIS
  Check, and with -Build create, the Bastion APK.

.DESCRIPTION
  Without -Build nothing is downloaded or changed.
  With -Build it writes client\settings.env (only the public settings), installs
  flet-cli and builds. The first build downloads about 4.5 to 6.5 GB.
#>
param(
    [switch]$Build,
    [string]$ApiUrl
)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$python = Join-Path $root '.venv\Scripts\python.exe'
$envFile = Join-Path $root '.env'

function Show-Check([string]$Name, [bool]$Ok, [string]$Detail) {
    $mark = if ($Ok) { 'OK     ' } else { 'MISSING' }
    Write-Host "$mark $Name $Detail"
}

# Only these two are public; nothing else from .env may go into the APK.
$public = @()
if (Test-Path $envFile) {
    $public = @(Get-Content $envFile | Where-Object { $_ -match '^(SUPABASE_URL|SUPABASE_ANON_KEY)=.+' })
}

if (-not $ApiUrl) {
    # The adapter with a route to the router: virtual adapters have none.
    $ip = Get-NetIPConfiguration | Where-Object IPv4DefaultGateway |
        Select-Object -First 1 | ForEach-Object { $_.IPv4Address.IPAddress }
    if ($ip) { $ApiUrl = "http://${ip}:8000" }
}

$freeGb = [math]::Round((Get-PSDrive -Name $root.Substring(0, 1)).Free / 1GB)
$sdk = Join-Path $env:LOCALAPPDATA 'Android\Sdk'
$devMode = (Get-ItemProperty 'HKLM:\SOFTWARE\Microsoft\Windows\CurrentVersion\AppModelUnlock' `
        -ErrorAction SilentlyContinue).AllowDevelopmentWithoutDevLicense -eq 1

Show-Check 'Python environment' (Test-Path $python) ''
Show-Check 'Public settings in .env' ($public.Count -eq 2) ''
Show-Check 'API address for the phone' ([bool]$ApiUrl) $ApiUrl
Show-Check 'Disk space (15 GB needed)' ($freeGb -ge 15) "$freeGb GB free"
Show-Check 'Android SDK (Flet can also download it)' (Test-Path $sdk) ''
Show-Check 'Windows Developer Mode (may be needed)' $devMode ''

if (-not $Build) {
    Write-Host "`nNothing was downloaded. Run again with -Build to create the APK."
    return
}
if ($public.Count -ne 2 -or -not $ApiUrl) { throw 'Fix the missing items above first.' }

$settings = @($public) + "BASTION_API_URL=$ApiUrl"
Set-Content -Path (Join-Path $root 'client\settings.env') -Value $settings -Encoding utf8

& $python -m pip install flet-cli==1.2.2
if ($LASTEXITCODE -ne 0) { throw 'flet-cli could not be installed.' }

$env:PYTHONUTF8 = '1'
Push-Location $root
try {
    & (Join-Path $root '.venv\Scripts\flet.exe') build apk client --split-per-abi --yes
    if ($LASTEXITCODE -ne 0) { throw 'The build failed; see the messages above.' }
}
finally { Pop-Location }

Get-ChildItem (Join-Path $root 'client\build\apk\*.apk') | Select-Object Name, Length
