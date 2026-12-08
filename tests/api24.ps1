# Old-Android check: compiles the app against Android 7.0 (API 24), the oldest the app installs on (minSdk 24;
# a Fire TV on Fire OS 6, Android 7.1, is in real use). The normal build compiles against API 34 with Java 8's own
# class list, so a call that only exists on newer Android (File.toPath(), String.join(), ...) builds fine and
# then crashes on such a device. That shipped once: the app crashed on the Fire TV right after picking a server.
#
#   powershell -ExecutionPolicy Bypass -File tests\api24.ps1            # fail on anything new
#   powershell -ExecutionPolicy Bypass -File tests\api24.ps1 -Update    # accept the current list as known
#
# Every use of a newer API shows up here as a compile error. The ones that are safe (behind an SDK_INT check)
# are listed in tests\api24-known.txt, one line per USE (a key repeats once for each use), without line numbers
# so edits elsewhere in a file don't disturb them. A key found more often than it is listed fails the check, so a
# second unguarded use of something already known in that file is caught too. Either guard it with
# `if (Build.VERSION.SDK_INT >= ...)` and run with -Update, or use an older API.
# Needs: sdkmanager "platforms;android-24"
param([string]$Repo = '', [switch]$Update)
$ErrorActionPreference = 'Continue'
try { . "$PSScriptRoot\_env.ps1" -Repo $Repo } catch { Write-Host "API24 FAILED: $_"; exit 1 }
$old = "$Sdk\platforms\android-24\android.jar"
if (-not (Test-Path $old)) { Write-Host 'API24 FAILED: platforms;android-24 is not installed (sdkmanager "platforms;android-24")'; exit 1 }
$knownFile = Join-Path $PSScriptRoot 'api24-known.txt'
$out = Join-Path $env:TEMP ("arcadeapi24-" + [guid]::NewGuid().ToString('N').Substring(0, 8))
New-Item -ItemType Directory -Force "$out\gen", "$out\obj" | Out-Null
try {
    & "$BuildTools\aapt2.exe" compile --dir "$App\res" -o "$out\res.zip"
    if ($LASTEXITCODE) { Write-Host 'API24 FAILED: aapt2 compile'; exit 1 }
    & "$BuildTools\aapt2.exe" link -o "$out\u.apk" -I $AndroidJar --manifest "$App\AndroidManifest.xml" -R "$out\res.zip" --java "$out\gen" -A "$App\assets" --auto-add-overlay
    if ($LASTEXITCODE) { Write-Host 'API24 FAILED: aapt2 link'; exit 1 }
    $src = Get-ChildItem "$App\java", "$out\gen" -Recurse -Filter *.java | ForEach-Object { '"' + ($_.FullName -replace '\\', '/') + '"' }
    [IO.File]::WriteAllLines("$out\src.txt", $src)
    $cp = (Get-ChildItem $Libs -Filter *.jar | ForEach-Object { $_.FullName }) -join ';'
    $lines = & "$Jdk\bin\javac.exe" -source 8 -target 8 -bootclasspath $old -nowarn -Xlint:-options -Xmaxerrs 100000 -encoding UTF-8 -classpath $cp -d "$out\obj" "@$out\src.txt" 2>&1 | ForEach-Object { "$_" }
} finally {
    Remove-Item -Recurse -Force $out -ErrorAction SilentlyContinue
}

# One entry per error: "File.java | message | symbol | location" (no line numbers).
$found = New-Object System.Collections.Generic.List[object]
$cur = $null
foreach ($l in $lines) {
    if ($l -match '^(.*[\\/])?([^\\/]+\.java):(\d+): error: (.*)$') {
        if ($cur) { $found.Add($cur) }
        $cur = @{ file = $Matches[2]; line = $Matches[3]; msg = $Matches[4].Trim(); sym = ''; loc = '' }
    } elseif ($cur -and $l -match '^\s+symbol:\s+(.*)$') { $cur.sym = $Matches[1].Trim() }
    elseif ($cur -and $l -match '^\s+location:\s+(.*)$') { $cur.loc = $Matches[1].Trim() }
}
if ($cur) { $found.Add($cur) }
foreach ($f in $found) { $f.key = (@($f.file, $f.msg, $f.sym, $f.loc) -join ' | ') }
# every use, repeats kept (case-sensitive, as check.sh's LC_ALL=C)
$keys = @($found | ForEach-Object { $_.key } | Sort-Object -CaseSensitive)

if ($Update) {
    $head = @('# Uses of Android APIs newer than 7.0 (API 24) that are known to be safe: each sits behind an SDK_INT check',
              '# or is a callback old Android never calls. Written by tests\api24.ps1 -Update; review every new line',
              '# before accepting it. Format: File | compiler message | symbol | location')
    [IO.File]::WriteAllLines($knownFile, @($head) + @($keys), (New-Object Text.UTF8Encoding $false))
    Write-Host "API24: wrote $($keys.Count) known uses to tests\api24-known.txt"
    exit 0
}
$known = @()
if (Test-Path $knownFile) { $known = Get-Content $knownFile -Encoding UTF8 | Where-Object { $_ -and -not $_.StartsWith('#') } }
# Counted per key, case-sensitively (as check.sh's comm): three uses known and four found is one new use.
function Get-KeyCounts($list) {
    $n = New-Object 'System.Collections.Generic.Dictionary[string,int]' ([StringComparer]::Ordinal)
    foreach ($k in $list) { if ($n.ContainsKey($k)) { $n[$k]++ } else { $n[$k] = 1 } }
    return ,$n
}
$haveN = Get-KeyCounts $keys
$knownN = Get-KeyCounts $known
$grown = @($haveN.Keys | Where-Object { $haveN[$_] -gt $(if ($knownN.ContainsKey($_)) { $knownN[$_] } else { 0 }) })
$new = @($found | Where-Object { $grown -ccontains $_.key }) # every use of a key that grew: the new one is among them
$gone = @($knownN.Keys | Where-Object { $knownN[$_] -gt $(if ($haveN.ContainsKey($_)) { $haveN[$_] } else { 0 }) })
if ($gone.Count) { Write-Host "API24 note: $($gone.Count) known kind(s) are used less often than listed (run with -Update to prune)." }
if ($new.Count) {
    Write-Host "API24 FAILED: more uses of an API newer than Android 7.0 than are known to be guarded ($($grown.Count) kind(s); every use of each is listed, the new one among them):"
    $new | Sort-Object { $_.file }, { [int]$_.line } | ForEach-Object { Write-Host ("  {0}:{1}  {2}  {3}  {4}" -f $_.file, $_.line, $_.msg, $_.sym, $_.loc) }
    Write-Host 'Guard each with an SDK_INT check (then tests\api24.ps1 -Update), or use an older API.'
    exit 1
}
Write-Host "API24 OK ($($keys.Count) known guarded uses)"
