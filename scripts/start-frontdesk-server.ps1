<#
.SYNOPSIS
  Starts HotelGTV.Server on a Windows Front Desk PC, displays the LAN management URL,
  and optionally configures Private/Domain firewall rules or auto-start on Windows login.

.EXAMPLE
  .\scripts\start-frontdesk-server.ps1

.EXAMPLE
  # Run as Administrator once to allow Private/Domain LAN TVs through Windows Firewall + auto-start on boot
  .\scripts\start-frontdesk-server.ps1 -SetupFirewall -InstallStartupShortcut
#>
param(
    [switch]$SetupFirewall,
    [switch]$InstallStartupShortcut,
    [switch]$OpenBrowser
)

$ErrorActionPreference = "Stop"
$RepoRoot = Split-Path -Parent (Split-Path -Parent $MyInvocation.MyCommand.Path)
$Proj = Join-Path $RepoRoot "server\HotelGTV.Server\HotelGTV.Server.csproj"

if (-not (Get-Command dotnet -ErrorAction SilentlyContinue)) {
    throw ".NET 10 SDK/Runtime not found. Install from https://dotnet.microsoft.com/download"
}

if ($SetupFirewall) {
    Write-Host "[Firewall] Adding Private/Domain rules for HotelGTV (TCP 5080, UDP 5081)..." -ForegroundColor Cyan
    if (-not (Get-NetFirewallRule -DisplayName "HotelGTV Server HTTP (TCP 5080)" -ErrorAction SilentlyContinue)) {
        New-NetFirewallRule -DisplayName "HotelGTV Server HTTP (TCP 5080)" -Direction Inbound -Protocol TCP -LocalPort 5080 -Action Allow -Profile Private,Domain | Out-Null
    }
    if (-not (Get-NetFirewallRule -DisplayName "HotelGTV LAN Discovery (UDP 5081)" -ErrorAction SilentlyContinue)) {
        New-NetFirewallRule -DisplayName "HotelGTV LAN Discovery (UDP 5081)" -Direction Inbound -Protocol UDP -LocalPort 5081 -Action Allow -Profile Private,Domain | Out-Null
    }
    Write-Host "[Firewall] Rules ready (Private & Domain LAN profiles only)." -ForegroundColor Green
}

if ($InstallStartupShortcut) {
    $startupDir = [Environment]::GetFolderPath("Startup")
    $lnkPath = Join-Path $startupDir "HotelGTV Front Desk Server.lnk"
    $ws = New-Object -ComObject WScript.Shell
    $sc = $ws.CreateShortcut($lnkPath)
    $sc.TargetPath = "powershell.exe"
    $sc.Arguments = "-WindowStyle Minimized -ExecutionPolicy Bypass -File `"$($MyInvocation.MyCommand.Path)`""
    $sc.WorkingDirectory = $RepoRoot
    $sc.Save()
    Write-Host "[Startup] Added Windows login shortcut: $lnkPath" -ForegroundColor Green
}

$lanIp = (Get-NetIPAddress -AddressFamily IPv4 -ErrorAction SilentlyContinue |
    Where-Object {
        $_.IPAddress -match '^(192\.168\.|10\.|172\.(1[6-9]|2[0-9]|3[0-1])\.)' -and
        $_.InterfaceAlias -notmatch 'Loopback|vEthernet|VirtualBox|VMware|Tailscale|WireGuard|wt0'
    } | Select-Object -First 1 -ExpandProperty IPAddress)

Write-Host "`n=======================================================" -ForegroundColor Yellow
Write-Host "  HotelGTV Front Desk Server" -ForegroundColor White
Write-Host "  Local Console : http://localhost:5080" -ForegroundColor Cyan
if ($lanIp) {
    Write-Host "  LAN TV URL    : http://${lanIp}:5080" -ForegroundColor Green
    Write-Host "  Provision Cmd : .\scripts\provision-room.ps1 -TvIp <TV_IP> -Room 101 -ServerUrl http://${lanIp}:5080 -SetDefaultLauncher" -ForegroundColor Gray
}
Write-Host "=======================================================`n" -ForegroundColor Yellow

if ($OpenBrowser) {
    Start-Process "http://localhost:5080"
}

& dotnet run --project $Proj
