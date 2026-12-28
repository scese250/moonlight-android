$ErrorActionPreference = "Stop"

$gcc = "I:\Tradu IA\Tools\mingw64\bin\gcc.exe"
$scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$src = Join-Path $scriptDir "artemis_watcher.c"
$docsDir = [Environment]::GetFolderPath('MyDocuments')
$out = Join-Path $docsDir "artemis_watcher.exe"

$specFile = Join-Path $env:TEMP "no_manifest.specs"
@"
*endfile:
%{!mdll:crtend.o%s}
"@ | Set-Content -Path $specFile -Encoding ASCII

& $gcc -O2 -Wall -mwindows "-specs=$specFile" $src -o $out -lws2_32 -lshell32 -luser32 -ladvapi32
if ($LASTEXITCODE -ne 0) {
    exit $LASTEXITCODE
}

Write-Host "Built: $out"
