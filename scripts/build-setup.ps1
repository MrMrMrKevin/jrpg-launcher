# Builds dist\JRPG-Launcher-Setup.exe: one file with the launcher APK inside, plus the connect / install /
# debloat wizard. Uses the C# compiler that comes with Windows, so nothing extra is needed.
# Usage:  powershell -ExecutionPolicy Bypass -File .\scripts\build-setup.ps1 [-Apk path\to\app-release.apk]
param([string]$Apk = "$PSScriptRoot\..\app\build\outputs\apk\release\app-release.apk")
$ErrorActionPreference = "Stop"

$csc = "$env:WINDIR\Microsoft.NET\Framework64\v4.0.30319\csc.exe"
if (-not (Test-Path $csc)) { Write-Host "C# compiler not found at $csc"; exit 1 }
if (-not (Test-Path $Apk)) { Write-Host "APK not found: $Apk  (build it first: gradle assembleRelease)"; exit 1 }

$root = Resolve-Path "$PSScriptRoot\.."
$out = Join-Path $root "dist"
New-Item -ItemType Directory -Force $out | Out-Null
$exe = Join-Path $out "JRPG-Launcher-Setup.exe"
$fw = Split-Path $csc

& $csc /nologo /target:exe /optimize+ /out:$exe `
    /reference:"$fw\System.IO.Compression.dll" /reference:"$fw\System.IO.Compression.FileSystem.dll" `
    "/resource:$((Resolve-Path $Apk).Path),app-release.apk" `
    (Join-Path $root "tools\setup\Setup.cs")
if ($LASTEXITCODE -ne 0) { Write-Host "Build failed."; exit 1 }
Write-Host "Built $exe ($([math]::Round((Get-Item $exe).Length / 1MB, 1)) MB)"
