<#
.SYNOPSIS
  Zero-touch HotelGTV provisioner for any Google TV or Android TV device (single room or batch CSV).

.EXAMPLE
  # Provision a single room TV over LAN and set HotelGTV as the default kiosk launcher
  .\scripts\provision-room.ps1 -TvIp 192.168.1.50 -Room 204 -ServerUrl http://192.168.1.10:5080 -SetDefaultLauncher

.EXAMPLE
  # Batch provision an entire floor/property from rooms.csv (columns: ip,room)
  .\scripts\provision-room.ps1 -CsvFile .\scripts\rooms.example.csv -ServerUrl http://192.168.1.10:5080 -SetDefaultLauncher

.EXAMPLE
  # Revert a room TV back to its stock Google TV / Android TV launcher (zero data loss)
  .\scripts\provision-room.ps1 -TvIp 192.168.1.50 -RevertToStock
#>
param(
    [string]$TvIp,
    [string]$Serial,
    [string]$Room,
    [string]$ServerUrl,
    [string]$CsvFile,
    [string]$ApkPath,
    [string]$LocalOfflinePin,
    [switch]$SetDefaultLauncher,
    [switch]$AdbReverse,
    [switch]$RevertToStock,
    [switch]$SkipVerify
)

$ErrorActionPreference = "Stop"
$RepoRoot = Split-Path -Parent (Split-Path -Parent $MyInvocation.MyCommand.Path)

function Find-Adb {
    $cmd = Get-Command adb -ErrorAction SilentlyContinue
    if ($cmd) { return $cmd.Source }
    foreach ($p in @(
        "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe",
        "C:\platform-tools\adb.exe",
        "D:\platform-tools\adb.exe"
    )) {
        if (Test-Path $p) { return $p }
    }
    throw "ADB not found. Install Platform Tools with: winget install Google.PlatformTools"
}

function Resolve-ApkPath {
    param([string]$ExplicitPath)
    if ($ExplicitPath) {
        if (-not (Test-Path $ExplicitPath)) { throw "APK not found: $ExplicitPath" }
        return (Resolve-Path $ExplicitPath).Path
    }
    $localBuilt = Join-Path $RepoRoot "client\build\HotelGTV.apk"
    if (Test-Path $localBuilt) {
        Write-Host "[APK] Using local build: $localBuilt" -ForegroundColor Cyan
        return $localBuilt
    }
    $cacheDir = Join-Path $RepoRoot "scripts\.cache"
    New-Item -ItemType Directory -Force -Path $cacheDir | Out-Null
    Write-Host "[APK] Fetching latest HotelGTV release from GitHub..." -ForegroundColor Cyan
    $rel = Invoke-RestMethod -Uri "https://api.github.com/repos/ssfdre38/hotelgtv-shell/releases/latest" -Headers @{ "User-Agent" = "HotelGTV-Provisioner" }
    $asset = $rel.assets | Where-Object { $_.name -like "*.apk" } | Select-Object -First 1
    if (-not $asset) { throw "No APK asset found in latest GitHub release." }
    $dlPath = Join-Path $cacheDir $asset.name
    if (-not (Test-Path $dlPath)) {
        Invoke-WebRequest -Uri $asset.browser_download_url -OutFile $dlPath -UseBasicParsing
    }
    Write-Host "[APK] Downloaded $($asset.name) ($($rel.tag_name))" -ForegroundColor Green
    return $dlPath
}

function Detect-LocalServerUrl {
    $ips = Get-NetIPAddress -AddressFamily IPv4 -ErrorAction SilentlyContinue |
        Where-Object {
            $_.IPAddress -match '^(192\.168\.|10\.|172\.(1[6-9]|2[0-9]|3[0-1])\.)' -and
            $_.InterfaceAlias -notmatch 'Loopback|vEthernet|VirtualBox|VMware|Tailscale|WireGuard|wt0'
        } | Select-Object -ExpandProperty IPAddress
    $first = $ips | Select-Object -First 1
    if ($first) { return "http://${first}:5080" }
    return "http://127.0.0.1:5080"
}

