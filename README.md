# Sparky Island

Sparky Island is a personal Android "dynamic island" companion. A pure OLED-black pill morphs around the front camera, absorbing the punch-hole cutout, with Sparky, a glowing-haired wizard robot, in a circular emblem by default. Downloaders can replace Sparky with their own Muse avatar image in settings. When something needs attention, the same island springs open into a popup card showing the useful part of a notification, with quick actions and an integrated voice or typed reply dock. The companion app uses an obsidian glass design with progressive setup, privacy chips and quick customization.

It is built for people who want notifications to be glanceable and actionable without opening the source app, while keeping notification text on the phone. There is no account, no analytics, no advertising and no internet permission.

> Project status: early, actively tested on a real foldable phone. It is not on the Play Store. Expect rough edges, especially around manufacturer battery restrictions and notifications that contain very little text.

## Screenshots

The images below are labelled mock renders of the current interface, not device screenshots. They show the intended layout for the collapsed pill, expanded popup, voice reply, companion setup, app exclusion and avatar picker screens. The purple wizard in some mocks is a placeholder for a downloader's own chosen avatar.

![Sparky Island overview mock](docs/screenshots/overview-mock.png)

| Popup, portrait | Popup, landscape / foldable open |
| --- | --- |
| ![Popup portrait mock](docs/screenshots/popup-portrait-mock.png) | ![Popup landscape mock](docs/screenshots/popup-landscape-mock.png) |

| Reply panel | Companion setup |
| --- | --- |
| ![Reply panel mock](docs/screenshots/reply-panel-mock.png) | ![Companion setup mock](docs/screenshots/companion-setup-mock.png) |

| App exclusion | Avatar picker |
| --- | --- |
| --- | --- |
| ![App exclusion mock](docs/screenshots/app-exclusion-mock.png) | ![Avatar picker mock](docs/screenshots/avatar-picker-mock.png) |

## What it does

- Shows a pure black morphing pill around the camera: circular avatar left (Sparky by default, or your own chosen image), headline immediately beside it (long titles ellipsize inside the pill, never clipped by the chip), amber time chip on the right, equalizer for music and a breathing dot when idle.
- Expanded reminder matches the flagship example: large circular emblem, source and amber time pill, Open and close buttons in the header, equal-width Done and Snooze pills, and a reply dock with keyboard icon left and microphone right.
- The same notification never pops up repeatedly: identical re-posts are de-duplicated by key, post time and content, dismissed and snoozed cards stay hidden, and the test reminder is single-shot.
- Voice reply shows a seven-bar waveform, Listening state, Re-speak, transcript card and Edit Text.
- Companion app has a master toggle, progressive permission setup that collapses when complete, privacy chips and Quick Customization toggles for camera wrapping and music visualizer. Notifications arrive as a pill and do not auto-expand; tap the pill once to expand immediately (pressed feedback, whole-pill touch ring, no double-tap wait), and the popup stays open until you tap Done, Snooze, X, Open, reply or collapse. There is no auto-collapse timer. Generic Muse working/thinking/processing status notifications are ignored as transient status and never become popup cards.
- Tap the pill once to expand into a popup card for reminders and notifications; it does not auto-expand on arrival. A second quick tap triggers the remapped double-tap reply action, long-press fires while held, swipe away snoozes from the pill, and drag-to-position works only in calibration mode. Settings debug includes a Test Expand button and last pill tap decision.
- Puts useful content first: sender, conversation, headline and message body where the notification provides them.
- Classifies common notification types, including messages, reminders, calls, timers, music, navigation, downloads, deliveries, rides, scores and workouts.
- Offers source-app actions where Android exposes them.
- Supports direct reply where the source app provides Android RemoteInput.
- Provides voice reply using Android speech recognition and typed reply inside the overlay, so replying can start over another app.
- Lets you exclude noisy apps easily, either from the popup or from the Apps settings list.
- Includes quick alerts for events such as charging, headphones or Bluetooth audio, Wi-Fi changes and airplane mode.
- Rotates a bold accent colour weekly from Monday, with a manual override in settings. The avatar itself is not recoloured; the weekly colour drives the glow and ring around either avatar.
- **Avatar picker:** everyone gets Sparky by default. In **Settings, Avatar, Choose avatar image**, each downloader can pick their own Muse avatar image or screenshot instead. Android's photo picker shares only the one selected image, so no photo-library permission is needed. The image is centre-cropped to a circle, downscaled, and copied into private app storage on that phone only. **Reset to Sparky** removes the custom copy and restores the default. There is no public Muse avatar API and the app has no internet permission, so another person's avatar cannot be fetched automatically; choosing an image is the private on-device route.
- Includes a "Last notification debug" view to show exactly which fields a notification supplied when its text cannot be extracted.

