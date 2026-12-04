# Compile check only (aapt2 + javac), no APK, no signing. Safe in a git worktree: it never touches or makes a keystore.
#   powershell -ExecutionPolicy Bypass -File tests\check.ps1 [-Repo <checkout>]
# Prints CHECK OK, or CHECK FAILED with the compiler's errors, and sets the exit code.
param([string]$Repo = '')
$ErrorActionPreference = 'Continue'
try { . "$PSScriptRoot\_env.ps1" -Repo $Repo } catch { Write-Host "CHECK FAILED: $_"; exit 1 }
$out = Join-Path $env:TEMP ("arcadecheck-" + [guid]::NewGuid().ToString('N').Substring(0, 8))
New-Item -ItemType Directory -Force "$out\gen", "$out\obj" | Out-Null
try {
    & "$BuildTools\aapt2.exe" compile --dir "$App\res" -o "$out\res.zip"
    if ($LASTEXITCODE) { Write-Host 'CHECK FAILED: aapt2 compile'; exit 1 }
    & "$BuildTools\aapt2.exe" link -o "$out\u.apk" -I $AndroidJar --manifest "$App\AndroidManifest.xml" -R "$out\res.zip" --java "$out\gen" -A "$App\assets" --auto-add-overlay
    if ($LASTEXITCODE) { Write-Host 'CHECK FAILED: aapt2 link'; exit 1 }
    $src = Get-ChildItem "$App\java", "$out\gen" -Recurse -Filter *.java | ForEach-Object { '"' + ($_.FullName -replace '\\', '/') + '"' }
    [IO.File]::WriteAllLines("$out\src.txt", $src)
    $cp = (@($AndroidJar) + (Get-ChildItem $Libs -Filter *.jar | ForEach-Object { $_.FullName })) -join ';'
    & "$Jdk\bin\javac.exe" --release 8 -nowarn -Xlint:-options -encoding UTF-8 -classpath $cp -d "$out\obj" "@$out\src.txt" 2>&1 | ForEach-Object { "$_" }
    if ($LASTEXITCODE) { Write-Host 'CHECK FAILED: javac'; exit 1 }
    Write-Host 'CHECK OK'
} finally {
    Remove-Item -Recurse -Force $out -ErrorAction SilentlyContinue
}
