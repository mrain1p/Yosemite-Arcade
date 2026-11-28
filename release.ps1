# Publish a GitHub release of Arcade TV: the in-app updater downloads it from here.
# Builds, writes ArcadeTV.apk.sha256 (checked by the app before installing), and creates
# release v<versionName> with both files. Needs the GitHub CLI (gh) signed in.
#
#   .\release.ps1                      # notes from the latest commit message
#   .\release.ps1 -Notes "What's new"  # your own notes
param([string]$Notes = "")
$ErrorActionPreference = "Stop"
Set-Location $PSScriptRoot

[xml]$m = Get-Content app\AndroidManifest.xml
$version = $m.manifest.versionName
$tag = "v$version"
if (gh release view $tag 2>$null) { throw "Release $tag already exists: bump versionCode/versionName in app\AndroidManifest.xml and BuildInfo.VERSION first." }

& .\build.ps1
if (-not (Test-Path ArcadeTV.apk)) { throw "Build failed: no ArcadeTV.apk" }

$hash = (Get-FileHash ArcadeTV.apk -Algorithm SHA256).Hash.ToLower()
"$hash  ArcadeTV.apk" | Out-File -Encoding ascii -NoNewline ArcadeTV.apk.sha256
Write-Host "SHA-256 $hash"

if (-not $Notes) { $Notes = (git log -1 --pretty=%B).Trim() }
$Notes += "`n`nSHA-256 of ArcadeTV.apk: ``$hash``"
gh release create $tag ArcadeTV.apk ArcadeTV.apk.sha256 --title "Arcade TV $version" --notes $Notes
Write-Host "Published $tag. TVs on an older version see it under Updates & about."
