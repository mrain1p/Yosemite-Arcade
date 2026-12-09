# Shared by build.ps1 and the check scripts: finds the checkout, the JDK, the Android SDK, the NDK and the libraries.
# Dot-source it:  . "$PSScriptRoot\_env.ps1" -Repo <checkout> [-NoLibs]
# Sets $Repo, $App, $Jdk, $Sdk, $BuildTools, $AndroidJar (android-34), $Ndk (empty when none), and unless -NoLibs:
# $Libs (the folder), $AppLibs, $CompileLibs and $ClassPath (android.jar + those: exactly what the build compiles
# against). Throws with a plain reason when something is missing. tests/_env.sh is the same for bash.
# Works in a git worktree: libs\ is git-ignored, so it is taken from the main checkout when this one has none.
param([string]$Repo = '', [switch]$NoLibs)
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
# build-tools 35+: 34's d8 crashes on androidx.webkit 1.18
function Get-BuildToolsIn($s) {
    if (-not (Test-Path "$s\build-tools")) { return $null }
    Get-ChildItem "$s\build-tools" -Directory |
        Where-Object { (Get-ToolVersion $_.Name) -ge [version]'35.0.0' -and (Test-Path "$($_.FullName)\aapt2.exe") -and (Test-Path "$($_.FullName)\d8.bat") } |
        Sort-Object { Get-ToolVersion $_.Name } -Descending | Select-Object -First 1 -ExpandProperty FullName
}
# A machine can have more than one SDK (e.g. C:\Android and Android Studio's): the first that has BOTH build-tools
# 35+ and the android-34 platform, rather than the first that merely exists.
$candidates = @($env:ANDROID_HOME, $env:ANDROID_SDK_ROOT, "$env:LOCALAPPDATA\Android\Sdk", 'C:\Android') |
              Where-Object { $_ -and (Test-Path $_) } | Select-Object -Unique
$Sdk = $candidates | Where-Object { (Get-BuildToolsIn $_) -and (Test-Path "$_\platforms\android-34\android.jar") } |
       Select-Object -First 1
if (-not $Sdk) {
    $found = ($candidates | ForEach-Object { "  $_" }) -join "`n"
    throw "No Android SDK has both build-tools 35+ and platforms;android-34. SDKs found:`n$found`n" +
          'Install into one of them: sdkmanager "build-tools;35.0.0" "platforms;android-34"'
}
$BuildTools = Get-BuildToolsIn $Sdk
$AndroidJar = "$Sdk\platforms\android-34\android.jar"
# the NDK (optional: only the native sound library needs it): ANDROID_NDK, else the newest in the SDK
$Ndk = ''
if ($env:ANDROID_NDK -and (Test-Path "$env:ANDROID_NDK\toolchains\llvm")) { $Ndk = $env:ANDROID_NDK }
else {
    $Ndk = Get-ChildItem "$Sdk\ndk" -Directory -ErrorAction SilentlyContinue | Sort-Object { Get-ToolVersion $_.Name } -Descending |
           Select-Object -First 1 -ExpandProperty FullName
    if (-not $Ndk) { $Ndk = '' }
}

. "$PSScriptRoot\_libs.ps1"
if (-not $NoLibs) {
    # this checkout's libs\; a staged snapshot (tests\precommit.ps1) is no checkout and says where they are; a
    # worktree shares the main checkout's (the .git folder sits there)
    $Libs = Join-Path $Repo 'libs'
    if (-not (Test-LibsIn $Repo $Libs) -and $env:ARCADE_LIBS) { $Libs = $env:ARCADE_LIBS }
    if (-not (Test-LibsIn $Repo $Libs)) {
        $common = (& git -C $Repo rev-parse --path-format=absolute --git-common-dir 2>$null)
        if ($common) { $Libs = Join-Path (Split-Path $common -Parent) 'libs' }
    }
    $l = Get-ArcadeLibs -Repo $Repo -Dir $Libs
    $AppLibs = $l.App
    $CompileLibs = $l.Compile
    $ClassPath = (@($AndroidJar) + $CompileLibs + $AppLibs) -join ';'
}
