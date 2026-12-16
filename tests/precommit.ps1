# The commit check: when a commit touches app\ or tests\, the version check, the compile check, the old-Android
# check and the plain logic tests run on EXACTLY what is being committed (the staged snapshot, copied out with
# git checkout-index), and the commit is refused when one fails, saying which and why. Unstaged edits (another
# session's, a half-done change) neither pass nor block it.
#
# Called two ways, one script:
#   - by git itself, for every commit and merge from any tool (tests\hooks\pre-commit and pre-merge-commit, wired
#     with `git config core.hooksPath tests/hooks`):  precommit.ps1 -GitHook   (exit 1 refuses)
#   - by Claude's hook before a `git commit` it runs (.claude\settings.json), reading the hook's JSON from stdin:
#     prints a "deny" answer to stop the commit, nothing to let it through. To try it by hand:
#     '{"cwd":"<checkout>","tool_input":{"command":"git commit -m x"}}' | powershell -ExecutionPolicy Bypass -File tests\precommit.ps1
# A snapshot that passed is remembered by its tree id (.git\arcade-checked), so the second caller doesn't run the
# checks again on the same commit.
#
# One note that never stops a commit: when it changes the app AND changes or removes unit tests that were already
# there, it says which (Test-ChangedTests). A test that had to change with the code is normal; a test changed so that
# broken code passes is the thing to catch, and only a person reading the names can tell the two apart.
param([switch]$GitHook)
$ErrorActionPreference = 'Continue'
try { [Console]::OutputEncoding = New-Object Text.UTF8Encoding $false } catch { }

# The checks on the index of the checkout at $top. Returns the failures (empty: the commit may go).
function Test-Staged($top) {
    $touched = @(& git -C $top diff --cached --name-only -- app tests)
    if (-not $touched) { return @() }
    $tree = (& git -C $top write-tree 2>$null)
    $gitDir = (& git -C $top rev-parse --absolute-git-dir 2>$null)
    $mark = if ($gitDir) { Join-Path $gitDir 'arcade-checked' } else { $null }
    if ($tree -and $mark -and (Test-Path $mark) -and (Get-Content $mark -Raw).Trim() -eq $tree) { return @() }

    # The staged snapshot, in a folder of its own (the same one each time, so the unit tests' compile cache keys on it).
    $key = [BitConverter]::ToString((New-Object Security.Cryptography.SHA1Managed).ComputeHash([Text.Encoding]::UTF8.GetBytes($top.ToLower()))).Replace('-', '').Substring(0, 10)
    $snap = Join-Path $env:TEMP "arcade-commit-$key"
    Remove-Item -Recurse -Force $snap -ErrorAction SilentlyContinue
    New-Item -ItemType Directory -Force $snap | Out-Null
    & git -C $top checkout-index -a -f "--prefix=$($snap -replace '\\', '/')/"
    if ($LASTEXITCODE) { return @("Couldn't copy out the staged files (git checkout-index failed).") }
    # libs\ is git-ignored: the snapshot takes it from this checkout, or from the main one for a worktree
    $env:ARCADE_LIBS = Join-Path $top 'libs'
    if (-not (Test-Path "$env:ARCADE_LIBS\*.jar")) {
        $common = (& git -C $top rev-parse --path-format=absolute --git-common-dir 2>$null)
        if ($common) { $env:ARCADE_LIBS = Join-Path (Split-Path $common -Parent) 'libs' }
    }

    $failed = @()
    foreach ($check in 'release', 'version', 'check', 'api24', 'unit/run') {
        $script = Join-Path $snap "tests\$check.ps1"   # the committed copy of each check: a broken check is caught too
        if (-not (Test-Path $script)) { $failed += "tests\$check.ps1 is missing from the commit."; continue }
        $out = & powershell -NoProfile -ExecutionPolicy Bypass -File $script -Repo $snap 2>&1 | ForEach-Object { "$_" }
        if ($LASTEXITCODE) {
            $tail = ($out | Where-Object { $_ -notmatch '^Note: ' } | Select-Object -Last 40) -join "`n"
            $failed += "tests\$check.ps1 failed:`n$tail"
        }
    }
    Remove-Item -Recurse -Force $snap -ErrorAction SilentlyContinue
    if (-not $failed -and $tree -and $mark) { [IO.File]::WriteAllText($mark, $tree) }
    return $failed
}

