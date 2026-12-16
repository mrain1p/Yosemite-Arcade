# Shared by build.ps1 and the check scripts: finds the checkout, the JDK, the Android SDK, the NDK and the libraries.
# Dot-source it:  . "$PSScriptRoot\_env.ps1" -Repo <checkout> [-NoLibs]
# Sets $Repo, $App, $Jdk, $Sdk, $BuildTools, $AndroidJar (the pinned platform), $Ndk (empty when none), $JdkVersion, $Pin, and unless -NoLibs:
# $Libs (the folder), $AppLibs, $CompileLibs and $ClassPath (android.jar + those: exactly what the build compiles
# against). Throws with a plain reason when something is missing. tests/_env.sh is the same for bash.
# Works in a git worktree: libs\ is git-ignored, so it is taken from the main checkout when this one has none.
param([string]$Repo = '', [switch]$NoLibs)
if (-not $Repo) { $Repo = Split-Path $PSScriptRoot -Parent }
$Repo = (Resolve-Path $Repo).Path
$App = Join-Path $Repo 'app'

# ---- the pinned versions (tools\versions.txt): every tool below must be exactly these
$Pin = @{}
Get-Content (Join-Path $Repo 'tools\versions.txt') | ForEach-Object {
    if ($_ -match '^\s*([a-z][a-z-]*)\s+(\S+)') { $Pin[$Matches[1]] = $Matches[2] }
}
foreach ($k in 'build-tools', 'platform', 'ndk', 'jdk') { if (-not $Pin[$k]) { throw "tools\versions.txt does not name $k" } }
# what a tool's folder says it is (source.properties), not what the folder is called
function Get-PkgRevision($dir) {
    $m = Select-String -Path "$dir\source.properties" -Pattern '^Pkg\.Revision\s*=\s*(.+)$' -ErrorAction SilentlyContinue | Select-Object -First 1
    if ($m) { $m.Matches[0].Groups[1].Value.Trim() } else { '' }
}

# ---- JDK: the pinned major version
$Jdk = $env:JAVA_HOME
if (-not $Jdk -or -not (Test-Path "$Jdk\bin\javac.exe")) {
    $Jdk = Get-ChildItem 'C:\Program Files\Eclipse Adoptium' -Directory -ErrorAction SilentlyContinue |
           Where-Object Name -match "^jdk-$($Pin['jdk'])\." | Sort-Object Name -Descending |
           Select-Object -First 1 -ExpandProperty FullName
}
if (-not $Jdk) { throw "JDK $($Pin['jdk']) not found (set JAVA_HOME)" }
# (the JDK's own "release" file: asking javac would write to stderr, which PowerShell 5.1 turns into an error)
$JdkVersion = ''
$rel = Select-String -Path "$Jdk\release" -Pattern '^JAVA_VERSION="?([^"]+)"?' -ErrorAction SilentlyContinue | Select-Object -First 1
if ($rel) { $JdkVersion = $rel.Matches[0].Groups[1].Value }
if (($JdkVersion -split '\.')[0] -ne $Pin['jdk']) {
    throw "The JDK at $Jdk is '$JdkVersion', and this app is built with JDK $($Pin['jdk']) (tools\versions.txt): point JAVA_HOME at a JDK $($Pin['jdk'])."
}

# ---- Android SDK. A machine can have more than one (e.g. C:\Android and Android Studio's): the first that has
# BOTH the pinned build-tools and the pinned platform, rather than the first that merely exists.
function Get-BuildToolsIn($s) {
    $d = "$s\build-tools\$($Pin['build-tools'])"
    if ((Test-Path "$d\aapt2.exe") -and (Test-Path "$d\d8.bat")) { $d } else { $null }
}
$candidates = @($env:ANDROID_HOME, $env:ANDROID_SDK_ROOT, "$env:LOCALAPPDATA\Android\Sdk", 'C:\Android') |
              Where-Object { $_ -and (Test-Path $_) } | Select-Object -Unique
$Sdk = $candidates | Where-Object { (Get-BuildToolsIn $_) -and (Test-Path "$_\platforms\$($Pin['platform'])\android.jar") } |
       Select-Object -First 1
if (-not $Sdk) {
    $found = ($candidates | ForEach-Object { "  $_" }) -join "`n"
    throw "No Android SDK has both build-tools $($Pin['build-tools']) and platforms;$($Pin['platform']), the versions in tools\versions.txt. SDKs found:`n$found`n" +
          "Install into one of them: sdkmanager `"build-tools;$($Pin['build-tools'])`" `"platforms;$($Pin['platform'])`""
}
$BuildTools = Get-BuildToolsIn $Sdk
if ((Get-PkgRevision $BuildTools) -ne $Pin['build-tools']) {
    throw "$BuildTools says it is build-tools $(Get-PkgRevision $BuildTools), not $($Pin['build-tools']) (tools\versions.txt): install it again."
}
$AndroidJar = "$Sdk\platforms\$($Pin['platform'])\android.jar"
# The NDK (optional on a PC: only the native sound library needs it): the pinned one or none. ANDROID_NDK when it
# is set, else the pinned version in the SDK. Another version is refused, not used quietly: the sound library in a
# release must come from the compiler the checks ran with.
$Ndk = ''
if ($env:ANDROID_NDK -and (Test-Path "$env:ANDROID_NDK\toolchains\llvm")) {
    if ((Get-PkgRevision $env:ANDROID_NDK) -ne $Pin['ndk']) {
        throw "ANDROID_NDK is NDK $(Get-PkgRevision $env:ANDROID_NDK), and this app is built with $($Pin['ndk']) (tools\versions.txt): sdkmanager `"ndk;$($Pin['ndk'])`""
    }
    $Ndk = $env:ANDROID_NDK
} elseif ((Test-Path "$Sdk\ndk\$($Pin['ndk'])\toolchains\llvm") -and (Get-PkgRevision "$Sdk\ndk\$($Pin['ndk'])") -eq $Pin['ndk']) {
    $Ndk = "$Sdk\ndk\$($Pin['ndk'])"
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
