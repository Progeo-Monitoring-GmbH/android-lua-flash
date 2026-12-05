<#
.SYNOPSIS
  Records the Play Console video for the connectedDevice foreground service on a real phone.

.DESCRIPTION
  Google wants a video that shows the app using FOREGROUND_SERVICE_CONNECTED_DEVICE
  (play-store/foreground-service-declaration.md). That needs real hardware: the phone with
  USB debugging, a microBOX board on the USB-OTG cable and/or a Teltonika router.

  The script guides through each part: it prints what to do, records the phone screen with
  adb screenrecord (touches shown) until you press Enter, and starts a new segment by itself
  when one reaches Android's 3-minute limit. At the end it puts an English title card in front
  of each part and joins everything with ffmpeg into one MP4 for upload (e.g. unlisted YouTube).

  Note: while recording over USB debugging, the phone's USB port is taken by the PC. For the
  flashing part connect adb over Wi-Fi first (adb tcpip / "Wireless debugging"), then plug the
  board in with the OTG cable.

.PARAMETER Parts     Which parts to record: flash, router or both (default).
.PARAMETER Out       The finished video (default build/play-video/fgs-connected-device.mp4).
.PARAMETER Serial    adb serial of the phone, if more than one device is connected.
#>
param(
    [ValidateSet('flash', 'router')]
    [string[]]$Parts = @('flash', 'router'),
    [string]$Out = (Join-Path $PSScriptRoot "..\build\play-video\fgs-connected-device.mp4"),
    [string]$Serial
)

$ErrorActionPreference = "Stop"
$package = "com.progeo.toolbox"
$sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } elseif ($env:ANDROID_SDK_ROOT) { $env:ANDROID_SDK_ROOT } else { "$env:LOCALAPPDATA\Android\Sdk" }
$adb = Join-Path $sdk "platform-tools\adb.exe"
$work = Join-Path ([IO.Path]::GetTempPath()) "progeo-toolbox-fgs-video"
Remove-Item -Recurse -Force $work -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force $work | Out-Null

if (-not (Test-Path $adb)) { throw "Not found: $adb. Install the Android SDK platform-tools or set ANDROID_HOME." }
$ffmpeg = (Get-Command ffmpeg -ErrorAction SilentlyContinue).Source
if (-not $ffmpeg) { throw "ffmpeg not found on PATH (https://ffmpeg.org/download.html)." }
$ffprobe = Join-Path (Split-Path $ffmpeg) "ffprobe.exe"
if (-not (Test-Path $ffprobe)) { $ffprobe = (Get-Command ffprobe -ErrorAction SilentlyContinue).Source }
if (-not $ffprobe) { throw "ffprobe not found (it comes with ffmpeg)." }

function Step([string]$text) { Write-Host "`n== $text" -ForegroundColor Cyan }

# Runs a native tool; stderr lines are taken as text (see tools/screenshots.ps1).
function Native {
    $exe = $args[0]
    $list = @($args | Select-Object -Skip 1 | ForEach-Object { $_ })
    $old = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    try {
        & $exe $list 2>&1 | ForEach-Object { if ($_ -is [System.Management.Automation.ErrorRecord]) { $_.Exception.Message } else { $_ } }
    } finally { $ErrorActionPreference = $old }
}
function Adb { Native $adb $args }

# --- phone ------------------------------------------------------------------

if (-not $Serial) {
    $phones = @((Adb devices) | Where-Object { $_ -match '^(\S+)\s+device$' -and $_ -notmatch '^emulator-' } | ForEach-Object { ($_ -split '\s+')[0] })
    if ($phones.Count -eq 0) { throw "No phone found. Connect it with USB debugging or adb over Wi-Fi (adb devices)." }
    if ($phones.Count -gt 1) { throw "More than one phone connected ($($phones -join ', ')): pass -Serial." }
    $Serial = $phones[0]
}
$env:ANDROID_SERIAL = $Serial
$model = ('' + (Adb shell getprop ro.product.model)).Trim()
$release = ('' + (Adb shell getprop ro.build.version.release)).Trim()
Write-Host "Using $Serial ($model, Android $release)"
if (-not ((Adb shell pm path $package) -match 'package:')) { throw "$package is not installed on the phone. Install the release build first (the debug build is com.progeo.toolbox.develop)." }

# --- recording --------------------------------------------------------------

