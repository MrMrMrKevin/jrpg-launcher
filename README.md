# JRPG Launcher

A Final Fantasy-style pixel home screen for Android TV / Google TV (built for a Sony Bravia 8).

## What's in v0.1
- Boot title card ("LIVING ROOM"), skip with OK
- App wheel in pixel font, each app in its own color, bobbing hand cursor
- Hold OK on an app: Move / Hide
- Clock + date, weather and sunrise/sunset (Open-Meteo, no key; edit LAT/LON/PLACE in `Info.kt`)
- Now playing with progress bar, or "All is quiet…" when nothing plays
- Status window: selected app, times opened, last opened
- System window: Wi-Fi strength, audio output (volume bar when on TV speakers)
- Quest log with rotating tips (calendar not linked yet)
- BACK = quick settings: window color (Navy/Crimson/Forest/Black), show hidden apps, TV settings
- Screensaver: pixel starfield with big clock

## Build
**GitHub (no installs):** push this folder to a GitHub repo. The "Build APK" action runs automatically;
download `jrpg-launcher-apk` from the run's Artifacts.

**Android Studio:** File > Open this folder, then Build > Build APK(s).

## Install
With the TV connected (`adb devices` shows `device`):

    powershell -ExecutionPolicy Bypass -File .\scripts\install.ps1 -Apk .\app-release.apk

Undo: `.\scripts\restore.ps1`
