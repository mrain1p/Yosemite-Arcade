# Runs before every `git commit` Claude makes (wired up in .claude\settings.json as a PreToolUse hook).
# When the commit touches app\, it runs the version check, the compile check, the old-Android check and the
# plain logic tests, and refuses the commit when one fails, saying which and why. A commit that leaves app\
# alone passes straight through.
#
# Reads the hook's JSON from stdin ({"cwd": ..., "tool_input": {"command": ...}}). To try it by hand:
#   '{"cwd":"<checkout>","tool_input":{"command":"git commit -m x"}}' | powershell -ExecutionPolicy Bypass -File tests\precommit.ps1
# Prints nothing and exits 0 to let the commit through; prints a "deny" answer to stop it.
$ErrorActionPreference = 'Continue'
try { [Console]::InputEncoding = New-Object Text.UTF8Encoding $false; [Console]::OutputEncoding = New-Object Text.UTF8Encoding $false } catch { }
$raw = [Console]::In.ReadToEnd()
try { $in = $raw | ConvertFrom-Json } catch { exit 0 }
$cmd = [string]$in.tool_input.command
if ($cmd -notmatch '\bgit\b[^|;&]*\bcommit\b') { exit 0 }

# Which checkout is being committed: `git -C <path>`, else a leading `cd <path>`, else where the command runs.
$dir = [string]$in.cwd
if ($cmd -match 'git\s+-C\s+("([^"]+)"|''([^'']+)''|(\S+))') { $dir = @($Matches[2], $Matches[3], $Matches[4]) | Where-Object { $_ } | Select-Object -First 1 }
elseif ($cmd -match '^\s*(cd|Set-Location)\s+("([^"]+)"|''([^'']+)''|([^\s;&]+))') { $dir = @($Matches[3], $Matches[4], $Matches[5]) | Where-Object { $_ } | Select-Object -First 1 }
if ($dir -match '^/([a-zA-Z])/(.*)$') { $dir = "$($Matches[1]):\$($Matches[2])" }   # Git Bash path -> Windows path
if (-not $dir -or -not (Test-Path $dir)) { $dir = (Get-Location).Path }
$top = (& git -C $dir rev-parse --show-toplevel 2>$null)
if (-not $top) { exit 0 }
if (-not (Test-Path (Join-Path $top 'app\AndroidManifest.xml'))) { exit 0 }   # not this app's repo

# Does this commit touch app\? Staged files count; so do unstaged ones when the same command stages them.
$touched = @(& git -C $top diff --cached --name-only -- app)
if (-not $touched -and $cmd -match '\bgit\b[^|;&]*\badd\b|\bcommit\b[^|;&]*\s-[a-zA-Z]*a') {
    $touched = @(& git -C $top status --porcelain -- app)
}
if (-not $touched) { exit 0 }

# The checkout's own scripts when it has them (a worktree made before they existed doesn't), else these.
$scripts = Join-Path $top 'tests'
if (-not (Test-Path (Join-Path $scripts 'api25.ps1'))) { $scripts = $PSScriptRoot }
$failed = @()
foreach ($check in 'version', 'check', 'api25', 'unit/run') {
    $out = & powershell -NoProfile -ExecutionPolicy Bypass -File (Join-Path $scripts "$check.ps1") -Repo $top 2>&1 | ForEach-Object { "$_" }
    if ($LASTEXITCODE) {
        $tail = ($out | Where-Object { $_ -notmatch '^Note: ' } | Select-Object -Last 40) -join "`n"
        $failed += "tests\$check.ps1 failed:`n$tail"
    }
}
if (-not $failed) { exit 0 }
$reason = "Commit stopped: this commit touches app\ and a check failed. Fix it and commit again.`n`n" + ($failed -join "`n`n")
@{ hookSpecificOutput = @{ hookEventName = 'PreToolUse'; permissionDecision = 'deny'; permissionDecisionReason = $reason }
   systemMessage = 'Commit stopped: a check on the app failed.' } | ConvertTo-Json -Compress -Depth 5
exit 0
