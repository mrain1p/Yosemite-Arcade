# The library list (libs.txt) on Windows: which files the build uses, fetched and checked by SHA-256.
# Dot-sourced by tests\_env.ps1 (so by build.ps1 and every check). tests/libs.sh is the same for bash.
#   $l = Get-ArcadeLibs -Repo <checkout> -Dir <libs folder> [-Fetch] [-Bundle]
#   $l.App (packed into the app), $l.Compile (compiled against only), $l.Bundletool (with -Bundle)
# Throws with a plain reason when a file is missing (and not -Fetch) or is not the one listed.

function Read-LibList([string]$Repo) {
    $file = Join-Path $Repo 'libs.txt'
    if (-not (Test-Path $file)) { throw "No libs.txt in $Repo" }
    foreach ($line in [IO.File]::ReadAllLines($file)) {
        $t = $line.Trim()
        if (-not $t -or $t.StartsWith('#')) { continue }
        $p = @($t -split '\s+')
        if ($p.Count -lt 4) { throw "libs.txt: can't read the line '$t'" }
        [pscustomobject]@{ File = $p[0]; Use = $p[1]; Sha = $p[2].ToLower(); Url = $p[3] }
    }
}

function Get-FileSha256([string]$Path) { (Get-FileHash -Algorithm SHA256 -LiteralPath $Path -ErrorAction Stop).Hash.ToLower() }

# Every file the list names for this use is in $Dir (the bundle tool only when asked for).
function Test-LibsIn([string]$Repo, [string]$Dir, [switch]$Bundle) {
    if (-not $Dir -or -not (Test-Path $Dir)) { return $false }
    foreach ($e in Read-LibList $Repo) {
        if ($e.Use -eq 'bundle' -and -not $Bundle) { continue }
        if (-not (Test-Path (Join-Path $Dir $e.File))) { return $false }
    }
    return $true
}

function Save-ArcadeLib($e, [string]$Path) {
    New-Item -ItemType Directory -Force (Split-Path $Path) | Out-Null
    Write-Host "  downloading $($e.File)"
    [Net.ServicePointManager]::SecurityProtocol = [Net.ServicePointManager]::SecurityProtocol -bor [Net.SecurityProtocolType]::Tls12
    $ProgressPreference = 'SilentlyContinue' # (Windows PowerShell's progress bar slows a download many times over)
    # to a .part name first: an interrupted download must not be taken for the library next time
    $part = "$Path.part"
    Invoke-WebRequest $e.Url -OutFile $part -UseBasicParsing -ErrorAction Stop
    if ($e.Url -like '*.aar') {
        # an .aar is a zip; the build wants its classes.jar
        Add-Type -AssemblyName System.IO.Compression.FileSystem
        $zip = [IO.Compression.ZipFile]::OpenRead($part)
        try {
            $entry = $zip.GetEntry('classes.jar')
            if (-not $entry) { throw "$($e.Url) has no classes.jar" }
            [IO.Compression.ZipFileExtensions]::ExtractToFile($entry, "$Path.jar-part", $true)
        } finally { $zip.Dispose() }
        Remove-Item $part
        $part = "$Path.jar-part"
    }
    $sha = Get-FileSha256 $part
    if ($sha -ne $e.Sha) {
        Remove-Item $part
        throw "Downloaded $($e.File) is not the one listed in libs.txt (SHA-256 $sha, listed $($e.Sha)). Nothing was kept."
    }
    Move-Item -Force $part $Path
}

function Get-ArcadeLibs([string]$Repo, [string]$Dir, [switch]$Fetch, [switch]$Bundle) {
    $out = @{ App = @(); Compile = @(); Bundletool = $null }
    foreach ($e in Read-LibList $Repo) {
        if ($e.Use -eq 'bundle' -and -not $Bundle) { continue }
        $path = Join-Path $Dir $e.File
        if (-not (Test-Path $path)) {
            if (-not $Fetch) { throw "Library $($e.File) not found in $Dir (run build.ps1 once in the main checkout)" }
            Save-ArcadeLib $e $path
        }
        $sha = Get-FileSha256 $path
        if ($sha -ne $e.Sha) {
            throw "Library $path is not the one listed in libs.txt (SHA-256 $sha, listed $($e.Sha)). Delete it and build again."
        }
        switch ($e.Use) {
            'app' { $out.App += $path }
            'compile' { $out.Compile += $path }
            'bundle' { $out.Bundletool = $path }
            default { throw "libs.txt: unknown use '$($e.Use)' for $($e.File)" }
        }
    }
    return $out
}
