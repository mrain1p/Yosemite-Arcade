# Unit tests: the app's pure logic on this PC's JVM. No device, no server, no downloads, no keystore.
#   powershell -ExecutionPolicy Bypass -File tests\unit\run.ps1 [-Repo <checkout>] [-Fresh]
# Last line is "unit tests: N passed" (exit 0) or "UNIT TESTS FAILED: ..." (exit 1).
#
# What it does: aapt2 makes R.java, javac compiles all of app\java (against android.jar, as the build does), the
# small Android stand-ins in tests\unit\fakes and the tests, then T (tests\unit\T.java) runs every test class.
# The compiled app is kept in %TEMP% and reused while nothing under app\ changed (-Fresh compiles it again).
# At run time the stand-ins come BEFORE android.jar: android.jar has no code in it (every method throws "Stub!").
# -Repo: test another checkout's app (a worktree) with these tests. Tools and libs\ come from tests\_env.ps1.
param([string]$Repo = '', [switch]$Fresh)
$ErrorActionPreference = 'Continue'
$started = Get-Date
function Fail($why) { Write-Host "UNIT TESTS FAILED: $why"; exit 1 }
try { . "$PSScriptRoot\..\_env.ps1" -Repo $Repo } catch { Fail "$_" }
$libJars = @(Get-ChildItem $Libs -Filter *.jar | ForEach-Object { $_.FullName })

function Javac($outDir, $classpath, $files, $what) {
    New-Item -ItemType Directory -Force $outDir | Out-Null
    $list = "$outDir.sources.txt"
    # an argument file with forward slashes and quotes: the project path has a space in it
    [IO.File]::WriteAllLines($list, [string[]]($files | ForEach-Object { '"' + ($_ -replace '\\', '/') + '"' }))
    & "$Jdk\bin\javac.exe" -nowarn -Xlint:-options -encoding UTF-8 -classpath $classpath -d $outDir "@$list" 2>&1 |
        ForEach-Object { "$_" } | Where-Object { $_ -notmatch '^Note: ' }
    if ($LASTEXITCODE) { Fail "javac ($what)" }
}

# ---- the app's classes: compiled once, reused until something under app\ changes ---------------
$sha = [Security.Cryptography.SHA1]::Create()
function Hash($text) { -join ($sha.ComputeHash([Text.Encoding]::UTF8.GetBytes($text)) | ForEach-Object { $_.ToString('x2') }) }
$out = Join-Path $env:TEMP ('arcade-unit-' + (Hash $Repo.ToLower()).Substring(0, 10))
$inputs = @(Get-ChildItem "$App\java", "$App\res" -Recurse -File) + @(Get-Item "$App\AndroidManifest.xml")
$stamp = Hash ((($inputs | ForEach-Object { "$($_.FullName)|$($_.Length)|$($_.LastWriteTimeUtc.Ticks)" }) -join "`n") + "`n$AndroidJar`n" + ($libJars -join ';'))
$stampFile = "$out\app.stamp"
if ($Fresh -or -not (Test-Path $stampFile) -or (Get-Content $stampFile -Raw).Trim() -ne $stamp) {
    Remove-Item $out -Recurse -Force -ErrorAction SilentlyContinue
    New-Item -ItemType Directory -Force "$out\gen" | Out-Null
    & "$BuildTools\aapt2.exe" compile --dir "$App\res" -o "$out\res.zip"
    if ($LASTEXITCODE) { Fail 'aapt2 compile' }
    & "$BuildTools\aapt2.exe" link -o "$out\u.apk" -I $AndroidJar --manifest "$App\AndroidManifest.xml" -R "$out\res.zip" --java "$out\gen" --auto-add-overlay
    if ($LASTEXITCODE) { Fail 'aapt2 link' }
    $src = Get-ChildItem "$App\java", "$out\gen" -Recurse -Filter *.java | ForEach-Object { $_.FullName }
    Javac "$out\app" ((@($AndroidJar) + $libJars) -join ';') $src 'the app'
    [IO.File]::WriteAllText($stampFile, $stamp)
    $appWas = 'compiled'
} else { $appWas = 'reused' }

# ---- the stand-ins and the tests: always compiled, together (a second or two) ------------------
Remove-Item "$out\tests", "$out\tmp" -Recurse -Force -ErrorAction SilentlyContinue
$fakeSrc = Get-ChildItem "$PSScriptRoot\fakes" -Recurse -Filter *.java | ForEach-Object { $_.FullName }
$testFiles = Get-ChildItem $PSScriptRoot -Filter *.java   # this folder only: tests\unit\waiting is not compiled
Javac "$out\tests" ((@("$out\app") + $libJars + @($AndroidJar)) -join ';') (@($fakeSrc) + @($testFiles | ForEach-Object { $_.FullName })) 'the tests and stand-ins'

# ---- run ------------------------------------------------------------------------------------------
$names = $testFiles | ForEach-Object { $_.BaseName } | Where-Object { $_ -ne 'T' }
$runCp = (@("$out\tests", "$out\app") + $libJars + @($AndroidJar)) -join ';'   # tests and stand-ins first, android.jar last
Write-Host ("app classes {0}; ready to run after {1:n1} s" -f $appWas, ((Get-Date) - $started).TotalSeconds)
New-Item -ItemType Directory -Force "$out\tmp" | Out-Null   # the tests' scratch files
& "$Jdk\bin\java.exe" -cp $runCp "-Darcade.repo=$Repo" "-Djava.io.tmpdir=$out\tmp" com.yosemite.arcade.T @names 2>&1 | ForEach-Object { "$_" }
exit $LASTEXITCODE
