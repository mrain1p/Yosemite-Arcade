# Builds YosemiteArcade.apk on Windows without Gradle (same pipeline as build.sh and Wave TV's build.ps1):
#   aapt2 compile -> aapt2 link -> javac -> d8 -> zipalign -> apksigner
#
# Needs:
#   - JDK 17+          (JAVA_HOME, or Eclipse Adoptium under C:\Program Files\Eclipse Adoptium)
#   - Android SDK      (ANDROID_HOME / ANDROID_SDK_ROOT / C:\Android / %LOCALAPPDATA%\Android\Sdk)
#       build-tools 35+   (34's d8 crashes on androidx.webkit 1.18:  sdkmanager "build-tools;35.0.0")
#       platforms;android-34
#   - Internet on first run: the androidx / zxing libraries are downloaded into .\libs (cached).
#
# Signing: .\arcadetv-test.keystore with the password from ARCADETV_KEYSTORE_PASS, else .\.keystore-pass.
# Builds must be signed with this same key to install over the copy already on the TV. Without that key the
# build refuses to start; it never makes a key of its own.
#
#   .\build.ps1 -Store   builds YosemiteArcade-store.apk, the copy for an app store: the same code, with the
#                        permission to install a download left out of its manifest. Without it the app never
#                        looks for or installs its own updates (Updates.own); the store does that.
#   .\build.ps1 -Bundle  builds YosemiteArcade.aab, the store copy as an app bundle: the form Google Play
#                        takes (it refuses an APK from a new app). Same steps up to d8, then bundletool and
#                        jarsigner in place of zipalign and apksigner. Signed with the same key, which Play
#                        treats as the upload key. bundletool is fetched once into .\libs like the libraries.
#
# The store copies build in .\build-store, so they never disturb a normal build in .\build.
param([switch]$Store, [switch]$Bundle)
if ($Bundle) { $Store = $true }

$ErrorActionPreference = 'Stop'
$root  = Split-Path -Parent $MyInvocation.MyCommand.Path
$app   = Join-Path $root 'app'
$build = Join-Path $root $(if ($Store) { 'build-store' } else { 'build' })
$libs  = Join-Path $root 'libs'
# Only ever the app's own key: a build signed with any other can't install over the copy on a TV or phone
# (every installed copy would have to be uninstalled). So no key here means no build, never a fresh key.
$ksPath = Join-Path $root 'arcadetv-test.keystore'
if (-not (Test-Path $ksPath)) {
    throw "No signing key at $ksPath. Builds are only signed with the app's own key: copy arcadetv-test.keystore " +
          'and .keystore-pass in unchanged from the main checkout. Never make a new key.'
}

# ---- tools ---------------------------------------------------------------------
$jdk = $env:JAVA_HOME
if (-not $jdk -or -not (Test-Path "$jdk\bin\javac.exe")) {
    $jdk = Get-ChildItem 'C:\Program Files\Eclipse Adoptium' -Directory -ErrorAction SilentlyContinue |
           Where-Object Name -match '^jdk-(1[7-9]|[2-9]\d)' | Sort-Object Name -Descending |
           Select-Object -First 1 -ExpandProperty FullName
}
if (-not $jdk) { throw 'JDK 17+ not found (set JAVA_HOME)' }

function VersionOf($name) { try { [version]($name -replace '-.*$', '') } catch { [version]'0.0' } }
function BuildToolsIn($s) {
    if (-not (Test-Path "$s\build-tools")) { return $null }
    Get-ChildItem "$s\build-tools" -Directory |
        Where-Object { (VersionOf $_.Name) -ge [version]'35.0.0' -and (Test-Path "$($_.FullName)\d8.bat") } |
        Sort-Object { VersionOf $_.Name } -Descending | Select-Object -First 1 -ExpandProperty FullName
}
# A machine can have more than one SDK (e.g. C:\Android and Android Studio's); use the first one that has
# BOTH build-tools 35+ and the android-34 platform, rather than the first one that merely exists.
$candidates = @($env:ANDROID_HOME, $env:ANDROID_SDK_ROOT, "$env:LOCALAPPDATA\Android\Sdk", 'C:\Android') |
              Where-Object { $_ -and (Test-Path $_) } | Select-Object -Unique
$sdk = $candidates | Where-Object { (BuildToolsIn $_) -and (Test-Path "$_\platforms\android-34\android.jar") } |
       Select-Object -First 1
