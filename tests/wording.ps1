# Wording check: player text names the device it runs on through Device.here / hereCap / kind, never "this TV"
# written out, because the same screens run on phones and tablets (phone mode). A literal that says TV is fine
# only on a TV: inside a Device.tv() branch, a Fire TV branch, a log line, or text read on another device.
#
#   powershell -ExecutionPolicy Bypass -File tests\wording.ps1            # fail on a new "TV" literal
#   powershell -ExecutionPolicy Bypass -File tests\wording.ps1 -Update    # accept the current list as known
#
# Looks at string literals in app\java (double quotes) and app\assets\phone.html (single quotes) that contain the
# word TV or TVs. The ones that are right where they are sit in tests\wording-known.txt, one per line as
# "File | literal" (no line numbers, so edits elsewhere don't disturb them). A literal NOT in that file fails:
# use Device.here(c) / Device.hereCap(c) / Device.kind(c), or put the TV text in a Device.tv(c) branch, then
# run with -Update and review the new lines.
#
# Key words too: player text in app\java that names a remote's or controller's key (OK, Hold OK, LB, RB,
# "Y favorite", Hold Select, Hold Back) says what to press on a TV and means nothing to a finger. It goes through
# Device.say(c, keys, finger), or sits in a legend a phone hides (hints / mountHints / hintsBar / a tools frame /
# a key cap / a dialog footer) or a Device.tv() branch; any other such literal must be in the known list too.
# Not wired into tests\precommit.ps1 (yet): run it by hand after changing player text.
param([string]$Repo = '', [switch]$Update)
$ErrorActionPreference = 'Continue'
if (-not $Repo) { $Repo = Split-Path $PSScriptRoot -Parent }
$knownFile = Join-Path $PSScriptRoot 'wording-known.txt'
$tvWord = '\bTVs?\b'
$keyWord = '\bOK\b|\bLB\b|\bRB\b|Y favorite|Hold Select|Hold Back'
# a line with one of these says its key words where only a remote or a controller reads them
$keyPlace = 'Device\.say\(|hints\(|mountHints\(|hintsBar\(|\.frame\(|\bkey\(|hintKey\(|footItem\(|Device\.tv\(|DebugLog\.|Log\.[dwie]\('

$found = New-Object System.Collections.Generic.List[object]
function Scan($file, $quote, $keyScan) {
    $name = Split-Path $file -Leaf
    $lit = if ($quote -eq '"') { '"(?:[^"\\]|\\.)*"' } else { "'(?:[^'\\]|\\.)*'" }
    $n = 0
    foreach ($line in [IO.File]::ReadAllLines($file)) {
        $n++
        $t = $line.Trim()
        if ($t.StartsWith('*') -or $t.StartsWith('/*') -or $t.StartsWith('//')) { continue } # comments
        $keyLine = $keyScan -and $line -notmatch $keyPlace
        foreach ($m in [regex]::Matches($line, $lit)) {
            if ($m.Value -cmatch $tvWord -or ($keyLine -and $m.Value -cmatch $keyWord)) { $found.Add(@{ key = "$name | $($m.Value)"; at = "${name}:$n" }) }
        }
    }
}
Get-ChildItem (Join-Path $Repo 'app\java') -Recurse -Filter *.java | ForEach-Object { Scan $_.FullName '"' $true }
Scan (Join-Path $Repo 'app\assets\phone.html') "'" $false
$keys = $found | ForEach-Object { $_.key } | Sort-Object -Unique

if ($Update) {
    $head = @('# String literals that say TV and are right where they are: a Device.tv() or Fire TV branch, a log line, a',
              '# comment, or a name that is not about the device. Also key words (OK, LB, RB, Hold Select...) that are',
              '# right: a legend a phone hides, a button or HTTP status name, a TV branch on another line, a controller',
              '# legend. Written by tests\wording.ps1 -Update; review every new line before accepting it. Format: File | literal')
    [IO.File]::WriteAllLines($knownFile, @($head) + @($keys), (New-Object Text.UTF8Encoding $false))
    Write-Host "WORDING: wrote $($keys.Count) known literals to tests\wording-known.txt"
    exit 0
}
$known = @()
if (Test-Path $knownFile) { $known = Get-Content $knownFile -Encoding UTF8 | Where-Object { $_ -and -not $_.StartsWith('#') } }
$new = $found | Where-Object { $known -notcontains $_.key }
$gone = $known | Where-Object { $keys -notcontains $_ }
if ($gone) { Write-Host "WORDING: $(@($gone).Count) known literal(s) no longer found (run -Update to tidy the list)" }
if ($new) {
    Write-Host "WORDING FAILED: $(@($new).Count) literal(s) say TV or name a key and aren't known. Use Device.here /"
    Write-Host '  hereCap / kind or Device.say(c, keys, finger), or keep the TV text in a Device.tv() branch, then run'
    Write-Host '  tests\wording.ps1 -Update:'
    foreach ($x in $new) { Write-Host "  $($x.at)  $($x.key)" }
    exit 1
}
Write-Host "WORDING OK ($($keys.Count) known TV and key literals)"
exit 0