function Connect-Target {
    param([string]$Adb, [string]$Ip, [string]$Ser)
    if ($Ser) { return $Ser }
    $endpoint = if ($Ip -match ':\d+$') { $Ip } else { "${Ip}:5555" }
    Write-Host "  -> Connecting to $endpoint ..." -ForegroundColor Gray
    & $Adb connect $endpoint | Out-Null

    for ($i = 0; $i -lt 15; $i++) {
        $line = (& $Adb devices) | Where-Object { $_ -like "$endpoint*" } | Select-Object -First 1
        if ($line -match '\s+device\b') { return $endpoint }
        if ($line -match '\s+unauthorized\b') {
            if ($i -eq 0) {
                Write-Host "  !! Accept 'Allow USB debugging' on the TV screen ($endpoint)..." -ForegroundColor Yellow
            }
            Start-Sleep -Seconds 2
            continue
        }
        Start-Sleep -Seconds 1
    }
    throw "Could not authorize ADB connection to $endpoint. Ensure USB/Network debugging is ON."
}

function Set-DefaultHome {
    param([string]$Adb, [string]$Target)
    $pkgs = (& $Adb -s $Target shell pm list packages) -join "`n"
    if ($pkgs -match 'package:com\.google\.android\.apps\.tv\.launcherx\b') {
        Write-Host "  -> Detected Google TV OS: disabling launcherx & setupwraith..." -ForegroundColor Cyan
        & $Adb -s $Target shell pm disable-user --user 0 com.google.android.apps.tv.launcherx | Out-Null
        if ($pkgs -match 'package:com\.google\.android\.tungsten\.setupwraith\b') {
            & $Adb -s $Target shell pm disable-user --user 0 com.google.android.tungsten.setupwraith | Out-Null
        }
    } elseif ($pkgs -match 'package:com\.google\.android\.tvlauncher\b') {
        Write-Host "  -> Detected Classic Android TV OS: disabling tvlauncher..." -ForegroundColor Cyan
        & $Adb -s $Target shell pm disable-user --user 0 com.google.android.tvlauncher | Out-Null
    } else {
        Write-Host "  -> OEM Android TV launcher detected; setting HotelGTV as HOME activity..." -ForegroundColor Cyan
    }
    & $Adb -s $Target shell cmd package set-home-activity com.hotelgtv.shell/.MainActivity | Out-Null
}

function Restore-StockHome {
    param([string]$Adb, [string]$Target)
    $pkgs = (& $Adb -s $Target shell pm list packages) -join "`n"
    if ($pkgs -match 'package:com\.google\.android\.tungsten\.setupwraith\b') {
        & $Adb -s $Target shell pm enable com.google.android.tungsten.setupwraith | Out-Null
    }
    if ($pkgs -match 'package:com\.google\.android\.apps\.tv\.launcherx\b') {
        & $Adb -s $Target shell pm enable com.google.android.apps.tv.launcherx | Out-Null
    }
    if ($pkgs -match 'package:com\.google\.android\.tvlauncher\b') {
        & $Adb -s $Target shell pm enable com.google.android.tvlauncher | Out-Null
    }
    Write-Host "  [OK] Stock launcher re-enabled on $Target" -ForegroundColor Green
}