if (-not $sdk) {
    $found = ($candidates | ForEach-Object { "  $_" }) -join "`n"
    throw "No Android SDK has both build-tools 35+ and platforms;android-34. SDKs found:`n$found`n" +
          'Install into one of them: sdkmanager "build-tools;35.0.0" "platforms;android-34"'
}
$bt = BuildToolsIn $sdk
$androidJar = "$sdk\platforms\android-34\android.jar"

$env:JAVA_HOME = $jdk
$env:PATH = "$jdk\bin;$env:PATH"
$javac = "$jdk\bin\javac.exe"; $jar = "$jdk\bin\jar.exe"
$java = "$jdk\bin\java.exe"; $jarsigner = "$jdk\bin\jarsigner.exe"
$aapt2 = "$bt\aapt2.exe"; $zipalign = "$bt\zipalign.exe"; $apksigner = "$bt\apksigner.bat"; $d8 = "$bt\d8.bat"

Write-Host "JDK:        $jdk"
Write-Host "SDK:        $sdk"
Write-Host "BuildTools: $bt"

# ---- libraries (downloaded once into .\libs) -----------------------------------------
New-Item -ItemType Directory -Force $libs | Out-Null
$G = 'https://dl.google.com/dl/android/maven2'
$M = 'https://repo1.maven.org/maven2'
function Get-Dep($url, $file) {
    $out = Join-Path $libs $file
    if (-not (Test-Path $out)) {
        # to a .part name first: an interrupted download must not be taken for the library next time
        Write-Host "  downloading $file"
        Invoke-WebRequest $url -OutFile "$out.part" -UseBasicParsing
        Move-Item -Force "$out.part" $out
    }
    return $out
}
function Get-AarClasses($url, $name) {
    $classes = Join-Path $libs "$name.jar"
    if (Test-Path $classes) { return $classes }
    $aar = Get-Dep $url "$name.aar"
    $zip = Join-Path $libs "$name.zip"; $dir = Join-Path $libs "$name-x"
    Copy-Item $aar $zip -Force
    Expand-Archive $zip -DestinationPath $dir -Force
    Copy-Item (Join-Path $dir 'classes.jar') $classes
    Remove-Item $zip; Remove-Item $dir -Recurse -Force
    return $classes
}
$webkit     = Get-AarClasses "$G/androidx/webkit/webkit/1.18.0/webkit-1.18.0.aar" 'webkit-1.18.0'
$core       = Get-AarClasses "$G/androidx/core/core/1.1.0/core-1.1.0.aar" 'core-1.1.0'
$zxing      = Get-Dep "$M/com/google/zxing/core/3.5.3/core-3.5.3.jar" 'zxing-core-3.5.3.jar'
$annotation = Get-Dep "$G/androidx/annotation/annotation-jvm/1.8.1/annotation-jvm-1.8.1.jar" 'annotation-1.8.1.jar'
$jspecify   = Get-Dep "$M/org/jspecify/jspecify/1.0.0/jspecify-1.0.0.jar" 'jspecify-1.0.0.jar'
$runtimeLibs = @($webkit, $core, $zxing)
if ($Bundle) {
    $bundletool = Get-ChildItem $libs -Filter 'bundletool-all-*.jar' | Sort-Object Name -Descending |
                  Select-Object -First 1 -ExpandProperty FullName
    if (-not $bundletool) {
        $bundletool = Get-Dep 'https://github.com/google/bundletool/releases/download/1.18.3/bundletool-all-1.18.3.jar' 'bundletool-all-1.18.3.jar'
    }
}

# ---- signing password ----------------------------------------------------------------
$ksPass = $env:ARCADETV_KEYSTORE_PASS
$passFile = Join-Path $root '.keystore-pass'
if (-not $ksPass -and (Test-Path $passFile)) { $ksPass = (Get-Content $passFile -Raw).Trim() }
if (-not $ksPass) { throw 'No keystore password: set ARCADETV_KEYSTORE_PASS or create .keystore-pass' }
# The signers read it from the environment, never the command line, and only while they run: .\build.ps1 runs in
# the caller's shell, and a password left there would reach every program started from it later.
$callerPass = $env:ARCADETV_KEYSTORE_PASS
function Invoke-Signer([scriptblock]$run) {
    $env:ARCADETV_KEYSTORE_PASS = $ksPass
    try { & $run } finally { $env:ARCADETV_KEYSTORE_PASS = $callerPass }
}

