# JRPG Launcher

A Final Fantasy-style pixel home screen for Android TV / Google TV. Built for a Sony Bravia 8
(Google TV, Android 12+), it should work on most Google TV / Android TV sets and boxes.

Navy menu windows, pixel fonts, a bobbing hand cursor, and a status screen for every app.

## Features
- **Big app list** with pages (◂▸): ★ FAV, APPS, INPUTS (HDMI ports), SYSTEM
- **Hold OK** on an app: ★ Favorite, Rename, Set series name, Move, Hide
- **JRPG name-entry screen** for renaming apps, inputs and SYSTEM rows
- **Status window**: 8-bit app icon, what you last watched and where you left off (HP-style bar),
  "N min ago", ♛ Most played; top artists for music apps
- **Clock window**: time, weather, sunrise/sunset (no account needed), now playing with album art
- **System window**: Wi-Fi / Ethernet and audio output with volume
- **Quest log**: your next events from any calendar link (Google Calendar etc.)
- **HDMI inputs** with pickable icons (PC, game console, TV box, disc player)
- **Screensaver**: photo slideshow from your own pictures, or a pixel starfield
- **Home** always brings you back to ★ FAV; **BACK** does too

## Easy install: one program (Windows)
1. On this repo's page open **Actions > Build APK**, click the newest green run, and download
   **JRPG-Launcher-Setup** under Artifacts. Unzip it.
2. On the TV: **Settings > System > About**, press **OK 7 times** on **Android TV OS build**. Then
   **Settings > System > Developer options**: turn on **USB debugging** and **Wireless debugging**.
3. Run **JRPG-Launcher-Setup.exe** (if Windows SmartScreen warns, **More info > Run anyway**).
   It downloads adb if you don't have it, walks you through pairing with the TV, and gives you a menu:

       1  Install the JRPG Launcher and make it the home screen
       2  Debloat (turn off preinstalled extras)
       3  Both (recommended)
       4  Put the normal Google TV home screen back
       5  Undo debloat

   Debloat shows the list and asks before changing anything; nothing is deleted.

