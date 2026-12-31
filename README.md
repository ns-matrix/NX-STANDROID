# NX StandBy (NX-STANDROID)

An iPhone-StandBy-style screen for Android, written in Kotlin and Jetpack Compose.

## Features

- Opens when you connect a charger (optionally only when the phone is sideways)
- Opens manually from the app or a Quick Settings tile
- Shows over the lock screen with clock, date and slight burn-in shifting
- Hosts your Android widgets, one per swipeable page
- Reads WhatsApp messages aloud when Bluetooth audio is connected
- Voice chat with Gemini Live, with an animated "AI eye" that reacts to sound

## Get the APK

Push this project to GitHub. Open **Actions > Build APK**, open the finished run and
download `nx-standby-debug-apk`. Unzip it and install `app-full-debug.apk` on your phone.

To build locally, open the folder in Android Studio, or run `./gradlew assembleFullDebug`
(needs JDK 17 and Android SDK 35).

Each GitHub build is signed with a new debug key. To install a newer build, uninstall
the old one first, or build on your own computer, where the key stays the same.

## If the app will not install

Google Play Protect can block a sideloaded APK that declares notification access.

- `nx-standby-lite-apk` has no WhatsApp read-aloud and no notification access.
- To keep read-aloud, install the full APK from a computer with USB debugging on:
  `adb install -r app-full-debug.apk`

## First-time setup on the phone

1. Open NX StandBy.
2. Turn on **Open when charger is connected** and grant **Display over other apps**.
3. For read-aloud, turn it on and grant **Notification access**. If Android says the
   setting is restricted (common for installed APKs on Android 13+), go to
   Settings > Apps > NX StandBy, open the three-dot menu, choose
   **Allow restricted settings**, then try again.
4. For Gemini, paste an API key from https://aistudio.google.com and grant the microphone.
5. To add the tile, edit Quick Settings and drag in **NX StandBy**.

Some phones (Xiaomi, Oppo, Vivo, Realme, OnePlus) stop background services. If
auto-open stops working, set the app's battery use to unrestricted and allow autostart.

## Privacy

- Widgets and the clock are visible on the lock screen.
- Read-aloud speaks message text over Bluetooth, including in a car or on a shared
  speaker. Use **Say only the sender's name** if that matters.
- While a Gemini session is open, microphone audio is sent to Google.
- The API key is stored in the app's private storage and is not backed up. It is meant
  for personal use. Do not ship an app to other people with a key inside it.

## Not included yet

- Drag-and-drop widget grid and saved layouts
- Talking over Gemini while it is speaking (tap Stop to end the session)

## Layout

```
app/src/main/java/com/nxmatrix/standby/
  MainActivity.kt        setup and permissions
  StandByActivity.kt     StandBy screen, widgets, live session
  Settings.kt            saved preferences
  StandByTileService.kt  Quick Settings tile
  charging/              charger watch service and boot receiver
  live/                  Gemini Live WebSocket and audio
  readaloud/             WhatsApp notification reader
  logic/                 pure rules, unit tested
  ui/                    Compose screens
```
