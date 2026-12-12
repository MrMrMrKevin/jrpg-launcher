# Puts the stock Google TV home screen back.
adb shell pm enable com.google.android.apps.tv.launcherx
adb shell pm enable com.google.android.tungsten.setupwraith
adb shell pm enable com.sony.dtv.launcherxcustomizer
adb shell settings delete secure screensaver_components
Write-Host "Stock home restored. Press Home on the remote. (The JRPG launcher stays installed; remove it with: adb uninstall dev.kevin.jrpglauncher)"