# ---- build -----------------------------------------------------------------------------
# Every step below checks its exit code. Windows PowerShell 5.1 turns a tool's stderr notes (javac's
# "deprecated API", d8's warnings) into errors when output is redirected, so don't let those stop the build.
$ErrorActionPreference = 'Continue'
Remove-Item $build -Recurse -Force -ErrorAction SilentlyContinue
# a file held open (OneDrive, a virus scan) leaves old classes behind, and they would be packed into the app
if (Test-Path "$build\obj") { throw "Couldn't empty $build (a file in it is in use?): close what holds it and build again." }
New-Item -ItemType Directory -Force "$build\gen", "$build\obj", "$build\dex" | Out-Null

Write-Host "`n[1/6] aapt2 compile"
& $aapt2 compile --dir "$app\res" -o "$build\res.zip"
if ($LASTEXITCODE) { throw 'aapt2 compile failed' }

Write-Host '[2/6] aapt2 link'
$manifest = "$app\AndroidManifest.xml"
if ($Store) {
    $text = [IO.File]::ReadAllText($manifest)
    $cut = [regex]::Replace($text, '(?m)^[ \t]*(<!--[^\r\n]*in-app updates[^\r\n]*-->\r?\n[ \t]*)?<uses-permission android:name="android\.permission\.REQUEST_INSTALL_PACKAGES" />\r?\n', '')
    if ($cut -eq $text -or $cut -match 'REQUEST_INSTALL_PACKAGES') { throw 'Store build: the install permission line was not found in the manifest as expected' }
    $manifest = "$build\AndroidManifest.xml"
    [IO.File]::WriteAllText($manifest, $cut)
    Write-Host '  store build: no install permission, no self-update'
}
# a bundle carries its resources and manifest as protobuf, not in the binary form an APK uses
$linked = if ($Bundle) { "$build\proto.apk" } else { "$build\unsigned.apk" }
$form = @(); if ($Bundle) { $form += '--proto-format' }
& $aapt2 link @form -o $linked -I $androidJar --manifest $manifest `
    -R "$build\res.zip" --java "$build\gen" -A "$app\assets" --auto-add-overlay
if ($LASTEXITCODE) { throw 'aapt2 link failed' }

Write-Host '[3/6] javac'
# argument file with forward slashes and quotes: the project path may contain spaces
$sources = Get-ChildItem "$app\java", "$build\gen" -Recurse -Filter *.java |
           ForEach-Object { '"' + ($_.FullName -replace '\\', '/') + '"' }
Set-Content -Path "$build\sources.txt" -Value $sources -Encoding ASCII
$cp = (@($androidJar, $annotation, $jspecify) + $runtimeLibs) -join ';'
& $javac --release 8 -nowarn -Xlint:-options -encoding UTF-8 -classpath $cp -d "$build\obj" "@$build\sources.txt"
if ($LASTEXITCODE) { throw 'javac failed' }

Write-Host '[4/6] d8'
# one jar of app classes keeps the d8 command line short
& $jar cf "$build\app-classes.jar" -C "$build\obj" .
if ($LASTEXITCODE) { throw 'packing the classes failed' }
& $d8 --release --min-api 24 --lib $androidJar --classpath $annotation --classpath $jspecify `
    --output "$build\dex" "$build\app-classes.jar" @runtimeLibs
if ($LASTEXITCODE) { throw 'd8 failed' }

Write-Host '[4b] native sound library (NDK)'
# app\jni\arcadeaudio.c: AAudio low-latency output for streams. Built for API 26 (AAudio's first
# release); on older Android the app can't load it and uses Java's AudioTrack instead. No NDK: skipped
# with a warning, and the app works the same way without it.
$ndk = Get-ChildItem "$sdk\ndk" -Directory -ErrorAction SilentlyContinue | Sort-Object { VersionOf $_.Name } -Descending |
       Select-Object -First 1 -ExpandProperty FullName
