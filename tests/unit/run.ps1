# Unit tests: the app's pure logic on this PC's JVM. No device, no server, no downloads, no keystore.
#   powershell -ExecutionPolicy Bypass -File tests\unit\run.ps1 [-Repo <checkout>] [-Fresh]
# Last line is "unit tests: N passed" (exit 0) or "UNIT TESTS FAILED: ..." (exit 1).
#
# What it does: the app compiled as the build compiles it (tests\_compile.ps1: aapt2, javac --release 8 against
# android.jar and the libraries in libs.txt), kept in %TEMP% and shared with tests\check.ps1, reused while nothing
# under app\ changed (-Fresh compiles it again); then the small Android stand-ins in tests\unit\fakes and the tests;
# then T (tests\unit\T.java) runs every test class.
# At run time the stand-ins come BEFORE android.jar: android.jar has no code in it (every method throws "Stub!").
# -Repo: test another checkout's app (a worktree) with these tests. Tools and libs\ come from tests\_env.ps1.
param([string]$Repo = '', [switch]$Fresh)
$ErrorActionPreference = 'Continue'
$started = Get-Date
function Fail($why) { Write-Host "UNIT TESTS FAILED: $why"; exit 1 }
try { . "$PSScriptRoot\..\_env.ps1" -Repo $Repo; . "$PSScriptRoot\..\_compile.ps1" } catch { Fail "$_" }
$libJars = @($CompileLibs) + @($AppLibs)

function Javac($outDir, $classpath, $files, $what) {
    New-Item -ItemType Directory -Force $outDir | Out-Null
    $list = "$outDir.sources.txt"
    # an argument file with forward slashes and quotes: the project path has a space in it
    [IO.File]::WriteAllLines($list, [string[]]($files | ForEach-Object { '"' + ($_ -replace '\\', '/') + '"' }))
    & "$Jdk\bin\javac.exe" --release 8 -nowarn -Xlint:-options -encoding UTF-8 -classpath $classpath -d $outDir "@$list" 2>&1 |
        ForEach-Object { "$_" } | Where-Object { $_ -notmatch '^Note: ' }
    if ($LASTEXITCODE) { Fail "javac ($what)" }
}

# ---- the app's classes: compiled once, reused until something under app\ changes ---------------
$app = Get-AppClasses -Fresh:$Fresh
if ($app.Failed) { $app.Lines | Where-Object { $_ -notmatch '^Note: ' } | ForEach-Object { Write-Host $_ }; Fail "the app ($($app.Failed))" }
$appDir = $app.Dir
$out = Split-Path $appDir -Parent

# ---- the stand-ins and the tests: always compiled, together (a second or two) ------------------
Remove-Item "$out\tests", "$out\tmp" -Recurse -Force -ErrorAction SilentlyContinue
$fakeSrc = Get-ChildItem "$PSScriptRoot\fakes" -Recurse -Filter *.java | ForEach-Object { $_.FullName }
$testFiles = Get-ChildItem $PSScriptRoot -Filter *.java   # this folder only: tests\unit\waiting is not compiled
Javac "$out\tests" ((@($appDir) + $libJars + @($AndroidJar)) -join ';') (@($fakeSrc) + @($testFiles | ForEach-Object { $_.FullName })) 'the tests and stand-ins'

# ---- run ------------------------------------------------------------------------------------------
$names = $testFiles | ForEach-Object { $_.BaseName } | Where-Object { $_ -ne 'T' }
$runCp = (@("$out\tests", $appDir) + $libJars + @($AndroidJar)) -join ';'   # tests and stand-ins first, android.jar last
Write-Host ("app classes {0}; ready to run after {1:n1} s" -f $app.Was, ((Get-Date) - $started).TotalSeconds)
New-Item -ItemType Directory -Force "$out\tmp" | Out-Null   # the tests' scratch files
& "$Jdk\bin\java.exe" -cp $runCp "-Darcade.repo=$Repo" "-Djava.io.tmpdir=$out\tmp" com.yosemite.arcade.T @names 2>&1 | ForEach-Object { "$_" }
exit $LASTEXITCODE
