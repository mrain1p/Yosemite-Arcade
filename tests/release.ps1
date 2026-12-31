# Tests for what release.ps1 decides from GitHub's answers (tests\_release.ps1): no network, no gh, made-up answers.
#   powershell -ExecutionPolicy Bypass -File tests\release.ps1      (also runs under pwsh, on CI)
# Last line is "RELEASE RULES OK (N checks)" (exit 0) or "RELEASE RULES FAILED: ..." (exit 1).
param([string]$Repo = '')
$ErrorActionPreference = 'Stop'
$root = if ($Repo) { $Repo } else { Split-Path $PSScriptRoot -Parent }
. (Join-Path $root 'tests/_release.ps1')

$script:n = 0; $script:bad = @()
function Same($want, $got, $why) {
    $script:n++
    if ("$want" -ne "$got") { $script:bad += "${why}: expected <$want> but was <$got>" }
}
function Rel($tag, $kind = '', $files = @('YosemiteArcade.apk', 'YosemiteArcade.apk.sha256')) {
    [pscustomobject]@{ tag_name = $tag; draft = ($kind -eq 'draft'); prerelease = ($kind -eq 'early')
                       assets = @($files | ForEach-Object { [pscustomobject]@{ name = $_ } }) }
}
function Run($name, $status, $conclusion) { [pscustomobject]@{ name = $name; status = $status; conclusion = $conclusion } }

# ---- how many pre-releases sit above the newest full release ---------------------------------------------------
Same 0 (Get-EarlyAhead @((Rel 'v3'), (Rel 'v2'))) 'none above a full release'
Same 2 (Get-EarlyAhead @((Rel 'v5' 'early'), (Rel 'v4' 'early'), (Rel 'v3'), (Rel 'v2' 'early'))) 'only those above the newest full one'
Same 1 (Get-EarlyAhead @((Rel 'v6' 'draft'), (Rel 'v5' 'early'), (Rel 'v3'))) 'a draft is not counted: installed copies never see it'
Same 2 (Get-EarlyAhead @((Rel 'v5' 'early'), (Rel 'v4' 'early'))) 'no full release in the list: all of them'
Same 0 (Get-EarlyAhead @()) 'an empty list'
# the limit itself: copies up to 0.27.89 read 8 releases, so the full one must be among the newest 8 after one more
Same $true ($MaxEarly + 1 -le 8) 'after one more pre-release the full release is still among the 8 an old copy reads'

# ---- what CI says about a commit ------------------------------------------------------------------------------
Same 'passed' (Get-CiVerdict @((Run 'check' 'completed' 'success'))) 'one run, passed'
Same 'passed' (Get-CiVerdict @((Run 'check' 'completed' 'success'), (Run 'check' 'completed' 'success'), (Run 'deploy' 'completed' 'failure'))) 'other jobs say nothing about the app'
Same 'running' (Get-CiVerdict @((Run 'check' 'completed' 'success'), (Run 'check' 'in_progress' $null))) 'one still going'
Same 'running' (Get-CiVerdict @((Run 'check' 'queued' $null))) 'queued is not passed'
Same 'none' (Get-CiVerdict @((Run 'deploy' 'completed' 'success'))) 'no run of the check: never taken as passed'
Same 'none' (Get-CiVerdict @()) 'no runs at all'
Same "failed: the check ended as 'failure'" (Get-CiVerdict @((Run 'check' 'completed' 'success'), (Run 'check' 'completed' 'failure'))) 'one failed run refuses'
Same "failed: the check ended as 'cancelled'" (Get-CiVerdict @((Run 'check' 'completed' 'cancelled'))) 'a cancelled run is not a pass'
Same "failed: the check ended as 'skipped'" (Get-CiVerdict @((Run 'check' 'completed' 'skipped'))) 'nor a skipped one'