$nativeLibs = @()
if ($ndk) {
    $cc = "$ndk\toolchains\llvm\prebuilt\windows-x86_64\bin"
    $abis = [ordered]@{ 'armeabi-v7a' = 'armv7a-linux-androideabi26'; 'arm64-v8a' = 'aarch64-linux-android26';
                        'x86' = 'i686-linux-android26'; 'x86_64' = 'x86_64-linux-android26' }
    foreach ($abi in $abis.Keys) {
        $dir = "$build\native\lib\$abi"; New-Item -ItemType Directory -Force $dir | Out-Null
        & "$cc\$($abis[$abi])-clang.cmd" -shared -fPIC -O2 -Wall -Werror -std=c11 `
            '-Wl,-z,max-page-size=16384' -o "$dir\libarcadeaudio.so" "$app\jni\arcadeaudio.c" -laaudio -llog
        if ($LASTEXITCODE) { throw "native build failed ($abi)" }
        $nativeLibs += "lib/$abi/libarcadeaudio.so"
    }
    Write-Host "  NDK $(Split-Path $ndk -Leaf): $($abis.Keys -join ', ')"
} else {
    Write-Warning 'No Android NDK found (sdkmanager "ndk;30.0.16248370"): streams will use Java audio (higher delay).'
}

if ($Bundle) {
    Write-Host '[5/6] app bundle (bundletool)'
    # One module, "base": the linked output laid out the way a bundle wants it.
    $stage = "$build\staging"
    New-Item -ItemType Directory -Force "$stage\manifest", "$stage\dex" | Out-Null
    Copy-Item "$build\proto.apk" "$build\proto.zip"
    Expand-Archive "$build\proto.zip" "$build\extracted" -Force
    Move-Item "$build\extracted\AndroidManifest.xml" "$stage\manifest\AndroidManifest.xml"
    Move-Item "$build\extracted\resources.pb" "$stage\resources.pb"
    foreach ($d in 'res', 'assets') { if (Test-Path "$build\extracted\$d") { Move-Item "$build\extracted\$d" "$stage\$d" } }
    Copy-Item "$build\dex\classes*.dex" "$stage\dex"
    if ($nativeLibs) { Copy-Item "$build\native\lib" "$stage\lib" -Recurse }
    # jar, not Compress-Archive: bundletool wants forward slashes in the zip
    & $jar cMf "$build\base.zip" -C $stage .
    if ($LASTEXITCODE) { throw 'zipping the bundle module failed' }
    $out = Join-Path $root 'YosemiteArcade.aab'
    # bundletool squeezes everything unless told otherwise, and SoundPool can only open a sound that is stored
    # as it is (aapt2 does that for an APK by itself). Without this the app stops at its first screen.
    [IO.File]::WriteAllText("$build\bundle-config.json", '{"compression":{"uncompressedGlob":["res/raw/**"]}}')
    & $java -jar $bundletool build-bundle "--modules=$build\base.zip" "--output=$out" "--config=$build\bundle-config.json" --overwrite
    if ($LASTEXITCODE) { throw 'bundletool build-bundle failed' }
    & $java -jar $bundletool validate "--bundle=$out" | Out-Null
    if ($LASTEXITCODE) { throw 'bundletool validate failed' }

    Write-Host '[6/6] sign (jarsigner)'
    Invoke-Signer {
        & $jarsigner -keystore $ksPath -storepass:env ARCADETV_KEYSTORE_PASS -keypass:env ARCADETV_KEYSTORE_PASS `
            -digestalg SHA-256 -sigalg SHA256withRSA $out arcadetv | Out-Null
    }
    if ($LASTEXITCODE) { throw 'jarsigner failed' }
    # jarsigner -verify exits 0 on an unsigned file too: only "jar verified." says it is signed
    $verified = & $jarsigner -verify $out 2>&1 | ForEach-Object { "$_" }
    if ($LASTEXITCODE -or -not ($verified -match 'jar verified\.')) { throw "bundle verify failed: $($verified -join ' ')" }
    Write-Host "OK -> $out"
    return
}

Write-Host '[5/6] package + zipalign'
Push-Location "$build\dex"
& $jar uf "$build\unsigned.apk" (Get-ChildItem -Filter 'classes*.dex' | ForEach-Object Name)
Pop-Location
if ($LASTEXITCODE) { throw 'adding dex failed' }
if ($nativeLibs) {
    Push-Location "$build\native"
    & $jar uf "$build\unsigned.apk" @nativeLibs
    Pop-Location
    if ($LASTEXITCODE) { throw 'adding native libraries failed' }
}
& $zipalign -f -p 4 "$build\unsigned.apk" "$build\aligned.apk"
if ($LASTEXITCODE) { throw 'zipalign failed' }

Write-Host '[6/6] sign'
$out = Join-Path $root $(if ($Store) { 'YosemiteArcade-store.apk' } else { 'YosemiteArcade.apk' })
Invoke-Signer { & $apksigner sign --ks $ksPath --ks-pass env:ARCADETV_KEYSTORE_PASS --ks-key-alias arcadetv --out $out "$build\aligned.apk" }
if ($LASTEXITCODE) { throw 'apksigner failed' }
& $apksigner verify $out
if ($LASTEXITCODE) { throw 'apk verify failed' }
Write-Host "OK -> $out"
