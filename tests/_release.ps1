# What release.ps1 decides from GitHub's answers, as functions with no network in them, so tests\release.ps1 can
# read them with made-up answers. Dot-source it:  . tests\_release.ps1
#
# The releases are GitHub's list, newest first (gh api repos/{owner}/{repo}/releases): each has tag_name, draft,
# prerelease and assets. The check runs are a commit's (gh api .../commits/<sha>/check-runs): name, status, conclusion.

# Installed copies up to 0.27.89 read GitHub's 8 newest releases and offer no pre-release: with 8 pre-releases in a
# row above the newest full release they find none ("No releases published yet"). So a pre-release is published only
# while fewer than this many sit above it. Never raise it: those copies are out there for good.
$MaxEarly = 7

# How many pre-releases sit above the newest full release (all of them, when the list has no full release).
function Get-EarlyAhead($releases) {
    $n = 0
    foreach ($r in @($releases)) {
        if ($r.draft) { continue }
        if (-not $r.prerelease) { break }
        $n++
    }
    return $n
}

# What CI says about a commit: 'passed' (every run of the check finished well), 'running' (one is queued or going),
# 'none' (no run of it: not pushed, or GitHub hasn't started it yet), else 'failed: <why>'. $name is the job's name
# in .github\workflows\check.yml. Runs with other names (GitHub Pages) say nothing about the app.
function Get-CiVerdict($runs, $name = 'check') {
    $mine = @(@($runs) | Where-Object { $_.name -eq $name })
    if (-not $mine.Count) { return 'none' }
    if (@($mine | Where-Object { $_.status -ne 'completed' }).Count) { return 'running' }
    $bad = @($mine | Where-Object { $_.conclusion -ne 'success' })
    if ($bad.Count) { return "failed: the check ended as '$($bad[0].conclusion)'" }
    return 'passed'
}

# The two emulator jobs a release also waits on (.github\workflows\ui.yml names them so): the app worked on a TV
# emulator and on a phone emulator, on exactly the commit being published.
$UiJobs = @('ui-tv', 'ui-phone')

# What several jobs say together about a commit, in Get-CiVerdict's words: the first that failed, else 'none' when
# one of them has no run (one emulator passing says nothing about the other), else 'running', else 'passed'.
# A failure names its job: "failed: ui-phone ended as 'cancelled'".
function Get-JobsVerdict($runs, $names) {
    $all = @(@($names) | ForEach-Object { [pscustomobject]@{ Name = $_; Verdict = (Get-CiVerdict $runs $_) } })
    $bad = @($all | Where-Object { $_.Verdict -like 'failed:*' })
    if ($bad.Count) { return ($bad[0].Verdict -replace '^failed: the check', "failed: $($bad[0].Name)") }
    foreach ($v in 'none', 'running') { if (@($all | Where-Object { $_.Verdict -eq $v }).Count) { return $v } }
    return 'passed'
}

# The tag -Promote means when no version is named: the newest release, when it is a pre-release. $null: none.
function Get-PromoteDefault($releases) {
    foreach ($r in @($releases)) {
        if ($r.draft) { continue }
        if ($r.prerelease) { return $r.tag_name }
        return $null
    }
    return $null
}

# Why $tag can't be promoted to the full release, in plain words; $null when it can.
function Get-PromoteProblem($releases, $tag) {
    $above = $null
    foreach ($r in @($releases)) {
        if ($r.draft) { continue }
        if ($r.tag_name -eq $tag) {
            if (-not $r.prerelease) { return "$tag is not an early version: it is already a full release." }
            if ($above) { return "$above is a newer full release: promoting $tag would send new installs back to an older version." }
            $names = @($r.assets | ForEach-Object { $_.name })
            foreach ($f in 'YosemiteArcade.apk', 'YosemiteArcade.apk.sha256') {
                if ($names -notcontains $f) { return "$tag has no $f attached: installed copies couldn't take it." }
            }
            return $null
        }
        if (-not $r.prerelease -and -not $above) { $above = $r.tag_name }
    }
    return "there is no release $tag among GitHub's newest."
}

# What's wrong with a version's notes for the TV, or $null. Updates & about shows each line as one change (its bold
# lead-in when short), so an item wrapped over lines shows as broken bullets with words missing, and a bold heading
# on a line of its own shows as a change called "New". Found at 0.27.90's first early release.
function Get-NotesProblem([string]$notes) {
    foreach ($l in ($notes -replace "`r", '') -split "`n") {
        if ($l -match '^\s+\S') { return "a line of the notes starts with spaces (an item wrapped over lines): '$($l.Trim())'. Write each change on one line." }
        if ($l.Trim() -match '^\*\*[^*]+\*\*$') { return "a bold line on its own ('$($l.Trim())'): the TV shows it as a change. Give each change its own bold lead-in instead." }
    }
    return $null
}
