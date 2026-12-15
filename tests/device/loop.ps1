# Device/emulator test loop for Yosemite Arcade (Windows PowerShell).
#   .\tests\device\loop.ps1 install     build, install over the current copy, restart the app, connect DevTools
#   .\tests\device\loop.ps1 connect     (re)connect DevTools on localhost:9222 (needs Debug mode on in the app)
#   .\tests\device\loop.ps1 shot NAME   screenshot to tests\device\shots\NAME.png (git-ignored)
#   .\tests\device\loop.ps1 keys K1 K2  remote keys, e.g. DPAD_DOWN DPAD_CENTER BACK (300 ms apart)
#   .\tests\device\loop.ps1 log         the app's own event log (Debug mode on) + recent WebView errors
# Set ADB_SERIAL to pick a device when more than one is connected (e.g. the TV over Wi-Fi).
param([Parameter(Position = 0)][string]$cmd = 'connect', [Parameter(Position = 1, ValueFromRemainingArguments)][string[]]$rest)
$ErrorActionPreference = 'Stop'
$repo = Resolve-Path "$PSScriptRoot\..\.."
$sdkAdb = "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"
$adb = if (Test-Path $sdkAdb) { $sdkAdb } else { 'adb' }
$serial = if ($env:ADB_SERIAL) { @('-s', $env:ADB_SERIAL) } else { @() }
function Adb { & $adb @serial @args }
$pkg = 'com.yosemite.arcade'

function Connect {
    try { Adb forward --remove-all 2>$null | Out-Null } catch { }
    $sock = Adb shell cat /proc/net/unix | Select-String 'webview_devtools_remote_\d+' |
            ForEach-Object { $_.Matches[0].Value } | Select-Object -Last 1
    if (-not $sock) { Write-Host 'No WebView DevTools socket: is Debug mode on and RomM open in the app?'; return }
    Adb forward tcp:9222 "localabstract:$sock" | Out-Null
    $pages = (Invoke-WebRequest http://localhost:9222/json -UseBasicParsing).Content | ConvertFrom-Json
    $pages | Where-Object type -eq 'page' | ForEach-Object { Write-Host "DevTools: $($_.url)" }
}

switch ($cmd) {
    'install' {
        & "$repo\build.ps1" | Select-String -Pattern '^\[|OK ->|failed' | ForEach-Object { Write-Host $_ }
        # (a native program's failure doesn't stop the script by itself: without this the old build is tested)
        $said = & { $ErrorActionPreference = 'Continue'; Adb install -r "$repo\YosemiteArcade.apk" 2>&1 | ForEach-Object { "$_" } }
        if ($LASTEXITCODE -or ($said -match 'Failure|INSTALL_FAILED')) { throw "install failed: $($said -join ' ')" }
        Adb shell am force-stop $pkg
        # MainActivity isn't exported: launch like the TV's home screen does (straight into RomM by
        # default); if the Yosemite Arcade home stays up instead, press its Play
        # the launcher's account chooser can pop up over a freshly started app: retry until we're in front
        for ($try = 0; $try -lt 4; $try++) {
            Adb shell am start -a android.intent.action.MAIN -n "$pkg/.StartActivity" | Out-Null
            Start-Sleep 5   # a press before the window has focus is lost
            if ((Adb shell dumpsys window) -match "mCurrentFocus=.*$pkg") { break }
        }
        if ((Adb shell dumpsys window) -match 'mCurrentFocus=.*StartActivity') { Adb shell input keyevent KEYCODE_DPAD_CENTER }
        Start-Sleep 6
        if (-not ((Adb shell dumpsys window) -match "mCurrentFocus=.*$pkg")) { Write-Host 'Yosemite Arcade is not in front (the TV launcher may have come up): check a screenshot'; exit 1 }
        Connect
    }
    'connect' { Connect }
    'shot' {
        $dir = "$PSScriptRoot\shots"; New-Item -ItemType Directory -Force $dir | Out-Null
        $name = if ($rest) { $rest[0] } else { 'shot' }
        # screencap via a file: PowerShell 5.1 mangles binary pipes (exec-out ... > file)
        Adb shell screencap -p /sdcard/arcade-shot.png
        Adb pull /sdcard/arcade-shot.png "$dir\$name.png" | Out-Null
        Write-Host "$dir\$name.png"
    }
    'keys' {
        foreach ($k in $rest) {
            # Only ever press keys into Yosemite Arcade: after a restart the Google TV launcher can come up
            # (its "Choose an account" screen), and an OK there opens Google sign-in.
            if (-not ((Adb shell dumpsys window) -match "mCurrentFocus=.*$pkg")) {
                Write-Host "Not pressing $k : Yosemite Arcade isn't the app in front"; exit 1
            }
            if ($k -eq 'LONGBACK') { Adb shell input keyevent --longpress KEYCODE_BACK }
            else { Adb shell input keyevent "KEYCODE_$k" }
            Start-Sleep -Milliseconds 300
        }
    }
    'log' {
        # where DebugLog writes it (run-as needs a debuggable app, which the build never makes)
        Adb shell cat "/sdcard/Android/data/$pkg/files/debug-log.txt"
        Adb logcat -d -t 200 -s chromium:E AndroidRuntime:E
    }
    default { Write-Host "unknown command $cmd" }
}
