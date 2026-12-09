# Compiler warnings: compiles the app once with every javac warning switched on and counts them by kind.
# Not part of the commit checks (old Android APIs make hundreds of harmless "deprecated" lines); run it during
# a review pass and look at the kinds that are real mistakes when they appear:
#   fallthrough (a switch case runs into the next), finally, cast, static, empty, try, divzero, overrides.
#
#   powershell -ExecutionPolicy Bypass -File tests\lint.ps1                 # counts, then the non-noise kinds
#   powershell -ExecutionPolicy Bypass -File tests\lint.ps1 -Kind unchecked # every line of one kind
#   powershell -ExecutionPolicy Bypass -File tests\lint.ps1 -All            # every warning
param([string]$Repo = '', [string]$Kind = '', [switch]$All)
$ErrorActionPreference = 'Continue'
try { . "$PSScriptRoot\_env.ps1" -Repo $Repo; . "$PSScriptRoot\_compile.ps1" } catch { Write-Host "LINT FAILED: $_"; exit 1 }
$out = Join-Path $env:TEMP ("arcadelint-" + [guid]::NewGuid().ToString('N').Substring(0, 8))
try {
    # (-Xlint:-options comes after -Xlint:all, so the "bootstrap classpath" note stays off)
    $r = Invoke-AppCompile -Out $out -Flags '-Xlint:all', '-Xmaxwarns', '10000'
    if ($r.Failed) { $r.Lines | ForEach-Object { Write-Host $_ }; Write-Host "LINT FAILED: $($r.Failed)"; exit 1 }
    $lines = $r.Lines
} finally {
    Remove-Item -Recurse -Force $out -ErrorAction SilentlyContinue
}
$warn = @($lines | Where-Object { $_ -match 'warning: \[([a-z-]+)\]' } | ForEach-Object {
    $null = $_ -match '([^\\/]+\.java):(\d+): warning: \[([a-z-]+)\] (.*)$'
    [pscustomobject]@{ File = $Matches[1]; Line = [int]$Matches[2]; Kind = $Matches[3]; Text = $Matches[4] }
})
if ($All) { $warn | ForEach-Object { "{0}:{1} [{2}] {3}" -f $_.File, $_.Line, $_.Kind, $_.Text }; exit 0 }
if ($Kind) { $warn | Where-Object Kind -eq $Kind | ForEach-Object { "{0}:{1} {2}" -f $_.File, $_.Line, $_.Text }; exit 0 }
$warn | Group-Object Kind | Sort-Object Count -Descending | ForEach-Object { "{0,5}  {1}" -f $_.Count, $_.Name }
$noise = 'deprecation', 'rawtypes', 'unchecked', 'serial', 'removal'
$real = @($warn | Where-Object { $noise -notcontains $_.Kind })
"`n$($real.Count) outside the usual noise ($($noise -join ', ')):"
$real | Sort-Object Kind, File, Line | ForEach-Object { "  [{0}] {1}:{2} {3}" -f $_.Kind, $_.File, $_.Line, $_.Text }
