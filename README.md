# Pebble Launcher

A very light Android home screen in the Pebble OS style. It is plain Java with no libraries, no services, no network and no background work. The wallpaper is a still picture drawn once, so it costs nothing while idle.

**Status: not tested on a device.** It was written without an Android SDK, so it has never been compiled. It was checked for syntax errors, and its XML and build files were checked, but the first build may need a small fix. If the build fails, send the red error text to Claude and it will be fixed.

## What it does
- Home: greeting, big clock, date, and a dock of up to 6 apps.
- Swipe up, or tap the nine dots, for all apps with a search box. Press Enter in the search box to open the first match.
- Long-press an app (in the dock or the list) for: add or remove from dock, app info, uninstall.
- Long-press the wallpaper to change the skin: Night, Dusk, Day.
- The Home button always returns to the plain home screen. Back only closes the app list.

## Build the APK without installing anything (GitHub)
1. Make a free GitHub account and create a new empty repository (private is fine).
2. Unzip this project. In the repository choose **Add file, Upload files** and drag in everything.
   - Some computers hide the `.github` folder. If it doesn't upload, choose **Add file, Create new file**, type the name `.github/workflows/build.yml`, and paste the contents of that file.
3. Open the **Actions** tab, then **Build Pebble Launcher**. Wait about 5 minutes for a green tick.
4. Open that run. Under **Artifacts**, download `PebbleLauncher-apk`. Inside is `app-debug.apk`.

## Or build it with Android Studio
Open this folder in Android Studio, let it sync, then **Build, Build APK(s)**.

## Install on the tablet
Copy `app-debug.apk` to the tablet and open it (allow "install unknown apps" for your file manager when asked). Or from a computer: `adb install app-debug.apk`.

## Make it the home screen
Press the Home button and choose **Pebble**, then **Always**. Or go to Settings, Apps, Default apps, Home app.

## Keeping the tablet quick (SM-T295, 2 GB RAM)
- On LineageOS, skip the Google apps package if you don't need it. It is the biggest memory saver.
- Developer options: set Window animation scale, Transition animation scale and Animator duration scale to 0.5x (or off).
- This launcher's own animations follow those settings.
- Prefer lightweight apps (for example from F-Droid) and keep few apps running in the background.

## Installing LineageOS on the SM-T295 (check the XDA thread first)
LineageOS's own pages list the SM-T290 (`gtowifi`); an XDA thread covers the SM-T295 as well, but it is marked CLOSED and was not verified. Read it before flashing. The official steps for the T290 are:
1. Remove any Google account from the tablet first. Make sure OEM unlocking is on.
2. In Download mode (Vol Up + Vol Down while plugging in USB), flash `vbmeta.img` with samloader-rs: `samloader flash --partition VBMETA vbmeta.img`.
3. Flash Lineage Recovery: `samloader flash --partition RECOVERY recovery.img --no-reboot`, then boot straight into recovery (Vol Up + Power).
4. In recovery: Factory reset, then Apply update, then Apply from ADB. On the computer: `adb -d sideload lineage.zip`. Then reboot.

Guide: https://wiki.lineageos.org/devices/gtowifi/install/
Builds: https://download.lineageos.org/devices/gtowifi/builds
