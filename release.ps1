# Publish a GitHub release of Yosemite Arcade: the in-app updater downloads it from here.
# Builds, writes YosemiteArcade.apk.sha256 (checked by the app before installing), and creates
# release v<versionName> with both files. Needs the GitHub CLI (gh) signed in.
#
#   .\release.ps1                      # notes from this version's section in CHANGELOG.md
#   .\release.ps1 -Notes "What's new"  # your own notes
#
# Before building it refuses when: the version was already released or its versionCode is not above every
# released one (tests\version.ps1 -Release), the app doesn't compile (tests\check.ps1), it uses an Android
# API newer than 7.1 without a guard (tests\api25.ps1), a plain logic test fails (tests\unit\run.ps1), or
# CHANGELOG.md has no section for this version.
param([string]$Notes = "")
Set-Location $PSScriptRoot

$checks = @(
    @('tests\version.ps1', '-Release'),
    @('tests\check.ps1'),
    @('tests\api25.ps1'),
    @('tests\unit\run.ps1')
)
foreach ($c in $checks) {
    if (-not (Test-Path $c[0])) { continue }
    $extra = @($c | Select-Object -Skip 1)
    & powershell -NoProfile -ExecutionPolicy Bypass -File $c[0] @extra
    if ($LASTEXITCODE) { Write-Error "Not released: $($c[0]) failed (see above)."; exit 1 }
}

[xml]$m = Get-Content app\AndroidManifest.xml
$version = $m.manifest.versionName
$tag = "v$version"

cmd /c "gh release view $tag >nul 2>nul"
if ($LASTEXITCODE -eq 0) { Write-Error "Release $tag already exists: bump versionCode/versionName in app\AndroidManifest.xml and BuildInfo.VERSION first."; exit 1 }

Remove-Item YosemiteArcade.apk -ErrorAction SilentlyContinue
& .\build.ps1
if (-not (Test-Path YosemiteArcade.apk)) { Write-Error "Build failed: no YosemiteArcade.apk"; exit 1 }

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
gh release create $tag YosemiteArcade.apk YosemiteArcade.apk.sha256 --title "Yosemite Arcade $version" --notes-file $notesFile
$code = $LASTEXITCODE
Remove-Item $notesFile -ErrorAction SilentlyContinue
if ($code -ne 0) { Write-Error "gh release create failed"; exit 1 }
Write-Host "Published $tag. TVs on an older version see it under Updates & about."
