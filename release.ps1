# Publish a GitHub release of Yosemite Arcade: the in-app updater downloads it from here.
# Builds, writes YosemiteArcade.apk.sha256 (checked by the app before installing), and creates
# release v<versionName> with both files. Needs the GitHub CLI (gh) signed in.
#
#   .\release.ps1                      # notes from this version's section in CHANGELOG.md
#   .\release.ps1 -Notes "What's new"  # your own notes
#
# Before building it refuses when: the version was already released or its versionCode is not above every
# released one (tests\version.ps1 -Release), the app doesn't compile (tests\check.ps1), it uses an Android
# API newer than 7.0 without a guard (tests\api24.ps1), a plain logic test fails (tests\unit\run.ps1), or
# CHANGELOG.md has no section for this version. After building it refuses when the APK is not signed with the
# key every released copy carries, or has no native sound library.
param([string]$Notes = "")
Set-Location $PSScriptRoot

# SHA-256 of the certificate every released copy is signed with (apksigner verify --print-certs on any release).
# A build signed with another key can't install over a copy already on a TV or phone.
$ReleaseSigner = '3c849fb2af06b6d5f799d330fb70c0718f7d97972a8fbf8f487ae19672c9bb78'

# What is wrong with a built APK as a release, in plain words; nothing when it is fine.
function Test-ReleaseApk($apk) {
    try { . "$PSScriptRoot\tests\_env.ps1" -Repo $PSScriptRoot } catch { return "can't find the Android build tools to check the signature ($_)." }
    $certs = @(& "$BuildTools\apksigner.bat" verify --print-certs $apk 2>&1 | ForEach-Object { "$_" })
    if ($LASTEXITCODE) { return "the APK's signature doesn't verify." }
    $digests = @($certs | Where-Object { $_ -match 'certificate SHA-256 digest:\s*([0-9a-fA-F]{64})' } | ForEach-Object { $Matches[1].ToLower() })
    if ($digests.Count -ne 1 -or $digests[0] -ne $ReleaseSigner) {
        return "the APK is signed with a different key ($($digests -join ', ')) than every released copy ($ReleaseSigner). " +
               "Installed copies would refuse it. Use the app's own arcadetv-test.keystore, unchanged."
    }
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $zip = [IO.Compression.ZipFile]::OpenRead($apk)
    try { $names = @($zip.Entries | ForEach-Object { $_.FullName }) } finally { $zip.Dispose() }
    foreach ($abi in 'armeabi-v7a', 'arm64-v8a') {
        if ($names -notcontains "lib/$abi/libarcadeaudio.so") {
            return "the APK has no sound library for $abi (no Android NDK on this machine?). Streams would fall back to delayed sound."
        }
    }
    # the libraries' licences travel with the app (Apache 2.0); Settings shows them from there
    if ($names -notcontains 'assets/third-party-notices.txt') { return "the APK has no assets/third-party-notices.txt (build.ps1 copies THIRD-PARTY-NOTICES in)." }
    return $null
}

# A release is built from the folder and tagged on GitHub, so the two must be the same commit: nothing changed or
# added under app\ that isn't committed, and that commit already on GitHub's main. (Before this check, 12 tags sat
# one commit early and their APKs weren't built from the source at their tag.)
$dirty = @(& git status --porcelain --untracked-files=no) + @(& git status --porcelain --untracked-files=all -- app | Where-Object { $_ -like '`?`?*' })
if ($dirty.Count) {
    Write-Error ("Not released: the folder has changes that aren't committed, and they would be built into the APK:`n" +
                 ($dirty -join "`n") + "`nCommit them (or set them aside) first.")
    exit 1
}
& git fetch --quiet --tags origin
if ($LASTEXITCODE) { Write-Error "Not released: can't reach GitHub (git fetch failed)."; exit 1 }
$head = (& git rev-parse HEAD).Trim()
$main = (& git rev-parse origin/main).Trim()
if ($head -ne $main) {
    Write-Error "Not released: this commit ($($head.Substring(0,7))) isn't GitHub's main ($($main.Substring(0,7))). Push it, or pull, first."
    exit 1
}

