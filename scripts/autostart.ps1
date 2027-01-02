# Starts Bastion quietly when you sign in to Windows, so the phone can reach it.
#   .\scripts\autostart.ps1        turn on
#   .\scripts\autostart.ps1 -Off   turn off
param([switch]$Off)

$link = Join-Path ([Environment]::GetFolderPath('Startup')) 'Bastion.lnk'

if ($Off) {
    Remove-Item $link -ErrorAction SilentlyContinue
    Write-Host 'Bastion no longer starts with Windows.'
    return
}

$open = Join-Path $PSScriptRoot 'open.ps1'
$shortcut = (New-Object -ComObject WScript.Shell).CreateShortcut($link)
$shortcut.TargetPath = (Get-Command powershell.exe).Source
$shortcut.Arguments =
    "-NoProfile -ExecutionPolicy Bypass -WindowStyle Hidden -File `"$open`" -NoBrowser"
$shortcut.WorkingDirectory = Split-Path $PSScriptRoot -Parent
$icon = Join-Path $shortcut.WorkingDirectory 'client\assets\bastion.ico'
$shortcut.IconLocation = "$icon,0"
$shortcut.WindowStyle = 7
$shortcut.Save()
Write-Host 'Bastion will start when you sign in to Windows.'
