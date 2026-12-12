# JRPG Launcher

A Final Fantasy-style pixel home screen for Android TV / Google TV (built for a Sony Bravia 8).

## What's new in v0.3
- "Last played" in the status window for each app, remembered from media sessions in the background
  (Google TV's Continue Watching isn't readable by other apps): title, subtitle or your own series
  name, S1 · E3 when the title has it, a "Left off" bar (or "Paused at" for live streams), "N min ago"
- Saved artwork, drawn pixelated, as the status thumbnail and beside the now-playing title
- Now-playing bar uses the app's accent color when it sends one
- Hold OK on a video app > Set series name (for apps like Crunchyroll that only send the episode title)
- Music apps show your top artists instead (the song is already in the clock window)
- Debug: set `DEBUG = true` in Watch.kt to dump every media session to Logcat (`adb logcat -s JRPG`)

## What's new in v0.2
- The wheel is now a big list: 6 rows at a time, a color square per app, ▲ / ▼ N MORE when there's more
- Pages with ◂▸: ★ FAV, APPS (favorites pinned on top), INPUTS (HDMI ports), SYSTEM
- SYSTEM page replaces the old quick-settings popup: window color, screensaver mode and preview,
  show hidden apps, sound / network / TV settings
- BACK jumps to ★ FAV, first row
- Hold OK on an app: ★ Favorite, Rename, Move, Hide. Hold OK on an input: Rename
- JRPG name-entry screen (MENU or SEARCH opens the TV keyboard instead). Empty name = real name
- Status window: thumbnail placeholder, class (Video/Music/Game/Other), play time and last played
  (from Android usage stats, however the app was opened), ♛ Most played
- CONTINUE: last episode / video / song each app played (show, season, episode, title) and a
  "Left off" HP bar. Recorded from media sessions while you watch; apps that don't publish a title
  (e.g. Twitch right now) can't show anything
- Photo screensaver: shuffled slideshow from `/sdcard/Pictures/Screensaver` with fades and Ken Burns
  pan/zoom, small clock window; falls back to the starfield when there are no photos

## Photo screensaver
    powershell -ExecutionPolicy Bypass -File .\scripts\push-photos.ps1 -Folder C:\Photos\TV          # add photos
    powershell -ExecutionPolicy Bypass -File .\scripts\push-photos.ps1 -Folder C:\Photos\TV -Clear   # replace them

Then pick Screensaver ◂ Photos ▸ on the SYSTEM page ("Screensaver now" previews it).

## Also in v0.1
- Boot title card, clock + weather + sunrise/sunset, now playing, System window (network + audio),
  quest log from any iCal link, window transitions, pixel starfield screensaver

## Build
**GitHub (no installs):** push this folder to a GitHub repo. The "Build APK" action runs automatically;
download `jrpg-launcher-apk` from the run's Artifacts.

**Android Studio:** File > Open this folder, then Build > Build APK(s).

## Install
With the TV connected (`adb devices` shows `device`):

    powershell -ExecutionPolicy Bypass -File .\scripts\install.ps1 -Apk .\app-release.apk

Undo: `.\scripts\restore.ps1`

## Calendar and location
In Google Calendar on a computer: Settings > your calendar > Integrate calendar > copy **Secret address in iCal format**. Then:

    .\scripts\configure.ps1 -Ical "https://calendar.google.com/calendar/ical/.../basic.ics"
    .\scripts\configure.ps1 -Place "San Diego" -Lat 32.72 -Lon -117.16   # optional, overrides the auto location
