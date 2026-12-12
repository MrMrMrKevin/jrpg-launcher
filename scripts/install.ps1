# Installs the JRPG launcher on the TV and makes it the home screen.
# Usage:  powershell -ExecutionPolicy Bypass -File .\install.ps1 -Apk .\app-release.apk
param([string]$Apk = ".\app-release.apk")
$pkg = "dev.kevin.jrpglauncher"

Write-Host "Installing $Apk ..."
adb install -r $Apk
if ($LASTEXITCODE -ne 0) { Write-Host "Install failed. Is the TV connected? (adb devices)"; exit 1 }

Write-Host "Allowing 'now playing' (media session access) ..."
adb shell cmd notification allow_listener "$pkg/$pkg.MediaListener"

Write-Host "Setting the pixel starfield screensaver ..."
adb shell settings put secure screensaver_components "$pkg/$pkg.StarDream"

Write-Host "Making it the home screen ..."
adb shell cmd package set-home-activity "$pkg/.MainActivity"
adb shell pm disable-user --user 0 com.google.android.apps.tv.launcherx
adb shell pm disable-user --user 0 com.google.android.tungsten.setupwraith
adb shell pm disable-user --user 0 com.sony.dtv.launcherxcustomizer

Write-Host "Done. Press Home on the remote. If asked, pick 'JRPG Launcher' and choose Always."
