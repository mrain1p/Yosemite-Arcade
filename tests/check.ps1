# Compile check only (aapt2 + javac, as the build compiles), no APK, no signing. Safe in a git worktree: it never
# touches or makes a keystore.
#   powershell -ExecutionPolicy Bypass -File tests\check.ps1 [-Repo <checkout>] [-Fresh]
# Prints CHECK OK, or CHECK FAILED with the compiler's errors, and sets the exit code. The compiled app is kept in
# %TEMP% for tests\unit\run.ps1 (tests\_compile.ps1); -Fresh compiles it again even when nothing changed.
param([string]$Repo = '', [switch]$Fresh)
$ErrorActionPreference = 'Continue'
try { . "$PSScriptRoot\_env.ps1" -Repo $Repo; . "$PSScriptRoot\_compile.ps1" } catch { Write-Host "CHECK FAILED: $_"; exit 1 }
$r = Get-AppClasses -Fresh:$Fresh
$r.Lines | Where-Object { $_ -notmatch '^Note: ' } | ForEach-Object { Write-Host $_ }
if ($r.Failed) { Write-Host "CHECK FAILED: $($r.Failed)"; exit 1 }
Write-Host "CHECK OK$(if ($r.Was -eq 'reused') { ' (nothing changed since the last compile)' })"