# ---- the two emulator jobs, together ---------------------------------------------------------------------------
$tv = 'ui-tv'; $ph = 'ui-phone'
Same 'ui-tv ui-phone' ($UiJobs -join ' ') 'the names .github\workflows\ui.yml gives its two jobs'
Same $true ((Get-Content (Join-Path $root '.github/workflows/ui.yml') -Raw) -match 'name: ui-\$\{\{ matrix\.device \}\}') 'the workflow still names its jobs ui-<device>'
Same $false ((Get-Content (Join-Path $root '.github/workflows/ui.yml') -Raw) -match 'cancel-in-progress:\s*true') 'a newer push never cancels the run a release waits on'
Same 'passed' (Get-JobsVerdict @((Run $tv 'completed' 'success'), (Run $ph 'completed' 'success'), (Run 'build' 'completed' 'failure')) $UiJobs) 'both passed; other jobs are not asked'
Same 'none' (Get-JobsVerdict @((Run $tv 'completed' 'success')) $UiJobs) 'one emulator passing says nothing about the other'
Same 'none' (Get-JobsVerdict @() $UiJobs) 'no run at all'
Same 'running' (Get-JobsVerdict @((Run $tv 'completed' 'success'), (Run $ph 'in_progress' $null)) $UiJobs) 'one still going'
Same 'none' (Get-JobsVerdict @((Run $tv 'in_progress' $null)) $UiJobs) 'one going and one not there yet: not there yet'
Same "failed: ui-phone ended as 'cancelled'" (Get-JobsVerdict @((Run $tv 'completed' 'success'), (Run $ph 'completed' 'cancelled')) $UiJobs) 'a cancelled emulator job is not a pass (0.27.96 went out like this)'
Same "failed: ui-tv ended as 'failure'" (Get-JobsVerdict @((Run $tv 'completed' 'failure'), (Run $ph 'in_progress' $null)) $UiJobs) 'a failure is known before the other job ends'
Same $true ((Get-Content (Join-Path $root 'release.ps1') -Raw) -match 'Wait-Ci \$head \$UiJobs') 'release.ps1 waits for the emulator jobs'

# ---- the server's copy of the phone page ------------------------------------------------------------------------
$rel = Get-Content (Join-Path $root 'release.ps1') -Raw
Same $true ($rel -match 'node tests\\device\\servercopy\.mjs \$pageUrl') 'release.ps1 compares the server''s phone page with this commit''s'
Same $true ($rel.IndexOf('servercopy.mjs $pageUrl') -lt $rel.IndexOf('gh release create')) 'and does so before anything is published'
Same $true (@(Get-Content (Join-Path $root '.gitignore')) -contains '.phone-page-url') 'the file with the server''s address never reaches the public repo'
Same $true (Test-Path (Join-Path $root 'tests/device/servercopy.mjs')) 'the comparing tool is there'

# ---- promoting -------------------------------------------------------------------------------------------------
$list = @((Rel 'v5' 'early'), (Rel 'v4' 'early'), (Rel 'v3'), (Rel 'v2' 'early'))
Same 'v5' (Get-PromoteDefault $list) 'the newest, when it is a pre-release'
Same '' (Get-PromoteDefault @((Rel 'v3'), (Rel 'v2' 'early'))) 'nothing to promote when the newest is the full release'
Same 'v5' (Get-PromoteDefault @((Rel 'v6' 'draft'), (Rel 'v5' 'early'))) 'a draft is passed over'
Same '' (Get-PromoteProblem $list 'v5') 'the newest pre-release can be promoted'
Same '' (Get-PromoteProblem $list 'v4') 'so can one under it, above the full release'
Same 'v3 is not an early version: it is already a full release.' (Get-PromoteProblem $list 'v3') 'a full release is not promoted again'
Same 'v3 is a newer full release: promoting v2 would send new installs back to an older version.' (Get-PromoteProblem $list 'v2') 'never back under the full release'
Same "there is no release v9 among GitHub's newest." (Get-PromoteProblem $list 'v9') 'an unknown tag'
Same 'v5 has no YosemiteArcade.apk.sha256 attached: installed copies couldn''t take it.' (Get-PromoteProblem @((Rel 'v5' 'early' @('YosemiteArcade.apk'))) 'v5') 'a release without its checksum'

# gh is handed its flags as a list: one built by an if must be wrapped in @(...), or a one-item list arrives as text
# and splatting text passes one character per argument (0.27.90's first try: gh looked for an asset called "-")
$src = Get-Content (Join-Path $PSScriptRoot '..\release.ps1') -Raw
Same $true ($src -match '\$how = @\(if') 'the release flags for gh are a list, not text'
$how = @(if ($false) { '--latest' } else { '--prerelease' })
Same 1 $how.Count 'an @(if ...) gives one flag, whole'

# the notes are read on a TV line by line: one change per line
Same $null (Get-NotesProblem "**One.** words`n`n**Two.** more") 'one change per line passes'
Same $true ($null -ne (Get-NotesProblem "**One.** words`n  more words")) 'a wrapped item is refused'
Same $true ($null -ne (Get-NotesProblem "**New**`n`n**One.** words")) 'a bold heading on its own is refused'
$entry = $false; $lines = @()
foreach ($l in (Get-Content (Join-Path $root 'CHANGELOG.md') -Encoding UTF8)) {
    if ($l -match '^## \d') { if ($entry) { break }; $entry = $true; continue }
    if ($entry) { $lines += $l }
}
Same $null (Get-NotesProblem ($lines -join "`n")) "the newest changelog entry reads right on a TV"

if ($script:bad.Count) { Write-Host ("RELEASE RULES FAILED:`n  " + ($script:bad -join "`n  ")); exit 1 }
Write-Host "RELEASE RULES OK ($($script:n) checks)"
exit 0
