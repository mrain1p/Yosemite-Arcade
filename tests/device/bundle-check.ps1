# Does the app that Google Play would make from YosemiteArcade.aab install and start?
#
#   .\build.ps1 -Bundle
#   $env:ADB_SERIAL = 'emulator-5556'; tests\device\bundle-check.ps1
#
# A bundle is not installable itself: Play cuts APKs out of it. bundletool does the same here ("universal":
# one APK with everything), signed with the app's key, and this installs it, starts it and reads the crash log.
# Worth running before every upload: the bundle is packed by different rules than the APK (a squeezed sound
# file once stopped the app at its first screen, while the APK from the same code was fine).
# It installs over the app on that device and leaves the store copy there: use an emulator, not the TV.

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent (Split-Path -Parent $PSScriptRoot)
$aab = Join-Path $root 'YosemiteArcade.aab'
if (-not (Test-Path $aab)) { throw 'No YosemiteArcade.aab: run .\build.ps1 -Bundle first' }
$serial = $env:ADB_SERIAL
if (-not $serial) { throw 'Set ADB_SERIAL to the emulator to install on' }

$jdk = $env:JAVA_HOME
if (-not $jdk -or -not (Test-Path "$jdk\bin\java.exe")) {
    $jdk = Get-ChildItem 'C:\Program Files\Eclipse Adoptium' -Directory | Where-Object Name -match '^jdk-(1[7-9]|[2-9]\d)' |
           Sort-Object Name -Descending | Select-Object -First 1 -ExpandProperty FullName
}
$tool = Get-ChildItem (Join-Path $root 'libs') -Filter 'bundletool-all-*.jar' | Sort-Object Name -Descending |
        Select-Object -First 1 -ExpandProperty FullName
$pass = Join-Path $root '.keystore-pass'
if (-not $tool -or -not (Test-Path $pass)) { throw 'Needs libs\bundletool-all-*.jar and .keystore-pass (both come with .\build.ps1 -Bundle)' }

$work = Join-Path $root 'build-store\bundle-check'
Remove-Item $work -Recurse -Force -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force $work | Out-Null
$ErrorActionPreference = 'Continue'
& "$jdk\bin\java.exe" -jar $tool build-apks "--bundle=$aab" "--output=$work\universal.apks" --mode=universal `
    "--ks=$root\arcadetv-test.keystore" "--ks-pass=file:$pass" --ks-key-alias=arcadetv | Out-Null
if ($LASTEXITCODE) { throw 'bundletool build-apks failed' }
Copy-Item "$work\universal.apks" "$work\universal.zip"   # an .apks file is a zip; Expand-Archive goes by the name
Expand-Archive "$work\universal.zip" $work -Force

$pkg = 'com.yosemite.arcade'
& adb -s $serial install -r "$work\universal.apk" | Select-Object -Last 1
if ($LASTEXITCODE) { throw 'install failed' }
& adb -s $serial logcat -c
& adb -s $serial shell am force-stop $pkg
Start-Sleep -Seconds 1
& adb -s $serial shell am start -n "$pkg/.StartActivity" | Out-Null
Start-Sleep -Seconds 10
$perm = (& adb -s $serial shell "dumpsys package $pkg | grep -c REQUEST_INSTALL_PACKAGES").Trim()
$front = (& adb -s $serial shell "dumpsys window | grep mCurrentFocus | tail -1").Trim()
$crash = & adb -s $serial logcat -d -s AndroidRuntime:E
Write-Host "in front: $front"
Write-Host "install permission in the package: $perm (must be 0)"
if (($crash | Select-String 'FATAL EXCEPTION') -or $front -notmatch [regex]::Escape($pkg) -or $perm -ne '0') {
    $crash | Select-Object -First 12
    throw 'The app made from the bundle did not pass'
}
Write-Host 'OK: the app made from the bundle installs, starts and stays up'
