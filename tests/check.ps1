# Compile check only (aapt2 + javac), no APK, no signing. Safe in a git worktree: it never touches or makes a keystore.
#   powershell -ExecutionPolicy Bypass -File tests\check.ps1 [-Repo <checkout>]
# Uses the libraries of the main checkout (libs\ is git-ignored, so worktrees don't have it).
param([string]$Repo = (Split-Path $PSScriptRoot -Parent))
$ErrorActionPreference = 'Continue'
$main = 'C:\Users\mrain\OneDrive\Desktop\Projects\Yosemite Arcade'
$jdk = 'C:\Program Files\Eclipse Adoptium\jdk-17.0.19.10-hotspot'
$sdk = "$env:LOCALAPPDATA\Android\Sdk"
$bt = "$sdk\build-tools\35.0.0"
$androidJar = "$sdk\platforms\android-34\android.jar"
$app = "$Repo\app"
$out = Join-Path $env:TEMP ("arcadecheck-" + [guid]::NewGuid().ToString('N').Substring(0, 8))
New-Item -ItemType Directory -Force "$out\gen", "$out\obj" | Out-Null
& "$bt\aapt2.exe" compile --dir "$app\res" -o "$out\res.zip"
if ($LASTEXITCODE) { Write-Host 'CHECK FAILED: aapt2 compile'; exit 1 }
& "$bt\aapt2.exe" link -o "$out\u.apk" -I $androidJar --manifest "$app\AndroidManifest.xml" -R "$out\res.zip" --java "$out\gen" -A "$app\assets" --auto-add-overlay
if ($LASTEXITCODE) { Write-Host 'CHECK FAILED: aapt2 link'; exit 1 }
$src = Get-ChildItem "$app\java", "$out\gen" -Recurse -Filter *.java | ForEach-Object { '"' + ($_.FullName -replace '\\', '/') + '"' }
[IO.File]::WriteAllLines("$out\src.txt", $src)
$libs = Get-ChildItem "$main\libs" -Filter *.jar | ForEach-Object { $_.FullName }
$cp = (@($androidJar) + $libs) -join ';'
& "$jdk\bin\javac.exe" --release 8 -nowarn -Xlint:-options -encoding UTF-8 -classpath $cp -d "$out\obj" "@$out\src.txt" 2>&1 | ForEach-Object { "$_" }
$code = $LASTEXITCODE
Remove-Item -Recurse -Force $out -ErrorAction SilentlyContinue
if ($code) { Write-Host 'CHECK FAILED: javac'; exit 1 }
Write-Host 'CHECK OK'
