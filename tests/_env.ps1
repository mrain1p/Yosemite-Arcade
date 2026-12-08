# Shared by the check scripts: finds the checkout, the JDK, the Android SDK and the libraries.
# Dot-source it:  . "$PSScriptRoot\_env.ps1" -Repo <checkout>
# Sets $Repo, $App, $Jdk, $Sdk, $BuildTools, $AndroidJar (android-34), $Libs. Throws with a plain reason when
# something is missing. Works in a git worktree: libs\ is git-ignored, so it is taken from the main checkout.
param([string]$Repo = '')
if (-not $Repo) { $Repo = Split-Path $PSScriptRoot -Parent }
$Repo = (Resolve-Path $Repo).Path
$App = Join-Path $Repo 'app'

$Jdk = $env:JAVA_HOME
if (-not $Jdk -or -not (Test-Path "$Jdk\bin\javac.exe")) {
    $Jdk = Get-ChildItem 'C:\Program Files\Eclipse Adoptium' -Directory -ErrorAction SilentlyContinue |
           Where-Object Name -match '^jdk-(1[7-9]|[2-9]\d)' | Sort-Object Name -Descending |
           Select-Object -First 1 -ExpandProperty FullName
}
if (-not $Jdk) { throw 'JDK 17+ not found (set JAVA_HOME)' }

function Get-ToolVersion($name) { try { [version]($name -replace '-.*$', '') } catch { [version]'0.0' } }
function Get-BuildToolsIn($s) {
    if (-not (Test-Path "$s\build-tools")) { return $null }
    Get-ChildItem "$s\build-tools" -Directory |
        Where-Object { (Get-ToolVersion $_.Name) -ge [version]'35.0.0' -and (Test-Path "$($_.FullName)\aapt2.exe") } |
        Sort-Object { Get-ToolVersion $_.Name } -Descending | Select-Object -First 1 -ExpandProperty FullName
}
$Sdk = @($env:ANDROID_HOME, $env:ANDROID_SDK_ROOT, "$env:LOCALAPPDATA\Android\Sdk", 'C:\Android') |
       Where-Object { $_ -and (Test-Path $_) } | Select-Object -Unique |
       Where-Object { (Get-BuildToolsIn $_) -and (Test-Path "$_\platforms\android-34\android.jar") } |
       Select-Object -First 1
if (-not $Sdk) { throw 'No Android SDK with build-tools 35+ and platforms;android-34 found' }
$BuildTools = Get-BuildToolsIn $Sdk
$AndroidJar = "$Sdk\platforms\android-34\android.jar"

$Libs = Join-Path $Repo 'libs'
# A staged snapshot (tests\precommit.ps1) is no checkout: it says where libs\ is
if ($env:ARCADE_LIBS -and -not (Test-Path "$Libs\*.jar")) { $Libs = $env:ARCADE_LIBS }
if (-not (Test-Path "$Libs\*.jar")) {
    # A worktree: the shared .git folder sits in the main checkout, and so does libs\.
    $common = (& git -C $Repo rev-parse --path-format=absolute --git-common-dir 2>$null)
    if ($common) { $Libs = Join-Path (Split-Path $common -Parent) 'libs' }
}
if (-not (Test-Path "$Libs\*.jar")) { throw "Libraries not found (run build.ps1 once in the main checkout): $Libs" }