To build the setup program yourself: `.\scripts\build-setup.ps1` (uses the C# compiler built into
Windows; puts it in `dist\`).

The rest of this section does the same thing by hand, step by step.

## Put it on your own TV (Windows, step by step)

You need a Windows PC on the same Wi-Fi/network as the TV. Nothing is rooted or permanently changed:
`restore.ps1` puts the normal home screen back.

### 1. Turn on developer options on the TV
1. On the TV: **Settings > System > About**.
2. Scroll to **Android TV OS build** and press **OK 7 times**, until it says you're a developer.

### 2. Turn on wireless debugging
1. **Settings > System > Developer options**.
2. Turn on **USB debugging** (some TVs need this first), then **Wireless debugging**.
3. Open **Wireless debugging > Pair device with pairing code**. Leave this screen open:
   it shows a **pairing code** and an **IP address & port**.

### 3. Install adb on the PC
Open **PowerShell** and run:

    winget install Google.PlatformTools

Close and reopen PowerShell, then check it works: `adb version`

### 4. Pair and connect
Using the numbers on the TV's pairing screen (example values):

    adb pair 192.168.0.50:37123          # the "IP address & port" from the pairing screen, then type the code
    adb connect 192.168.0.50:41111       # the IP & port shown on the main Wireless debugging screen
    adb devices                          # should list the TV as "device"

If the TV asks "Allow debugging?", pick **Always allow** and **OK**.

> Wireless debugging turns itself off after the TV restarts. If a script says it can't reach the TV,
> repeat step 4 (`adb connect …`).

### 5. Get the app (APK)
Pick one:
- **From GitHub (no tools needed):** on this repo's page open **Actions > Build APK**, click the newest
  green run, and download **jrpg-launcher-apk** under Artifacts. Unzip it: you get `app-release.apk`.
  (If you forked the repo, the action builds your fork automatically on every push.)
- **Build it yourself:** open this folder in Android Studio, then **Build > Build APK(s)**, or run
  `gradle assembleRelease`. The APK is in `app\build\outputs\apk\release\`.

### 6. Install it and make it the home screen
Download this repo (green **Code** button > **Download ZIP**, then unzip), open PowerShell in that folder:

    powershell -ExecutionPolicy Bypass -File .\scripts\install.ps1 -Apk C:\path\to\app-release.apk

This installs the app, gives it the permissions it needs (now playing, play history, photos), sets
the screensaver, and makes it the home screen. Press **Home** on the remote. If the TV asks which
home app to use, pick **JRPG Launcher** and **Always**.

### 7. Make it yours (optional)
    # Boot title card text (no apostrophes)
    .\scripts\configure.ps1 -Title "LIVING ROOM" -Subtitle "Our TV"
    # Weather location (otherwise it's guessed from your internet connection)
    .\scripts\configure.ps1 -Place "Austin" -Lat 30.27 -Lon -97.74
    # Quest log: Google Calendar > Settings > your calendar > Integrate calendar >
    # copy "Secret address in iCal format"
    .\scripts\configure.ps1 -Ical "https://calendar.google.com/calendar/ical/.../basic.ics"
    # Photo screensaver: copies .jpg/.jpeg/.png to the TV (add -Clear to replace the old ones)
    .\scripts\push-photos.ps1 -Folder C:\Photos\TV

Then on the TV: pick favorites (hold OK > ★ Favorite), set HDMI icons (INPUTS page > hold OK > Icon),
and choose Photos or Starfield on the SYSTEM page.

### 8. Debloat (optional)
Turns off preinstalled extras (Sony promotions, demo modes, Play Movies, YouTube Music, Play Games,
Google's screensaver, recommendation feeds…). Nothing is deleted; it shows the list and asks first.

    .\scripts\debloat.ps1               # review the list, then y to continue
    .\scripts\debloat.ps1 -Assistant    # also turn off Google Assistant (voice button stops working)
    .\scripts\debloat.ps1 -Restore      # turn everything back on

Streaming apps are never touched. Hide them in the launcher (hold OK > Hide) or uninstall them in
the TV's Settings > Apps.

### Undo everything
    .\scripts\restore.ps1               # normal Google TV home screen back
    .\scripts\debloat.ps1 -Restore      # if you debloated
    adb uninstall dev.kevin.jrpglauncher

## Remote controls
| Button | Does |
|---|---|
| ▲ ▼ | Choose a row |
| ◂ ▸ | Change page (★ FAV, APPS, INPUTS, SYSTEM) |
| OK | Open the app, switch input, or use the SYSTEM row |
| Hold OK | Options: Favorite, Rename, Set series name, Move, Hide (inputs: Rename, Icon) |
| BACK | Jump to ★ FAV; closes menus; deletes a letter on the name screen |
| HOME | Jump to ★ FAV |
| MENU / SEARCH (name screen) | Type with the TV's keyboard instead |

## Troubleshooting
- **"Couldn't reach the TV"**: run `adb devices`. If the list is empty, redo step 4.
- **Pressing Home opens the old home screen**: run `install.ps1` again, or pick JRPG Launcher when asked.
- **No "now playing" / last played**: `install.ps1` grants this; run it again after reinstalling.
- **Last played shows only an episode title**: some apps (e.g. Crunchyroll) share nothing else.
  Hold OK on the app > **Set series name**.
- **Photo screensaver shows stars**: there are no photos yet (step 7), or run `install.ps1` again
  for the photo permission.
- **Debug**: set `DEBUG = true` in `Watch.kt`, rebuild, then `adb logcat -s JRPG` to see exactly what
  each app shares about what's playing.

## Versions
- **v0.3**: last played from media sessions (title, subtitle or your series name, S1 · E3, left-off bar,
  "Paused at" for live streams), album art in now playing, 8-bit icons in the status window,
  pixel icons for SYSTEM rows and HDMI inputs, top artists for music apps, Home goes to ★ FAV,
  debloat script, configurable boot title
- **v0.2**: big list with pages, favorites, rename screen, SYSTEM page, HDMI inputs, photo screensaver
- **v0.1**: boot title card, app wheel, weather, now playing, system window, quest log, starfield