$guide = @{
    flash  = @(
        "Teil 1: microBOX-Board flashen (USB-OTG)",
        "  1. App ist offen. Board mit dem OTG-Kabel anstecken, Profil wählen, Flashen starten.",
        "     Kurz die Benachrichtigungsleiste herunterziehen: 'ProGeo Toolbox' ist zu sehen.",
        "  2. Jumper setzen, RST drücken. Während 'Firmware wird geschrieben … %' läuft:",
        "     Home drücken, eine andere App öffnen, Benachrichtigung herunterziehen (Fortschritt läuft weiter).",
        "  3. Zurück in die App, den Ablauf zu Ende führen. Die Benachrichtigung verschwindet."
    )
    router = @(
        "Teil 2: Teltonika-Router einrichten (WLAN des Routers)",
        "  1. Router öffnen, Router-Etikett scannen, verbinden.",
        "     Benachrichtigungsleiste herunterziehen: 'Router' ist zu sehen.",
        "  2. Firmware-Update starten. Während des Uploads: Home drücken, Benachrichtigung zeigen.",
        "  3. Zurück in die App: Upload lief weiter, App wartet auf den Neustart. Sitzung schließen:",
        "     die Benachrichtigung verschwindet."
    )
}

# Records one part as segments of at most 3 minutes until Enter is pressed; returns the local files.
function Record-Part([string]$part) {
    Step ($guide[$part][0])
    $guide[$part] | Select-Object -Skip 1 | ForEach-Object { Write-Host $_ }
    Write-Host ""
    Read-Host "Enter startet die Aufnahme" | Out-Null
    Write-Host "Aufnahme läuft. Enter beendet diesen Teil." -ForegroundColor Green

    $files = New-Object System.Collections.Generic.List[string]
    $k = 0
    $stop = $false
    while (-not $stop) {
        $k++
        $remote = "/sdcard/fgs-$part-$k.mp4"
        # With the display off screenrecord writes an empty file (UNASSIGNED_LAYER_STACK).
        Adb shell input keyevent KEYCODE_WAKEUP
        $p = Start-Process -FilePath $adb -ArgumentList '-s', $Serial, 'shell', 'screenrecord', '--bit-rate', '8000000', '--time-limit', '180', $remote -PassThru -WindowStyle Hidden
        while (-not $p.HasExited) {
            if ([Console]::KeyAvailable -and [Console]::ReadKey($true).Key -eq 'Enter') {
                # SIGINT lets screenrecord finish the file properly. By PID: toybox pkill
                # also signals unrelated processes on some devices.
                Adb shell 'for p in $(pidof screenrecord); do kill -2 $p; done' | Out-Null
                $p.WaitForExit(10000) | Out-Null
                $stop = $true
                break
            }
            Start-Sleep -Milliseconds 200
        }
        if (-not $stop) { Write-Host "  3 Minuten erreicht, neues Segment" }
        Start-Sleep 1
        $local = Join-Path $work "$part-$k.mp4"
        Adb pull $remote $local | Out-Null
        Adb shell rm -f $remote
        if ((Test-Path $local) -and (Get-Item $local).Length -gt 0) { $files.Add($local) } else { Write-Warning "Segment $k is empty and is left out." }
    }
    Write-Host "  $($files.Count) Segment(e) aufgenommen"
    , $files
}

$touches = ("" + (Adb shell settings get system show_touches)).Trim()
$stayOn = ("" + (Adb shell settings get global stay_on_while_plugged_in)).Trim()
$recorded = [ordered]@{}
try {
    Adb shell settings put system show_touches 1
    # Keep the display on while recording (also over adb via Wi-Fi).
    Adb shell svc power stayon true
    Adb shell input keyevent KEYCODE_WAKEUP
    foreach ($part in $Parts) { $recorded[$part] = Record-Part $part }
} finally {
    Adb shell settings put system show_touches $(if ($touches -eq '1') { 1 } else { 0 })
    Adb shell settings put global stay_on_while_plugged_in $(if ($stayOn -match '^\d+$') { $stayOn } else { 0 })
}

# --- title cards ------------------------------------------------------------

$first = ($recorded.Values | ForEach-Object { $_ } | Select-Object -First 1)
if (-not $first) { throw "Nothing was recorded." }
$dims = (Native $ffprobe -v error -select_streams v:0 -show_entries 'stream=width,height' -of csv=p=0 $first | Select-Object -First 1) -split ','
# The shorter side becomes 720 px: phones in portrait, tablets usually in landscape.
$sw = [int]$dims[0]; $sh = [int]$dims[1]
if ($sw -le $sh) { $W = 720; $H = [int]([math]::Round(720 * $sh / $sw / 2) * 2) }
else { $H = 720; $W = [int]([math]::Round(720 * $sw / $sh / 2) * 2) }

