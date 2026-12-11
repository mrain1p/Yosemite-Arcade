# Puts this folder's build on every device adb can reach, so work that is on main but not released yet can be
# tried on the real devices before a release is cut.
#
#   .\tests\device\install-all.ps1             builds, then installs on every device adb lists
#   .\tests\device\install-all.ps1 -NoBuild    installs YosemiteArcade.apk as it is
#   .\tests\device\install-all.ps1 -Force      also where a game is on screen (see below)
#   .\tests\device\install-all.ps1 -Only emulator-5554,192.168.1.50:5555     only these
#
# Devices on the network are connected first when their adb addresses are in the environment variable
# ARCADE_DEVICES (comma-separated, "address:port"); a device that is asleep or off is named and skipped.
# The real addresses are in .claude\OPERATOR.local.md, never in this repository.
#
# What it will not do:
#   - Install over a running game. Installing stops the app; the game would go on holding its console on the
#     server ("Your game is still running" at the next start). Such a device is skipped unless -Force.
#   - Change the version. The build carries the last release's number until a release bumps it, so the device
#     is offered the next release as usual. Two devices showing the same version can therefore hold different
#     builds: the last line of the output says which commit went where.
#   - Install over a copy signed with another key (a store copy) or a newer build: adb refuses, and the reason
#     is printed for that device.
#
# Exit code 0 when every device it tried took the build, 1 otherwise (a skipped device counts as not done).
param([switch]$NoBuild, [switch]$Force, [string[]]$Only = @())
$ErrorActionPreference = 'Continue'
$root = Split-Path -Parent (Split-Path -Parent $PSScriptRoot)
$apk = Join-Path $root 'YosemiteArcade.apk'
$pkg = 'com.yosemite.arcade'

if (-not (Get-Command adb -ErrorAction SilentlyContinue)) { Write-Host 'adb is not on the PATH (Android SDK platform-tools).'; exit 1 }

if (-not $NoBuild) {
    & powershell -NoProfile -ExecutionPolicy Bypass -File (Join-Path $root 'build.ps1') | Select-Object -Last 1
    if ($LASTEXITCODE) { Write-Host 'The build failed; nothing was installed.'; exit 1 }
}
if (-not (Test-Path $apk)) { Write-Host "No $apk to install (build first, or drop -NoBuild)."; exit 1 }

$commit = (& git -C $root rev-parse --short HEAD 2>$null)
$dirty = [bool](& git -C $root status --porcelain --untracked-files=no 2>$null)
$what = "commit $commit" + $(if ($dirty) { ' plus uncommitted changes' } else { '' })

# network devices first: connecting an address that is already connected is harmless
foreach ($d in @("$env:ARCADE_DEVICES" -split ',' | ForEach-Object { $_.Trim() } | Where-Object { $_ })) {
    $r = (& adb connect $d 2>&1 | Out-String).Trim()
    if ($r -notmatch 'connected to') { Write-Host "$d  not reachable (asleep or off?): $r" }
}

$devices = @(& adb devices | Select-Object -Skip 1 | Where-Object { $_ -match '^(\S+)\s+device\s*$' } | ForEach-Object { $Matches[1] })
if (-not $devices.Count) { Write-Host 'No device is connected (adb devices lists none).'; exit 1 }
# (started with "powershell -File", "-Only a,b" arrives as one text with the comma in it: split it here)
$Only = @($Only | ForEach-Object { "$_" -split ',' } | ForEach-Object { $_.Trim() } | Where-Object { $_ })
if ($Only.Count) {
    $all = $devices
    $devices = @($devices | Where-Object { $Only -contains $_ })
    if (-not $devices.Count) { Write-Host "None of -Only ($($Only -join ', ')) is connected. Connected: $($all -join ', ')"; exit 1 }
}

function Get-Version($s) {
    $l = (& adb -s $s shell dumpsys package $pkg 2>$null | Select-String -Pattern 'versionName=(\S+)' | Select-Object -First 1)
    if ($l) { return $l.Matches[0].Groups[1].Value }
    return $null
}

$done = @(); $left = @()
foreach ($s in $devices) {
    $before = Get-Version $s
    $front = (& adb -s $s shell dumpsys window 2>$null | Select-String -Pattern 'mCurrentFocus' | Select-Object -Last 1)
    if (-not $Force -and "$front" -match [regex]::Escape($pkg) + '/.*StreamActivity') {
        Write-Host "$s  skipped: a game is on screen (quit it first, or -Force)"
        $left += $s; continue
    }
    $out = (& adb -s $s install -r $apk 2>&1 | Out-String).Trim()
    if ($out -match 'Success') {
        $from = if ($before) { "over $before" } else { 'new' }
        Write-Host "$s  installed ($from)"
        $done += $s
    } else {
        $why = if ($out -match 'INSTALL_FAILED_UPDATE_INCOMPATIBLE') { 'the copy on it is signed with another key (a store copy?)' }
               elseif ($out -match 'INSTALL_FAILED_VERSION_DOWNGRADE') { "it holds a newer build ($before)" }
               else { ($out -split "`n" | Select-Object -Last 1).Trim() }
        Write-Host "$s  NOT installed: $why"
        $left += $s
    }
}
Write-Host ("{0}: on {1} of {2} devices{3}" -f $what, $done.Count, $devices.Count, $(if ($left.Count) { '; not on ' + ($left -join ', ') } else { '' }))
if ($left.Count) { exit 1 }
exit 0
