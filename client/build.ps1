$ErrorActionPreference = "Stop"

$Root = Split-Path -Parent $MyInvocation.MyCommand.Path
$Sdk = "$env:LOCALAPPDATA\Android\Sdk"
$BuildTools = "$Sdk\build-tools\34.0.0"
$AndroidJar = "$Sdk\platforms\android-34\android.jar"
$JavaBin = "C:\Program Files\Java\jdk-17\bin"
if (-not (Test-Path "$JavaBin\javac.exe")) { $JavaBin = "$env:JAVA_HOME\bin" }

$BuildDir = Join-Path $Root "build"
$ObjDir = Join-Path $BuildDir "obj"
$GenDir = Join-Path $BuildDir "gen"
$ResCompiled = Join-Path $BuildDir "res_compiled"
$DexDir = Join-Path $BuildDir "dex"
$DrawableDir = Join-Path $Root "res\drawable-xhdpi"

New-Item -ItemType Directory -Force -Path $BuildDir, $ObjDir, $GenDir, $ResCompiled, $DexDir, $DrawableDir | Out-Null
Add-Type -AssemblyName System.Drawing

function New-HotelAssets {
    # TV Banner 320x180
    $bmp = New-Object System.Drawing.Bitmap(320, 180)
    $g = [System.Drawing.Graphics]::FromImage($bmp)
    $g.SmoothingMode = [System.Drawing.Drawing2D.SmoothingMode]::AntiAlias
    $g.TextRenderingHint = [System.Drawing.Text.TextRenderingHint]::AntiAliasGridFit

    $rect = New-Object System.Drawing.Rectangle(0, 0, 320, 180)
    $bg = New-Object System.Drawing.Drawing2D.LinearGradientBrush(
        $rect,
        [System.Drawing.Color]::FromArgb(255, 12, 16, 24),
        [System.Drawing.Color]::FromArgb(255, 34, 28, 18),
        35)
    $g.FillRectangle($bg, $rect)

    $gold = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::FromArgb(255, 212, 168, 83))
    $dark = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::FromArgb(255, 12, 16, 24))
    $white = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::FromArgb(255, 248, 250, 252))

    $g.FillRectangle($gold, 28, 52, 56, 56)
    $emFont = New-Object System.Drawing.Font("Segoe UI", 28, [System.Drawing.FontStyle]::Bold)
    $g.DrawString("H", $emFont, $dark, 38, 54)

    $tFont = New-Object System.Drawing.Font("Segoe UI", 24, [System.Drawing.FontStyle]::Bold)
    $sFont = New-Object System.Drawing.Font("Segoe UI", 9.5, [System.Drawing.FontStyle]::Bold)
    $g.DrawString("HotelGTV", $tFont, $white, 98, 50)
    $g.DrawString("HOSPITALITY TV SHELL", $sFont, $gold, 101, 94)

    $bmp.Save((Join-Path $DrawableDir "tv_banner.png"), [System.Drawing.Imaging.ImageFormat]::Png)
    $g.Dispose(); $bmp.Dispose()

    # Icon 192x192
    $ib = New-Object System.Drawing.Bitmap(192, 192)
    $ig = [System.Drawing.Graphics]::FromImage($ib)
    $ig.SmoothingMode = [System.Drawing.Drawing2D.SmoothingMode]::AntiAlias
    $ig.TextRenderingHint = [System.Drawing.Text.TextRenderingHint]::AntiAliasGridFit
    $ir = New-Object System.Drawing.Rectangle(0, 0, 192, 192)
    $ibg = New-Object System.Drawing.Drawing2D.LinearGradientBrush(
        $ir,
        [System.Drawing.Color]::FromArgb(255, 12, 16, 24),
        [System.Drawing.Color]::FromArgb(255, 42, 34, 20),
        45)
    $ig.FillRectangle($ibg, $ir)
    $ig.FillRectangle($gold, 34, 34, 124, 124)
    $ifont = New-Object System.Drawing.Font("Segoe UI", 68, [System.Drawing.FontStyle]::Bold)
    $ig.DrawString("H", $ifont, $dark, 54, 34)
    $ib.Save((Join-Path $DrawableDir "app_icon.png"), [System.Drawing.Imaging.ImageFormat]::Png)
    $ig.Dispose(); $ib.Dispose()
}

Write-Host "[1/6] Generating HotelGTV banner & icon..."
New-HotelAssets

Write-Host "[2/6] Compiling resources with aapt2..."
& "$BuildTools\aapt2.exe" compile --dir (Join-Path $Root "res") -o (Join-Path $ResCompiled "resources.zip")
if ($LASTEXITCODE -ne 0) { throw "aapt2 compile failed" }

$UnsignedApk = Join-Path $BuildDir "hotelgtv-unsigned.apk"
& "$BuildTools\aapt2.exe" link `
    -I $AndroidJar `
    --manifest (Join-Path $Root "AndroidManifest.xml") `
    --java $GenDir `
    -o $UnsignedApk `
    (Join-Path $ResCompiled "resources.zip")
if ($LASTEXITCODE -ne 0) { throw "aapt2 link failed" }

Write-Host "[3/6] Compiling Java sources..."
Remove-Item -Recurse -Force $ObjDir -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force -Path $ObjDir | Out-Null
$JavaFiles = @(Get-ChildItem -Path (Join-Path $Root "src"), $GenDir -Filter "*.java" -Recurse | Select-Object -ExpandProperty FullName)
& "$JavaBin\javac.exe" -encoding UTF-8 --release 11 -classpath $AndroidJar -d $ObjDir $JavaFiles
if ($LASTEXITCODE -ne 0) { throw "javac failed" }

Write-Host "[4/6] Dexing with d8..."
$ClassesJar = Join-Path $BuildDir "classes.jar"
& "$JavaBin\jar.exe" cf $ClassesJar -C $ObjDir .
if ($LASTEXITCODE -ne 0) { throw "jar cf failed" }
& "$BuildTools\d8.bat" --lib $AndroidJar --min-api 28 --output $DexDir $ClassesJar
if ($LASTEXITCODE -ne 0) { throw "d8 failed" }

Write-Host "[5/6] Packaging classes.dex & zipalign..."
Push-Location $DexDir
& "$JavaBin\jar.exe" uf $UnsignedApk classes.dex
if ($LASTEXITCODE -ne 0) { Pop-Location; throw "jar uf failed" }
Pop-Location

$AlignedApk = Join-Path $BuildDir "hotelgtv-aligned.apk"
& "$BuildTools\zipalign.exe" -f 4 $UnsignedApk $AlignedApk
if ($LASTEXITCODE -ne 0) { throw "zipalign failed" }

Write-Host "[6/6] Signing APK..."
$Keystore = Join-Path $BuildDir "debug.keystore"
if (-not (Test-Path $Keystore)) {
    & "$JavaBin\keytool.exe" -genkeypair -v -keystore $Keystore -storepass android -alias androiddebugkey -keypass android -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=HotelGTV,O=Android,C=US" | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "keytool failed" }
}

$FinalApk = Join-Path $BuildDir "HotelGTV.apk"
& "$BuildTools\apksigner.bat" sign --ks $Keystore --ks-pass pass:android --key-pass pass:android --ks-key-alias androiddebugkey --out $FinalApk $AlignedApk
if ($LASTEXITCODE -ne 0) { throw "apksigner failed" }

$sizeKb = [Math]::Round((Get-Item $FinalApk).Length / 1024, 1)
Write-Host "SUCCESS: Built $FinalApk ($sizeKb KB)"
