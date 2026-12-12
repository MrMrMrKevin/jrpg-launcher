# Copies photos to the TV for the photo screensaver (/sdcard/Pictures/Screensaver).
# Usage:  powershell -ExecutionPolicy Bypass -File .\push-photos.ps1 -Folder C:\Photos\TV [-Clear]
#   -Clear  deletes the photos already on the TV first.
param(
    [Parameter(Mandatory = $true)][string]$Folder,
    [switch]$Clear
)
$remote = "/sdcard/Pictures/Screensaver"

if (-not (Test-Path -LiteralPath $Folder -PathType Container)) { Write-Host "Folder not found: $Folder"; exit 1 }
$files = Get-ChildItem -LiteralPath $Folder -File | Where-Object { @(".jpg", ".jpeg", ".png") -contains $_.Extension.ToLower() }
if ($files.Count -eq 0) { Write-Host "No .jpg, .jpeg or .png files in $Folder"; exit 1 }

adb shell mkdir -p $remote
if ($LASTEXITCODE -ne 0) { Write-Host "Couldn't reach the TV. Is it connected? (adb devices)"; exit 1 }

if ($Clear) {
    Write-Host "Deleting the old photos on the TV ..."
    adb shell "rm -f $remote/*"
}

$i = 0
foreach ($f in $files) {
    $i++
    Write-Host "[$i/$($files.Count)] $($f.Name)"
    adb push $f.FullName "$remote/" | Out-Null
    if ($LASTEXITCODE -ne 0) { Write-Host "  push failed"; continue }
    # Let the media store know about the new file (harmless if it's ignored).
    $uri = "file://$remote/" + [uri]::EscapeDataString($f.Name)
    adb shell "am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d '$uri'" | Out-Null
}
Write-Host "Done: $i photo(s) in $remote. Pick 'Screensaver: Photos' on the launcher's SYSTEM page."
