# Installs the JRPG launcher on the TV and makes it the home screen.
# Usage:  powershell -ExecutionPolicy Bypass -File .\install.ps1 -Apk .\app-release.apk
param([string]$Apk = ".\app-release.apk")
$pkg = "dev.kevin.jrpglauncher"

Write-Host "Installing $Apk ..."
adb install -r $Apk
if ($LASTEXITCODE -ne 0) { Write-Host "Install failed. Is the TV connected? (adb devices)"; exit 1 }

Write-Host "Allowing 'now playing' (media session access) ..."
adb shell cmd notification allow_listener "$pkg/$pkg.MediaListener"

Write-Host "Allowing play history (usage access) ..."
adb shell appops set $pkg GET_USAGE_STATS allow

Write-Host "Allowing the photo screensaver to read /sdcard/Pictures/Screensaver ..."
# Android 13+ uses READ_MEDIA_IMAGES, older uses READ_EXTERNAL_STORAGE; the one that doesn't apply just fails quietly.
adb shell pm grant $pkg android.permission.READ_MEDIA_IMAGES 2>$null
adb shell pm grant $pkg android.permission.READ_EXTERNAL_STORAGE 2>$null

Write-Host "Setting the screensaver (photos or starfield, pick on the SYSTEM page) ..."
adb shell settings put secure screensaver_components "$pkg/$pkg.StarDream"

Write-Host "Making it the home screen ..."
adb shell cmd package set-home-activity "$pkg/.MainActivity"
adb shell pm disable-user --user 0 com.google.android.apps.tv.launcherx
adb shell pm disable-user --user 0 com.google.android.tungsten.setupwraith
adb shell pm disable-user --user 0 com.sony.dtv.launcherxcustomizer

Write-Host "Done. Press Home on the remote. If asked, pick 'JRPG Launcher' and choose Always."
