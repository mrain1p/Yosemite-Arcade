# The checks' one compile step: aapt2 (R.java) and javac on app\, against exactly the build's class path
# ($ClassPath from tests\_env.ps1: android.jar and the libraries in libs.txt, never anything else in libs\).
# Dot-source it after _env.ps1:  . "$PSScriptRoot\_compile.ps1"
#
#   Invoke-AppCompile -Out <dir> [-Boot <old android.jar>] [-Flags <javac flags>]
#       compiles into <dir>\obj and returns @{ Failed = <step or $null>; Lines = <javac's output> }.
#       -Boot compiles against an older platform (tests\api24.ps1); otherwise --release 8, as the build.
#   Get-AppClasses [-Fresh]
#       the app compiled as the build compiles it, kept in %TEMP% and reused while nothing it is made from changed
#       (tests\check.ps1 and tests\unit\run.ps1 share it, so a commit compiles the app once for both).
#       Returns @{ Dir = <classes>; Was = 'compiled' | 'reused'; Failed; Lines }.
$CompileScript = $PSCommandPath

function Invoke-AppCompile([string]$Out, [string]$Boot = '', [string[]]$Flags = @('-nowarn')) {
    New-Item -ItemType Directory -Force "$Out\gen", "$Out\obj" | Out-Null
    & "$BuildTools\aapt2.exe" compile --dir "$App\res" -o "$Out\res.zip"
    if ($LASTEXITCODE) { return @{ Failed = 'aapt2 compile'; Lines = @() } }
    & "$BuildTools\aapt2.exe" link -o "$Out\u.apk" -I $AndroidJar --manifest "$App\AndroidManifest.xml" -R "$Out\res.zip" `
        --java "$Out\gen" -A "$App\assets" --auto-add-overlay
    if ($LASTEXITCODE) { return @{ Failed = 'aapt2 link'; Lines = @() } }
    # an argument file with forward slashes and quotes: the project path may contain spaces
    $src = Get-ChildItem "$App\java", "$Out\gen" -Recurse -Filter *.java | ForEach-Object { '"' + ($_.FullName -replace '\\', '/') + '"' }
    [IO.File]::WriteAllLines("$Out\src.txt", [string[]]$src)
    if ($Boot) {
        # the old platform's classes in place of android-34's; the libraries as the build has them
        $how = @('-source', '8', '-target', '8', '-bootclasspath', $Boot, '-classpath', ((@($CompileLibs) + $AppLibs) -join ';'))
    } else {
        $how = @('--release', '8', '-classpath', $ClassPath)
    }
    $lines = @(& "$Jdk\bin\javac.exe" @how @Flags -Xlint:-options -encoding UTF-8 -d "$Out\obj" "@$Out\src.txt" 2>&1 | ForEach-Object { "$_" })
    return @{ Failed = $(if ($LASTEXITCODE) { 'javac' } else { $null }); Lines = $lines }
}

function Get-AppClasses([switch]$Fresh) {
    $sha = [Security.Cryptography.SHA1]::Create()
    function Hash($text) { -join ($sha.ComputeHash([Text.Encoding]::UTF8.GetBytes($text)) | ForEach-Object { $_.ToString('x2') }) }
    $out = Join-Path $env:TEMP ('arcade-app-' + (Hash $Repo.ToLower()).Substring(0, 10))
    # what the classes are made from: every input file (name, size, time), the tools, the class path, this script
    $inputs = @(Get-ChildItem "$App\java", "$App\res", "$App\assets" -Recurse -File) + @(Get-Item "$App\AndroidManifest.xml")
    $stamp = Hash ((($inputs | ForEach-Object { "$($_.FullName)|$($_.Length)|$($_.LastWriteTimeUtc.Ticks)" }) -join "`n") +
                   "`n$Jdk`n$BuildTools`n$ClassPath`n" + [IO.File]::ReadAllText($CompileScript))
    $stampFile = "$out\app.stamp"
    if (-not $Fresh -and (Test-Path "$out\obj") -and (Test-Path $stampFile) -and (Get-Content $stampFile -Raw).Trim() -eq $stamp) {
        return @{ Dir = "$out\obj"; Was = 'reused'; Failed = $null; Lines = @() }
    }
    Remove-Item $out -Recurse -Force -ErrorAction SilentlyContinue
    if (Test-Path "$out\obj") { return @{ Dir = "$out\obj"; Was = 'compiled'; Failed = "emptying $out (a file in it is in use?)"; Lines = @() } }
    $r = Invoke-AppCompile -Out $out
    # the stamp only after a compile that worked: a failed one is never taken for a good one next time
    if (-not $r.Failed) { [IO.File]::WriteAllText($stampFile, $stamp) }
    return @{ Dir = "$out\obj"; Was = 'compiled'; Failed = $r.Failed; Lines = $r.Lines }
}