function Provision-SingleRoom {
    param([string]$Adb, [string]$Apk, [string]$Ip, [string]$Ser, [string]$RoomNum, [string]$SrvUrl)
    $label = if ($RoomNum) { "Room $RoomNum ($Ip$Ser)" } else { "$Ip$Ser" }
    Write-Host "`n=== Provisioning $label ===" -ForegroundColor White

    $target = Connect-Target -Adb $Adb -Ip $Ip -Ser $Ser

    if ($RevertToStock) {
        Restore-StockHome -Adb $Adb -Target $target
        return [PSCustomObject]@{ Room = $RoomNum; Target = $target; Status = "Reverted to Stock" }
    }

    Write-Host "  -> Installing HotelGTV APK..." -ForegroundColor Gray
    & $Adb -s $target install -r $Apk | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "adb install failed on $target" }

    if ($AdbReverse) {
        & $Adb -s $target reverse tcp:5080 tcp:5080 | Out-Null
    }

    Write-Host "  -> Configuring Room '$RoomNum' -> Server '$SrvUrl'..." -ForegroundColor Gray
    $startArgs = @("-s", $target, "shell", "am", "start", "-n", "com.hotelgtv.shell/.MainActivity")
    if ($RoomNum) { $startArgs += @("--es", "hotel_room", $RoomNum) }
    if ($SrvUrl) { $startArgs += @("--es", "hotel_server", $SrvUrl) }
    if ($LocalOfflinePin) { $startArgs += @("--es", "hotel_pin", $LocalOfflinePin) }
    & $Adb @startArgs | Out-Null

    if ($SetDefaultLauncher) {
        Set-DefaultHome -Adb $Adb -Target $target
    }

    $verified = "Installed"
    if (-not $SkipVerify -and $SrvUrl -and $RoomNum) {
        $checkBase = if ($AdbReverse) { "http://127.0.0.1:5080" } else { $SrvUrl.TrimEnd('/') }
        Write-Host "  -> Waiting for Room $RoomNum heartbeat on $checkBase ..." -ForegroundColor Gray
        for ($w = 0; $w -lt 8; $w++) {
            Start-Sleep -Seconds 1
            try {
                $rooms = Invoke-RestMethod -Uri "$checkBase/api/rooms" -TimeoutSec 2
                $hit = $rooms | Where-Object { $_.roomNumber -eq $RoomNum -and $_.online -eq $true } | Select-Object -First 1
                if ($hit) {
                    $verified = "ONLINE ($($hit.deviceModel) v$($hit.appVersion))"
                    break
                }
            } catch {
            }
        }
    }

    Write-Host "  [OK] Room $RoomNum -> $verified" -ForegroundColor Green
    return [PSCustomObject]@{ Room = $RoomNum; Target = $target; Status = $verified }
}

$adbExe = Find-Adb
if (-not $ServerUrl -and -not $RevertToStock) {
    $ServerUrl = if ($AdbReverse) { "http://127.0.0.1:5080" } else { Detect-LocalServerUrl }
    Write-Host "[Server] Auto-selected ServerUrl: $ServerUrl" -ForegroundColor Cyan
}

$apkFile = if ($RevertToStock) { "" } else { Resolve-ApkPath -ExplicitPath $ApkPath }
$results = @()

if ($CsvFile) {
    if (-not (Test-Path $CsvFile)) { throw "CSV file not found: $CsvFile" }
    $rows = Import-Csv $CsvFile
    foreach ($row in $rows) {
        if (-not $row.ip -and -not $row.serial) { continue }
        try {
            $results += Provision-SingleRoom -Adb $adbExe -Apk $apkFile -Ip $row.ip -Ser $row.serial -RoomNum $row.room -SrvUrl $ServerUrl
        } catch {
            Write-Host "  [FAIL] Room $($row.room) ($($row.ip)): $($_.Exception.Message)" -ForegroundColor Red
            $results += [PSCustomObject]@{ Room = $row.room; Target = $row.ip; Status = "FAILED: $($_.Exception.Message)" }
        }
    }
} else {
    if (-not $TvIp -and -not $Serial) {
        throw "Specify -TvIp <IP> (or -Serial <USB_ID>) or -CsvFile <rooms.csv>."
    }
    if (-not $Room -and -not $RevertToStock) {
        throw "Specify -Room <RoomNumber> (e.g. -Room 204)."
    }
    $results += Provision-SingleRoom -Adb $adbExe -Apk $apkFile -Ip $TvIp -Ser $Serial -RoomNum $Room -SrvUrl $ServerUrl
}

Write-Host "`n=== Provisioning Summary ===" -ForegroundColor Cyan
$results | Format-Table -AutoSize