Add-Type -AssemblyName System.Drawing
function Card([string]$path, [string]$title, [string]$body) {
    $bmp = New-Object System.Drawing.Bitmap $W, $H
    $g = [System.Drawing.Graphics]::FromImage($bmp)
    $g.TextRenderingHint = [System.Drawing.Text.TextRenderingHint]::AntiAliasGridFit
    $g.Clear([System.Drawing.Color]::FromArgb(27, 27, 31))
    $margin = 48
    $titleFont = New-Object System.Drawing.Font 'Segoe UI', 40, ([System.Drawing.FontStyle]::Bold), ([System.Drawing.GraphicsUnit]::Pixel)
    $bodyFont = New-Object System.Drawing.Font 'Segoe UI', 30, ([System.Drawing.FontStyle]::Regular), ([System.Drawing.GraphicsUnit]::Pixel)
    $width = $W - 2 * $margin
    $titleSize = $g.MeasureString($title, $titleFont, $width)
    $bodySize = $g.MeasureString($body, $bodyFont, $width)
    $y = [math]::Max($margin, ($H - $titleSize.Height - 32 - $bodySize.Height) / 2)
    $g.DrawString($title, $titleFont, [System.Drawing.Brushes]::White, (New-Object System.Drawing.RectangleF $margin, $y, $width, $titleSize.Height))
    $gray = New-Object System.Drawing.SolidBrush ([System.Drawing.Color]::FromArgb(205, 205, 212))
    $g.DrawString($body, $bodyFont, $gray, (New-Object System.Drawing.RectangleF $margin, ($y + $titleSize.Height + 32), $width, $bodySize.Height))
    $g.Dispose()
    $bmp.Save($path, [System.Drawing.Imaging.ImageFormat]::Png)
    $bmp.Dispose()
}

$cards = @{
    intro  = @("ProGeo Toolbox`nFOREGROUND_SERVICE_`nCONNECTED_DEVICE",
        "The foreground service of type connectedDevice runs only while the user runs a job on a device connected to the phone. It starts when the user starts the job, shows a notification with the current step and progress, and stops when the job ends.")
    flash  = @("Flashing a microBOX board over USB‑OTG",
        "The user starts flashing an ESP8266 board on the USB-OTG cable. Firmware, file system and configuration are written over several minutes while the user handles jumper and reset button on the board. The service keeps the USB transfer running when the user leaves the app.")
    router = @("Setting up a Teltonika router over its Wi-Fi",
        "The user connects to the router. The service keeps the connection to the router's Wi-Fi and web API open during the firmware upload and the router's restart, also when the user leaves the app. It ends when the session is closed.")
}
$n = 0
foreach ($p in $recorded.Keys) { $n++; $cards[$p][0] = "$n · " + $cards[$p][0] }

# --- joining ----------------------------------------------------------------

Step "Joining the video"
$inputs = New-Object System.Collections.Generic.List[string]
$count = 0
function Add-Card([string]$key, [int]$seconds) {
    $png = Join-Path $work "card-$key.png"
    Card $png $cards[$key][0] $cards[$key][1]
    $inputs.AddRange([string[]]@('-loop', '1', '-framerate', '30', '-t', "$seconds", '-i', $png))
    $script:count++
}
Add-Card 'intro' 6
foreach ($part in $recorded.Keys) {
    Add-Card $part 6
    foreach ($f in $recorded[$part]) { $inputs.AddRange([string[]]@('-i', $f)); $count++ }
}
# screenrecord writes a variable frame rate: bring every input to the same size and 30 fps.
$chains = (0..($count - 1) | ForEach-Object {
    "[${_}:v]scale=${W}:${H}:force_original_aspect_ratio=decrease,pad=${W}:${H}:(ow-iw)/2:(oh-ih)/2,setsar=1,fps=30,format=yuv420p[v$_]"
}) -join ';'
$labels = (0..($count - 1) | ForEach-Object { "[v$_]" }) -join ''
$filter = "$chains;${labels}concat=n=${count}:v=1:a=0[out]"

New-Item -ItemType Directory -Force (Split-Path $Out) | Out-Null
$args2 = @('-y', '-hide_banner', '-loglevel', 'error') + $inputs + @('-filter_complex', $filter, '-map', '[out]', '-c:v', 'libx264', '-crf', '20', '-preset', 'medium', '-movflags', '+faststart', $Out)
Native $ffmpeg $args2
if ($LASTEXITCODE -ne 0 -or -not (Test-Path $Out)) { throw "ffmpeg failed." }

$seconds = [double]((Native $ffprobe -v error -show_entries format=duration -of csv=p=0 $Out) | Select-Object -First 1)
Step ("Done: {0} ({1:N0} s)" -f (Resolve-Path $Out), $seconds)
Write-Host "Upload it as an unlisted YouTube video and paste the link into the Play Console"
Write-Host "(App content -> Foreground service permissions -> Connected device)."
