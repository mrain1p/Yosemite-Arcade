# Publish a GitHub release of Yosemite Arcade: the in-app updater downloads it from here.
# Builds, writes YosemiteArcade.apk.sha256 (checked by the app before installing), and creates
# release v<versionName> with both files. Needs the GitHub CLI (gh) signed in.
#
# A release goes out in two steps (RELEASING.md has the whole list):
#
#   .\release.ps1                      # 1. publish as an EARLY version (a GitHub pre-release): only copies with
#                                      #    Settings > Updates & about > Early versions on are offered it
#   .\release.ps1 -Promote             # 2. once it has proven itself: make the newest early version the full
#                                      #    release, the one every copy is offered and new installs get
#   .\release.ps1 -Promote -Version 0.27.90   # ... or a named one
#
#   .\release.ps1 -Notes "What's new"  # your own notes (default: this version's section in CHANGELOG.md)
#   .\release.ps1 -Full                # publish straight as the full release (an urgent fix): no early step
#   .\release.ps1 -DryRun              # every check and the build, then say what would be published; publishes nothing
#
# Before building it refuses when: the version was already released or its versionCode is not above every
# released one (tests\version.ps1 -Release), the app doesn't compile (tests\check.ps1), it uses an Android
# API newer than 7.0 without a guard (tests\api24.ps1), a plain logic test fails (tests\unit\run.ps1), or
# CHANGELOG.md has no section for this version. After building it refuses when the APK is not signed with the
# key every released copy carries, or has no native sound library. It also refuses when GitHub's own check (CI,
# .github\workflows\check.yml) has not passed on exactly this commit (it waits while that check runs), and when
# too many early versions already sit above the full release (tests\_release.ps1 says why and how many).
param([string]$Notes = "", [switch]$Promote, [string]$Version = "", [switch]$Full, [switch]$DryRun)
Set-Location $PSScriptRoot
. "$PSScriptRoot\tests\_release.ps1"

# GitHub's answer to an API path as objects, or $null when gh failed ({owner}/{repo} are filled in by gh).
function Get-GitHub($path) {
    $raw = & gh api $path 2>$null
    if ($LASTEXITCODE -or -not $raw) { return $null }
    try { return ($raw -join "`n") | ConvertFrom-Json } catch { return $null }
}

# GitHub's newest releases, newest first (30: what the app itself reads), or $null.
function Get-Releases { $r = Get-GitHub 'repos/{owner}/{repo}/releases?per_page=30'; if ($null -eq $r) { return $null }; return ,@($r) }

# Waits for GitHub's check on $sha and returns its verdict ('passed', 'none', 'running' after the wait ran out,
# or 'failed: ...'). A check that hasn't shown up yet gets two minutes to appear; a running one, 25 to finish.
function Wait-Ci($sha) {
    $start = Get-Date; $said = $false
    while ($true) {
        $got = Get-GitHub "repos/{owner}/{repo}/commits/$sha/check-runs?per_page=100"
        if ($null -eq $got) { return "failed: couldn't ask GitHub for the check's result" }
        $verdict = Get-CiVerdict @($got.check_runs)
        $waited = ((Get-Date) - $start).TotalSeconds
        if ($verdict -eq 'running' -and $waited -lt 25 * 60) {
            if (-not $said) { Write-Host "GitHub's check is still running on $($sha.Substring(0,7)); waiting for it (up to 25 minutes)..."; $said = $true }
            Start-Sleep 20; continue
        }
        if ($verdict -eq 'none' -and $waited -lt 2 * 60) { Start-Sleep 10; continue }
        return $verdict
    }
}