# The unit tests that were already there and that this commit changes or removes, when it changes the app too:
# the words of the note, or $null. New tests say nothing.
function Test-ChangedTests($top) {
    if (-not @(& git -C $top diff --cached --name-only -- app)) { return $null }
    $names = @(& git -C $top diff --cached --name-status --no-renames -- tests/unit |
        Where-Object { $_ -match '^[MD]\s+tests/unit/[^/]+\.java$' } |
        ForEach-Object {
            $gone = if ($_ -match '^D') { ' (removed)' } else { '' }
            (($_ -split '\s+', 2)[1] -replace '^tests/unit/|\.java$', '') + $gone
        })
    if (-not $names) { return $null }
    $what = if ($names.Count -eq 1) { 'an existing unit test' } else { "$($names.Count) existing unit tests" }
    return "Note: this commit changes the app and $what together: $($names -join ', '). " +
           "Check that each changed because the behaviour was meant to change, not to make the checks pass."
}

if ($GitHook) {
    $top = (& git rev-parse --show-toplevel 2>$null)
    if (-not $top -or -not (Test-Path (Join-Path $top 'app\AndroidManifest.xml'))) { exit 0 }
    $failed = @(Test-Staged $top)
    if (-not $failed) { $note = Test-ChangedTests $top; if ($note) { Write-Host $note }; exit 0 }
    Write-Host "Commit stopped: it touches app\ or tests\ and a check failed. Fix it and commit again.`n"
    Write-Host ($failed -join "`n`n")
    exit 1
}

# ---- Claude's hook -----------------------------------------------------------------------------------------
try { [Console]::InputEncoding = New-Object Text.UTF8Encoding $false } catch { }
$raw = [Console]::In.ReadToEnd()
try { $in = $raw | ConvertFrom-Json } catch { exit 0 }   # (git's own hook still checks the commit)
$cmd = [string]$in.tool_input.command
# `git commit` itself, with git's own options before it (-C <dir>, -c <k=v>); not `git log --grep commit`
if ($cmd -notmatch '\bgit((\s+-[Cc]\s+("[^"]*"|''[^'']*''|\S+))|\s+--\S+)*\s+commit\b') { exit 0 }

# Which checkout is being committed: `git -C <path>`, else a leading `cd <path>`, else where the command runs.
$dir = [string]$in.cwd
if ($cmd -match 'git\s+-C\s+("([^"]+)"|''([^'']+)''|(\S+))') { $dir = @($Matches[2], $Matches[3], $Matches[4]) | Where-Object { $_ } | Select-Object -First 1 }
elseif ($cmd -match '^\s*(cd|Set-Location)\s+("([^"]+)"|''([^'']+)''|([^\s;&]+))') { $dir = @($Matches[3], $Matches[4], $Matches[5]) | Where-Object { $_ } | Select-Object -First 1 }
if ($dir -match '^/([a-zA-Z])/(.*)$') { $dir = "$($Matches[1]):\$($Matches[2])" }   # Git Bash path -> Windows path
if (-not $dir -or -not (Test-Path $dir)) { $dir = (Get-Location).Path }
$top = (& git -C $dir rev-parse --show-toplevel 2>$null)
if (-not $top) { exit 0 }
if (-not (Test-Path (Join-Path $top 'app\AndroidManifest.xml'))) { exit 0 }   # not this app's repo

# The same command stages files (git add ... && git commit, commit -a): the index isn't final yet, so git's own
# hook checks it at commit time instead.
if ($cmd -match '\bgit\b[^|;&]*\badd\b|\bcommit\b[^|;&]*\s-[a-zA-Z]*a') {
    # (set as tests/hooks, or as the full path of a checkout's tests\hooks: both are git's own check)
    if ("$(& git -C $top config --get core.hooksPath)" -replace '\\', '/' -match '(^|/)tests/hooks/?$') { exit 0 }
    $reason = "Commit stopped: git's own commit check isn't set up in this checkout, and this command stages files " +
              "and commits in one go, so nothing would check what it commits. Run once: git config core.hooksPath tests/hooks"
    @{ hookSpecificOutput = @{ hookEventName = 'PreToolUse'; permissionDecision = 'deny'; permissionDecisionReason = $reason } } | ConvertTo-Json -Compress -Depth 5
    exit 0
}

$failed = @(Test-Staged $top)
if (-not $failed) {
    # (the commit goes on; the note is shown to the person, and git's own hook prints it in the commit's output)
    $note = Test-ChangedTests $top
    if ($note) { @{ systemMessage = $note } | ConvertTo-Json -Compress -Depth 5 }
    exit 0
}
$reason = "Commit stopped: this commit touches app\ or tests\ and a check failed. Fix it and commit again.`n`n" + ($failed -join "`n`n")
@{ hookSpecificOutput = @{ hookEventName = 'PreToolUse'; permissionDecision = 'deny'; permissionDecisionReason = $reason }
   systemMessage = 'Commit stopped: a check on the app failed.' } | ConvertTo-Json -Compress -Depth 5
exit 0
