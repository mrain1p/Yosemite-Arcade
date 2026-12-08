# Version check. The version lives in two places that must move together:
#   app\AndroidManifest.xml (versionCode, versionName)  and  BuildInfo.VERSION
#
#   powershell -ExecutionPolicy Bypass -File tests\version.ps1            # the two places agree
#   powershell -ExecutionPolicy Bypass -File tests\version.ps1 -Release   # ...and this version is new:
#                                                                         # no tag v<name> yet, and the
#                                                                         # code is above every tag's code
# -Release exists because two releases once went out with the same versionCode (built on two branches the
# same day); the updater only offers a build whose code is higher, so the second one was invisible.
param([string]$Repo = '', [switch]$Release)
$ErrorActionPreference = 'Continue'
if (-not $Repo) { $Repo = Split-Path $PSScriptRoot -Parent }
$manifest = Get-Content (Join-Path $Repo 'app\AndroidManifest.xml') -Raw
$build = Get-Content (Join-Path $Repo 'app\java\com\yosemite\arcade\BuildInfo.java') -Raw
if ($manifest -notmatch 'android:versionCode="(\d+)"') { Write-Host 'VERSION FAILED: no versionCode in the manifest'; exit 1 }
$code = [int]$Matches[1]
if ($manifest -notmatch 'android:versionName="([^"]+)"') { Write-Host 'VERSION FAILED: no versionName in the manifest'; exit 1 }
$name = $Matches[1]
if ($build -notmatch 'VERSION\s*=\s*"([^"]+)"') { Write-Host 'VERSION FAILED: no VERSION in BuildInfo.java'; exit 1 }
$bi = $Matches[1]
if ($name -ne $bi) {
    Write-Host "VERSION FAILED: the manifest says $name but BuildInfo.VERSION says $bi. Bump both together."
    exit 1
}
if ($Release) {
    # the tags are made on GitHub (gh release create), so the local list is behind until fetched
    & git -C $Repo fetch --quiet --tags origin 2>$null
    $tags = @(& git -C $Repo tag --list 'v*')
    if ($tags -contains "v$name") { Write-Host "VERSION FAILED: tag v$name already exists. Bump versionCode, versionName and BuildInfo.VERSION."; exit 1 }
    $top = 0; $topTag = ''
    foreach ($t in $tags) {
        $m = (& git -C $Repo show "${t}:app/AndroidManifest.xml" 2>$null) -join "`n"
        if ($m -match 'android:versionCode="(\d+)"') { $c = [int]$Matches[1]; if ($c -gt $top) { $top = $c; $topTag = $t } }
    }
    if ($code -le $top) {
        Write-Host "VERSION FAILED: versionCode $code is not above $top (used by $topTag). A code is never reused: use $($top + 1) or higher."
        exit 1
    }
    Write-Host "VERSION OK: $name (code $code) is new; highest released code is $top ($topTag)"
    exit 0
}
Write-Host "VERSION OK: $name (code $code)"