# ---- step 2: promote an early version to the full release --------------------------------------------------
if ($Promote) {
    $all = Get-Releases
    if ($null -eq $all) { Write-Error "Not promoted: can't read the releases from GitHub (is gh signed in?)."; exit 1 }
    $tag = if ($Version) { 'v' + ($Version -replace '^[vV]', '') } else { Get-PromoteDefault $all }
    if (-not $tag) { Write-Error "Nothing to promote: the newest release is already the full release."; exit 1 }
    $problem = Get-PromoteProblem $all $tag
    if ($problem) { Write-Error "Not promoted: $problem"; exit 1 }
    if ($DryRun) { Write-Host "Dry run: would make $tag the full release (nothing changed)."; exit 0 }
    & gh release edit $tag --prerelease=false --latest
    if ($LASTEXITCODE) { Write-Error "gh release edit failed"; exit 1 }
    Write-Host "Promoted ${tag}: it is the full release now. Every copy on an older version sees it under Updates & about."
    exit 0
}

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

# An early version is only published while few enough sit above the full release for older copies to still find it.
$all = Get-Releases
if ($null -eq $all) { Write-Error "Not released: can't read the releases from GitHub (is gh signed in?)."; exit 1 }
$ahead = Get-EarlyAhead $all
if (-not $Full -and $ahead -ge $MaxEarly) {
    Write-Error ("Not released: $ahead early versions already sit above the full release. One more and copies up to 0.27.89 " +
                 "would find no release at all. Promote one first (.\release.ps1 -Promote), or publish this one with -Full.")
    exit 1
}

$checks = @(
    @('tests\release.ps1'),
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

# GitHub's own check must have passed on exactly this commit: the same checks on a clean machine, plus the whole
# build with the sound library for all four ABIs. (The checks above ran here; this is the second pair of eyes.)
$ci = Wait-Ci $head
if ($ci -ne 'passed') {
    $why = switch -Wildcard ($ci) {
        'none'    { "GitHub has run no check on this commit ($($head.Substring(0,7))). Is it pushed, and is the 'check' workflow on?" }
        'running' { "GitHub's check on this commit was still running after 25 minutes. Look at the Actions page, then run this again." }
        default   { "GitHub's check on this commit ($($head.Substring(0,7))) $($ci -replace '^failed: ', 'did not pass: '). Fix it, push, and release that commit." }
    }
    Write-Error "Not released: $why"
    exit 1
}
Write-Host "GitHub's check passed on $($head.Substring(0,7))."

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
$problem = Get-NotesProblem $Notes
if ($problem) { Write-Error "Not released: $problem"; exit 1 }
$Notes += "`n`nSHA-256 of YosemiteArcade.apk: ``$hash``"
# Notes go to gh through a file: Windows PowerShell 5.1 strips double quotes from arguments it
# passes to programs, which broke notes like: pick "Use RomM's stream player".
$notesFile = Join-Path $env:TEMP "arcadetv-release-notes.md"
[IO.File]::WriteAllText($notesFile, $Notes, (New-Object Text.UTF8Encoding $false))
$kind = if ($Full) { 'the full release' } else { 'an early version (a pre-release)' }
if ($DryRun) {
    Remove-Item $notesFile -ErrorAction SilentlyContinue
    Write-Host "Dry run: would publish $tag as $kind from $($head.Substring(0,7)), with YosemiteArcade.apk and its checksum (nothing published)."
    exit 0
}
# --target: the tag goes on the commit that was built, not wherever GitHub's main is by then
# --prerelease: GitHub's "latest" (the README's download link, the Tour's code) stays on the full release
# (@(...) around the if: an if returns a one-item list as plain text, and splatting text hands gh one character
# at a time: gh then looked for an asset called "-". Found at the first early release, 0.27.90.)
$how = @(if ($Full) { '--latest' } else { '--prerelease' })
gh release create $tag YosemiteArcade.apk YosemiteArcade.apk.sha256 --target $head --title "Yosemite Arcade $version" --notes-file $notesFile @how
$code = $LASTEXITCODE
Remove-Item $notesFile -ErrorAction SilentlyContinue
if ($code -ne 0) { Write-Error "gh release create failed"; exit 1 }
if ($Full) { Write-Host "Published $tag as the full release. Every copy on an older version sees it under Updates & about." }
else {
    Write-Host "Published $tag as an early version. Only copies with Early versions on (Settings, Updates & about) are offered it."
    Write-Host "When it has proven itself on a TV and a phone (RELEASING.md):  .\release.ps1 -Promote"
}