## How to use

1. Install the APK, or build it from source using the instructions below.
2. Open Sparky Island.
3. Grant the permissions shown in setup:
   - overlay permission, so the pill and popup can draw over other apps;
   - notification access, so Sparky Island can read notification titles, text and actions;
   - notification permission, so Android can show the required foreground-service status notification;
   - microphone permission, only if you want voice reply.
4. Turn on the master toggle in the hero card. Setup shows how many of the four permissions are ready and collapses when all are active.
5. Leave the app. The pill should remain around the camera area.
6. Tap the pill to expand the current card. Tap the close button or pill again to shrink it. Done dismisses the card for good; Snooze hides it for 10 minutes.
7. Use the reply dock on the card: **Reply to Muse...** or the keyboard icon for typing, microphone on the right for voice. Gestures below also work.
8. If an app is too noisy, long-press the popup header, or open settings and use the Apps list.
9. Avatar (optional): open **Avatar**, tap **Choose avatar image**, and pick your Muse avatar image or screenshot with the face in the middle. It appears in the pill, popup and settings. Tap **Reset to Sparky** to go back to the default.
10. Position: settings saves front screen and inner screen positions separately (portrait and landscape too). Use the wider left/right slider, or tap **Drag pill to position**, drag the card so the pill centre sits on the camera hole, then Save. Reset clears that screen only.

### Gestures

- **Tap pill:** expand or collapse.
- **Long-press pill:** start voice reply. This can be remapped in settings.
- **Double-tap pill:** open typed reply. This can also be remapped.
- **Swipe card away:** snooze or dismiss the current card, depending on its type.
- **Long-press source chip:** exclude that app, with Undo.

Explicit buttons are provided as well, because gestures alone are easy to forget and hard to discover.

## Reply behaviour

Sparky Island is deliberately honest about whether a reply has been sent.

- If the source app supports Android RemoteInput, the button says **Send reply** and the reply is sent directly through that app's notification action.
- Some apps do not provide a public send API or intent. In that case Sparky Island can open the app with text prepared, but the button says **Open Muse to send** for Muse notifications and the app states that the reply is not sent yet. You still press send in the source app.
- Copying text to the clipboard is only an explicit last resort. It is never presented as a sent reply.
- Sparky Island does not use Accessibility to type into other apps, impersonate another app, or inject messages through unofficial routes.

## Notification content and debug view

Android notifications vary a lot. Some contain a sender and full message. Others contain only an app name, a count such as "1 new message", or a group summary.

Sparky Island checks the standard title, big title, text, big text, sub-text, summary, info text, conversation title, text lines, ticker, MessagingStyle messages, historic messages, sender fields, public-version fields and common text-like custom extras. Generic app names and message counts do not beat real message text found in another field. Group summaries are ignored when a child notification from the same app is available.

If a notification genuinely contains no message text, the card says so instead of inventing content.

For troubleshooting, settings includes **Last notification debug**. It shows the package, decision, extracted headline and body, category, template, flags, actions and truncated notification extras. Sensitive-looking keys are redacted. Debug data is kept in memory only and is never sent by the app, but it may contain message text, so check it before sharing a screenshot or copied debug report.

## Excluding apps

Open settings and scroll to **Apps**:

- search by app name or package;
- use **Exclude** or **Show** beside each app;
- see how many apps are excluded;
- use **Show all** or **Reset** to clear exclusions;
- use presets to exclude system or status notifications, exclude music, or allow only messages and reminders.

You can also exclude the current app by long-pressing the popup header. An Undo option appears immediately.

Excluded apps do not produce a pill, popup or quick reply. They still appear in the debug view with an excluded decision, which helps confirm the rule worked.

The Apps list shows apps seen in notifications first, then launchable apps through Android package visibility queries. It does not request broad `QUERY_ALL_PACKAGES` access.

## Permissions and why they are needed

| Permission | Why |
| --- | --- |
| Display over other apps | Draws the pill, popup and reply panel over other apps. |
| Notification access | Reads notification content and actions so cards can show sender, message and reply options. |
| Post notifications | Shows Android's required foreground-service status notification. |
| Foreground service | Keeps the user-requested overlay alive while it is enabled. |
| Microphone foreground service | Used only while listening for a voice reply. |
| Record audio | Needed for voice reply speech recognition. |
| Vibrate | Optional haptic feedback for alerts and interactions. |
| Receive boot completed | Restarts the island after reboot if it was enabled and overlay permission is still granted. |
| Network and Wi-Fi state | Detects connectivity quick alerts. This is not internet access. |
| Bluetooth connect | Detects Bluetooth audio quick alerts. |

