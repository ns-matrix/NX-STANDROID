# NX StandBy (NX-STANDROID)

An iPhone-StandBy-style screen for Android, written in Kotlin and Jetpack Compose.

## Version 0.5 · Voice activation and split view

Enable **Listen for wake phrase while unlocked**, allow the microphone and set
a phrase of at least three letters. Default is **Hey Nova**. On Android 12+
with a working on-device recognition service and language pack, look for
**Wake ready**. Foreground listening uses repeated offline recognition sessions.
There may be gaps, system beeps and extra battery use. Locking the phone or
leaving StandBy stops wake listening. Anyone nearby can speak commands.
Only use this in a trusted setting. Speech after activation may be sent to
your configured assistant. Gemini Live streams session audio to Google.

- Say “Hey Nova, open messages”, “Hey Nova, next tab”, “Hey Nova, show my
  reminders” or “Hey Nova, go home”. The page dots also switch directly.
- Say “Hey Nova, send a message to Priya saying I will call at six”.
  The Full build needs an active reply-capable WhatsApp notification.
  Listen to the name and draft. Wait for **Listening…** and say **Confirm send**
  or **Cancel**. A missing or changed notification cancels voice approval.
- Say “Hey Nova, add a task to pack the order” with a tool-capable model.
  The assistant stays on the left of chats and the board.
- Say “Go live” for Gemini Live with your Gemini key. A reply draft ends Live
  for local voice review. Say “Go live” again to restart it.

## Version 0.4 · Hands-free mode

Enable **Hands-free head tilt** and camera access. This uses the front camera even
if eye following is off. Keep only one face in frame. On unlocked Home, look
straight ahead for half a second, tilt your head toward either shoulder by
about 25 degrees for one second, then straighten when the progress bar fills.
Wait at least 2.5 seconds before repeating the gesture.

- Default mode opens Android speech recognition. Configure an OpenAI-compatible
  model for questions and tasks. Voice answers play aloud through the selected
  route. Repeat the gesture during playback to stop it.
- Enable **Use Gemini Live for head tilt** for a continuing conversation. Configure
  a Gemini key and grant microphone access first. Repeat to end the session.
- Gestures cannot confirm a WhatsApp send. Android controls the recognition
  dialog and may need a tap for first-use permission or cancellation.
- A listening pulse, bouncing dots and moving speech bars reflect assistant
  activity. Finishing a task triggers a smile and a burst of stars.


## Version 0.3 · Assistant and board

Choose the **Full** APK for WhatsApp. Both builds support the board, Clock and face tracking.

1. In NX StandBy settings, enter an HTTPS OpenAI-compatible base URL such as
   `https://api.openai.com/v1`, the exact model ID and the provider key.
   Only leave the key empty for a keyless endpoint. Use a model that supports Chat
   Completions function calls. Grant reminder notifications.
2. Open StandBy and tap **Speak** for Android speech recognition, or type on
   **Messages**. **Live** uses a separate Gemini key for continuous audio.
   Speech recognition may use your phone's online speech provider. If screen
   pinning blocks the recognizer or Clock, turn off Stay in app.
3. Switch to **My board** to add notes, tasks and text widgets directly.
   Complete or reopen tasks there. The newest widget appears on unlocked Home.
   Remove a reminder to cancel it. Switch to **Widgets** for installed Android widgets.
4. Enable face following and camera permission. The eyes track a face on device,
   smile back, and return to idle when the face leaves. This does not identify people.

| Try saying | What to expect |
| --- | --- |
| Make a note that the demo starts at 3 | A note on My board |
| Add a task to print the report | A pending task |
| Mark the print report task complete | The assistant looks up its ID and marks it done |
| Pin a widget saying Focus until noon | A text card on Home |
| Remind me in 20 minutes to check the oven | A local notification, subject to Android delays |
| Set an alarm for 7 AM | Review the time in the system Clock |
| Start a 10 minute timer | A handoff to the system Clock |
| Show my alarms | Opens the system alarm list |

Reminders are inexact and restored after reboot. Use Clock for time-critical alarms.
Check the actual Clock screen and board before retrying a failed AI request.
A provider can fail after a tool has run. Task completion changes a checklist entry.

### WhatsApp voice workflow

With notification access enabled, receive a new WhatsApp or WhatsApp Business
notification. Unlock, then use **Speak** with these English phrases. They work
without an LLM key and use the recognized transcript directly.

- “Read WhatsApp from Priya” reads the latest matching notification aloud.
- “Reply to Priya saying I will call at six” opens a draft. “Reply to Priya”
  alone opens a second dictation prompt.
- Review the name and text, then tap **Send**, or tap **Voice confirm** and say
  “Send”. Anything else leaves the message unsent. You can also choose **Dictate**
  on a specific card or use **AI reply** for a suggested response.

Names refer to notification titles, including group chats. A reply to a group goes
to the group. Ambiguous names require choosing a card. Only active notifications
with a free-form reply action support replies. Dismissed or superseded notifications
expire. A successful handoff to WhatsApp does not confirm delivery.

The assistant can access notes, tasks and message text through tools. Use a trusted
provider. The board is stored locally in app-private storage. Notification previews
and spoken replies may be visible or audible to others.

## Features

- Opens when you connect a charger (optionally only when the phone is sideways)
- Opens manually from the app or a Quick Settings tile
- Shows over the lock screen with clock, date and slight burn-in shifting
- Hosts your Android widgets, one per swipeable page
- Reads WhatsApp messages aloud when Bluetooth audio is connected
- Voice chat with Gemini Live that can control the app
- Animated eyes that blink, react to sound and follow your face
- Switch between Home, Widgets, Web, Messages and My board; swipe up on Home to change colour
- AI reply drafts and typed commands through any OpenAI-compatible API
- Voice output to Auto, Bluetooth or the phone speaker
- Messages with voice reply in Android Auto
- Optional screen pinning to stay in the app

## Get the APK

Select the feature branch. Open **Actions > Build APK**, open the finished run and
download `nx-standby-debug-apk`. Unzip it and install `app-full-debug.apk` on your phone.

To build locally, open the folder in Android Studio, or run `./gradlew assembleFullDebug`
(needs JDK 17 and Android SDK 35).

GitHub builds reuse one cached debug key, so a newer build installs over the old one.
The cache expires if unused for a week; then uninstall the old app first.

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

## Android Auto

Turn on **Show messages in Android Auto** in the app and allow notifications. Because the
APK is sideloaded, also open Android Auto's settings, tap the version number several times,
then enable **Unknown sources** in its developer settings. Reply by voice, or say
"send it" to use the suggested reply. WhatsApp's own Android Auto notification still
appears, so you may see each message twice. The StandBy screen itself cannot run in
Android Auto.

## Privacy

- AI reply drafts send the sender name and message text to your AI provider. With Android
  Auto and an AI provider both set up, this happens for every incoming message.
- A Gemini voice session can ask for your recent messages.
- Camera frames are processed on the phone and are not stored or sent.
- The web panel runs that site's scripts inside the app.

- Widgets and the clock are visible on the lock screen.
- Read-aloud speaks message text over Bluetooth, including in a car or on a shared
  speaker. Use **Say only the sender's name** if that matters.
- While a Gemini session is open, microphone audio is sent to Google.
- The API key is stored in the app's private storage and is not backed up. It is meant
  for personal use. Do not ship an app to other people with a key inside it.

## Not included yet

- Unattended sending of AI drafts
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
