# After-release sweep: what the app on a device has been complaining about, and three numbers worth watching.
# It only reads. It presses nothing, starts nothing and changes nothing on the device.
#
#   powershell -ExecutionPolicy Bypass -File tests\device\after-release.ps1              # the device in ADB_SERIAL
#   powershell -ExecutionPolicy Bypass -File tests\device\after-release.ps1 -Serial <adb serial>
#   powershell -ExecutionPolicy Bypass -File tests\device\after-release.ps1 -Record <file.csv>   # also append a row
#
# Prints:
#   1. crashes of the app that Android still remembers (logcat's crash buffer)
#   2. ERROR / CRASH / NETWORK lines from the app's own event log (Settings, Updates & about shows the same log)
#   3. memory: total, and how many screens and web views are alive. Open and close the main screens, press
#      Home, then run this: more than one or two Activities, or a WebView count that keeps growing between
#      runs, is a leak, and this TV is 32-bit.
#   4. frames: how many the app drew since it started and how many were slow. For one screen, use gfx.sh.
# With -Record it appends date, device, version and the numbers to a CSV, so a pass can be compared with the
# last one. Keep that file out of the repo (design\ is git-ignored).
# Exit code 1 when the app crashed since the device last cleared its crash buffer, else 0.
param([string]$Serial = $env:ADB_SERIAL, [string]$Record = '')
$ErrorActionPreference = 'Continue'
$pkg = 'com.yosemite.arcade'
$adb = (Get-Command adb -ErrorAction SilentlyContinue).Source
if (-not $adb) { foreach ($s in @($env:ANDROID_HOME, $env:ANDROID_SDK_ROOT, "$env:LOCALAPPDATA\Android\Sdk", 'C:\Android')) { if ($s -and (Test-Path "$s\platform-tools\adb.exe")) { $adb = "$s\platform-tools\adb.exe"; break } } }
if (-not $adb) { Write-Host 'adb not found'; exit 2 }
$sel = if ($Serial) { @('-s', $Serial) } else { @() }
function Adb { & $adb @sel @args 2>$null }

$state = (Adb get-state) -join ''
if ($state -ne 'device') { Write-Host "No device answering (adb get-state: '$state'). Set ADB_SERIAL or pass -Serial."; exit 2 }
$model = ((Adb shell getprop ro.product.model) -join '').Trim()
$sdk = ((Adb shell getprop ro.build.version.sdk) -join '').Trim()
$ver = ((Adb shell dumpsys package $pkg) | Select-String 'versionName=' | Select-Object -First 1) -replace '.*versionName=', ''
if (-not $ver) { Write-Host "$pkg is not installed on $model"; exit 2 }
Write-Host "== $model (Android API $sdk), Yosemite Arcade $ver"

Write-Host "`n-- 1. crashes Android remembers"
$crash = @(Adb logcat -b crash -d -v time) | Where-Object { $_ }
$mine = @(); $take = $false
foreach ($l in $crash) {
    if ($l -match 'FATAL EXCEPTION|ANR in') { $take = $false }
    if ($l -match "Process: $([regex]::Escape($pkg))|ANR in $([regex]::Escape($pkg))") { $take = $true }
    if ($take) { $mine += $l }
}
$crashes = @($mine | Where-Object { $_ -match "Process: |ANR in " }).Count
if ($crashes) { $mine | Select-Object -First 60 | ForEach-Object { Write-Host "  $_" } } else { Write-Host '  none' }

Write-Host "`n-- 2. the app's event log: errors"
$log = @(Adb shell cat "/sdcard/Android/data/$pkg/files/debug-log.txt")
if (-not $log) { $log = @(Adb shell run-as $pkg cat files/debug-log.txt) }
$bad = @($log | Where-Object { $_ -match '^\d\d:\d\d:\d\d\s+(ERROR|CRASH|NETWORK)\s' })
if (-not $log) { Write-Host '  (no event log file: it exists only while Debug mode is on. Settings, Updates & about shows the log; logcat -s ArcadeTV has the live lines, also only while Debug mode is on)' }
elseif ($bad) { $bad | Select-Object -Last 40 | ForEach-Object { Write-Host "  $_" }; Write-Host "  ($($bad.Count) of $($log.Count) lines; the log holds times, not dates)" }
else { Write-Host "  none in $($log.Count) lines" }

Write-Host "`n-- 3. memory"
$mem = @(Adb shell dumpsys meminfo $pkg)
function Pick($pattern) { $m = $mem | Select-String $pattern | Select-Object -First 1; if ($m) { $m.Matches[0].Groups[1].Value } else { '' } }
$pss = Pick 'TOTAL(?: PSS)?:?\s+(\d+)'
$acts = Pick 'Activities:\s+(\d+)'
$views = Pick 'Views:\s+(\d+)'
$webs = Pick 'WebViews:\s+(\d+)'
if ($pss) {
    Write-Host ("  total {0} MB, Activities {1}, Views {2}, WebViews {3}" -f [math]::Round([int]$pss / 1024), $acts, $views, $webs)
} else { Write-Host '  the app is not running (open it, walk the main screens, press Home, run again)' }

Write-Host "`n-- 4. frames since the app started"
$gfx = @(Adb shell dumpsys gfxinfo $pkg)
function Gfx($pattern) { $m = $gfx | Select-String $pattern | Select-Object -First 1; if ($m) { $m.Matches[0].Groups[1].Value } else { '' } }
$frames = Gfx 'Total frames rendered:\s+(\d+)'
$jank = Gfx 'Janky frames:\s+\d+\s+\(([\d.]+)%\)'
$p90 = Gfx '90th percentile:\s+(\d+)ms'
$p99 = Gfx '99th percentile:\s+(\d+)ms'
if ($frames) { Write-Host "  $frames frames, $jank% slow, 90th $p90 ms, 99th $p99 ms" } else { Write-Host '  no frame numbers (app not running)' }

if ($Record) {
    if (-not (Test-Path $Record)) { 'date,device,api,version,crashes,log_errors,pss_mb,activities,views,webviews,frames,slow_pct,p90_ms,p99_ms' | Out-File $Record -Encoding utf8 }
    $pssMb = if ($pss) { [math]::Round([int]$pss / 1024) } else { '' }
    ((Get-Date -Format 'yyyy-MM-dd HH:mm'), $model, $sdk, $ver.Trim(), $crashes, $bad.Count, $pssMb, $acts, $views, $webs, $frames, $jank, $p90, $p99) -join ',' | Out-File $Record -Append -Encoding utf8
    Write-Host "`nrow added to $Record"
}
if ($crashes) { exit 1 } else { exit 0 }