There is deliberately **no `INTERNET` permission**, **no Accessibility service**, and **no photo/media library permission**. The avatar picker uses the system photo picker (or document picker on older Android), which grants access to the single image the user selects and nothing else.

## Privacy, security and battery

- No account.
- No analytics, advertising or tracking.
- No internet permission, so the app itself cannot upload notification text.
- Notification text is held in memory only, limited to recent items, and cleared when the island stops.
- App exclusions and settings are stored locally on the phone.
- A chosen custom avatar is stored as a private, centre-cropped copy in app storage on the phone. It is never uploaded, and Reset to Sparky deletes it. A corrupt or unsupported image falls back to Sparky instead of showing a blank circle.
- Debug information stays in memory and is only shared if you copy or screenshot it yourself.
- Event-driven design: no polling, no wake locks and no GPS.
- Animation is limited to the 460ms island morph and short state transitions. Breathing dot, music equalizer and listening waveform run only while visible and active, and stop when the screen is off.
- A foreground service is required by Android for a persistent user-requested overlay. Its status notification is visible rather than hidden.

Battery impact should mainly come from the foreground service and overlay being present. Actual impact depends on the phone, Android version and manufacturer battery management.

## Limitations

- Not available on the Play Store.
- Some manufacturers, including Samsung devices with aggressive battery management, may stop the overlay or notification listener until the app is exempted from battery optimisation.
- Notifications with no message body cannot be turned into useful cards. The debug view can prove what the source app sent.
- Direct reply only works where the source app exposes RemoteInput.
- Muse has no public send API or intent used by this project, so Muse replies open Muse with text prepared and still need a manual send press. Likewise there is no Muse avatar API used here, so avatars are not fetched automatically; downloaders choose their own avatar image in settings, centre-cropped, so an off-centre face in a screenshot may need a better-centred image.
- Without Accessibility, Sparky Island cannot read the screen, detect every foreground app reliably, or auto-hide inside chosen apps.
- Music controls and progress depend on what the source notification exposes. This is not a full MediaSession replacement.
- Classification of deliveries, rides, scores and workouts is pattern-based and can be wrong.
- Foldable, landscape, keyboard and large-text layouts need testing on more devices.

## Build from source

Requirements:

- JDK 17 or newer.
- Android SDK with platform `android-35` and build-tools `35.0.0`, or adjust `ANDROID_PLATFORM` and `ANDROID_BUILD_TOOLS` in `build.sh`.
- `zip`, `keytool`, `jarsigner` is not required, and standard command-line tools.
- Optional: `ANDROID_HOME` or `ANDROID_SDK_ROOT` set to your Android SDK location.
- Optional: `JAVA_HOME` set to your JDK location.

Build:

```bash
./build.sh
```

The script runs the pure Java logic tests first, compiles resources with `aapt2`, builds Java sources, creates the dex file, zipaligns the APK and signs it.

By default it creates or reuses a local debug keystore under `build/` and writes:

```text
build/sparky-island.apk
```

You can provide your own keystore for a release build:

```bash
KEYSTORE=/path/to/your.keystore \
KEYSTORE_PASSWORD='your-password' \
KEY_ALIAS='your-alias' \
KEY_PASSWORD='your-key-password' \
./build.sh
```

Never commit a keystore or passwords. The included `.gitignore` excludes build output, APKs, keystores and local properties.

## Project structure

```text
AndroidManifest.xml
build.sh
docs/design.md
docs/screenshots/
res/
src/com/sparky/island/
tests/
```

The app is plain Java with Android framework APIs. There is no Gradle project and no third-party runtime dependency.

## Contributing and discussions

Issues, ideas and questions are welcome. GitHub Discussions are enabled for this repository, so use Discussions for feature ideas, device reports, screenshots and general questions. Use Issues for reproducible bugs.

When reporting a notification problem, include:

- phone model and Android version;
- source app name;
- what the card showed;
- what you expected;
- Last notification debug output, after checking it for private message text.

Please do not post private notification text, personal details, keystores, passwords or tokens.

## Licence

MIT. See [LICENSE](LICENSE).

Copyright (c) Sparky contributors.