$checks = @(
    @('tests\version.ps1', '-Release'),
    @('tests\check.ps1'),
    @('tests\api24.ps1'),
    @('tests\unit\run.ps1')
)
foreach ($c in $checks) {
    # a check that isn't there is a check that didn't run: never a reason to release without it
    if (-not (Test-Path $c[0])) { Write-Error "Not released: $($c[0]) is missing from this checkout."; exit 1 }
    $extra = @($c | Select-Object -Skip 1)
    & powershell -NoProfile -ExecutionPolicy Bypass -File $c[0] @extra
    if ($LASTEXITCODE) { Write-Error "Not released: $($c[0]) failed (see above)."; exit 1 }
}

[xml]$m = Get-Content app\AndroidManifest.xml
$version = $m.manifest.versionName
$tag = "v$version"

cmd /c "gh release view $tag >nul 2>nul"
if ($LASTEXITCODE -eq 0) { Write-Error "Release $tag already exists: bump versionCode/versionName in app\AndroidManifest.xml and BuildInfo.VERSION first."; exit 1 }

# What players should read collects under "## Next" between releases. Left under that name it would not be in
# this release's notes (they are the "## <version>" section), and would read as the next release's.
if (Select-String -Path CHANGELOG.md -Pattern '^## Next\s*$' -Quiet) {
    Write-Error "Not released: CHANGELOG.md still has a '## Next' section. Give it this release's heading ('## $version (date)') and commit that first."
    exit 1
}

Remove-Item YosemiteArcade.apk -ErrorAction SilentlyContinue
& .\build.ps1
if (-not (Test-Path YosemiteArcade.apk)) { Write-Error "Build failed: no YosemiteArcade.apk"; exit 1 }

# The file about to be published must be one the installed copies will take: signed with the app's own key
# (Android refuses an update signed with any other, and so does Updates.verify), and carrying the sound library.
$problem = Test-ReleaseApk (Join-Path $PSScriptRoot 'YosemiteArcade.apk')
if ($problem) { Write-Error "Not released: $problem"; exit 1 }

$hash = (Get-FileHash YosemiteArcade.apk -Algorithm SHA256).Hash.ToLower()
[IO.File]::WriteAllText("$PSScriptRoot\YosemiteArcade.apk.sha256", "$hash  YosemiteArcade.apk")
Write-Host "SHA-256 $hash"

if (-not $Notes) {
    # this version's section of CHANGELOG.md: the lines between "## <version>" and the next "## "
    $on = $false; $lines = @()
    foreach ($l in (Get-Content CHANGELOG.md -Encoding UTF8)) {
        if ($l -match '^## ') { if ($on) { break }; $on = ($l -match ('^## ' + [regex]::Escape($version) + '(\s|$)')); continue }
        if ($on) { $lines += $l }
    }
    $Notes = ($lines -join "`n").Trim()
    if (-not $Notes) { Write-Error "Not released: CHANGELOG.md has no section '## $version'. Write what players should read about this release."; exit 1 }
}
$Notes += "`n`nSHA-256 of YosemiteArcade.apk: ``$hash``"
# Notes go to gh through a file: Windows PowerShell 5.1 strips double quotes from arguments it
# passes to programs, which broke notes like: pick "Use RomM's stream player".
$notesFile = Join-Path $env:TEMP "arcadetv-release-notes.md"
[IO.File]::WriteAllText($notesFile, $Notes, (New-Object Text.UTF8Encoding $false))
# --target: the tag goes on the commit that was built, not wherever GitHub's main is by then
gh release create $tag YosemiteArcade.apk YosemiteArcade.apk.sha256 --target $head --title "Yosemite Arcade $version" --notes-file $notesFile
$code = $LASTEXITCODE
Remove-Item $notesFile -ErrorAction SilentlyContinue
if ($code -ne 0) { Write-Error "gh release create failed"; exit 1 }
Write-Host "Published $tag. TVs on an older version see it under Updates & about."
