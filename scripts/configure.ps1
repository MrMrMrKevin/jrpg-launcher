# Sends your calendar link and/or home location to the launcher on the TV.
# Usage examples:
#   .\configure.ps1 -Ical "https://calendar.google.com/calendar/ical/.../basic.ics"
#   .\configure.ps1 -Place "Austin" -Lat 30.27 -Lon -97.74
#   .\configure.ps1 -Ical ""            # unlink the calendar
#   .\configure.ps1 -Title "GAME ROOM" -Subtitle "The Big Screen"   # boot title card (no apostrophes)
# Without -Lat/-Lon the launcher guesses your location from your internet connection.
param([string]$Ical, [string]$Place, [string]$Lat, [string]$Lon, [string]$Title, [string]$Subtitle)
$pkg = "dev.kevin.jrpglauncher"

$extras = @()
foreach ($k in "Ical", "Place", "Lat", "Lon", "Title", "Subtitle") {
    if ($PSBoundParameters.ContainsKey($k)) {
        $v = $PSBoundParameters[$k] -replace "'", ""
        $extras += "--es", $k.ToLower(), "'$v'"
    }
}
if ($extras.Count -eq 0) { Write-Host "Nothing to send. See the usage at the top of this script."; exit 1 }

adb shell am start -n "$pkg/.MainActivity" @extras
if ($LASTEXITCODE -ne 0) { Write-Host "Failed. Is the TV connected? (adb devices)"; exit 1 }
Write-Host "Sent. The launcher refreshes weather and calendar right away."
