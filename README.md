# IqamaHub for Android

One app (`app.iqamahub`) for phone, Android TV and, later, Android Auto. It shows https://iqamahub.app in a WebView locked to that site, and native services are added phase by phase. Sideload only; there is no Play Store plan.

Status: the WebView shell, offline screen, native adhan and alert alarms, home-screen widgets and Android Auto are in; Android TV uses the same app. The web app is in [salahhub](https://github.com/sshafiuddin-dev/salahhub); the plan and test cases are in the Claude Project and test document.

## Install a build

- **Every push / PR:** GitHub → Actions → the run → Artifacts → `IqamaHub-0.7.<build>-debug.apk`, a plain APK (not zipped) to install straight away. The build number is the run's number, and the app shows the same version under Android Settings → Apps → IqamaHub. The debug app installs next to the release one (`app.iqamahub.debug`).
- **Releases:** GitHub → Releases → `IqamaHub-vX.Y.Z.apk` (+ `.sha256`), and the same file as `IqamaHub.apk`, so https://github.com/sshafiuddin-dev/salahhub-android/releases/latest/download/IqamaHub.apk (or iqamahub.app/android) always downloads the newest. Needs the signing key below.

Copy the APK to the device and open it (allow "Install unknown apps" for your file manager or browser). On Android TV, use a file manager app or `adb install`.

## One-time: make the release signing key

Do this on your own computer, never in a chat. Losing the key means the app can never be updated in place, so keep two backups.

```
keytool -genkeypair -v -keystore iqamahub-release.jks -alias iqamahub \
  -keyalg RSA -keysize 4096 -validity 10000
base64 -w0 iqamahub-release.jks > iqamahub-release.jks.b64    # macOS: base64 -i iqamahub-release.jks
```

Then in GitHub → this repo → Settings → Secrets and variables → Actions, add four secrets:

| Secret | Value |
|---|---|
| `KEYSTORE_B64` | contents of `iqamahub-release.jks.b64` |
| `KEYSTORE_PASSWORD` | the keystore password you chose |
| `KEY_ALIAS` | `iqamahub` |
| `KEY_PASSWORD` | the key password you chose |

Release: `git tag v0.6.0 && git push origin v0.6.0`. CI builds, signs and publishes the APK. Without the secrets, a tag still builds the debug APK and publishes nothing.

Two apps, side by side: the signed release is **IqamaHub** (`app.iqamahub`), and every pull request's debug APK is **IqamaHub (test)** with an orange T on its icon (`app.iqamahub.debug`, signed with the public test key in `app/debug.keystore`). They never replace each other, so trying a test build leaves the real app and its settings alone. To move settings across, use Settings › About › Back up in one and Restore in the other. Each has its own alarms, so turn alerts off in the one you don't use.

## Build locally

JDK 17, Android SDK 36, Gradle 8.13: `gradle testDebugUnitTest assembleDebug`. (No Gradle wrapper is committed yet; add one with `gradle wrapper` on a machine with Gradle.)

## Layout

- `app/src/main/java/app/iqamahub/MainActivity.kt`: the WebView shell (location, fullscreen, Back, offline screen). It pads the page by the system bars and consumes the insets, so the page's `env(safe-area-inset-*)` stays 0.
- `app/src/main/java/app/iqamahub/UrlPolicy.kt`: which links stay in the app, open elsewhere, or are blocked. Unit-tested.
- `app/src/main/java/app/iqamahub/times/`: the prayer-times math, ported from the web app's `lib/PrayTimes.js` and checked against it (`tools/make-golden.mjs`).
- `app/src/main/java/app/iqamahub/alarms/`: adhan and alert alarms. The page hands over its next 7 days of alerts (`pushAlarms()` in the web app's `app.js`) through `window.IqamaApp`; the app keeps them, rings them with the app closed, and carries on alone with each prayer's adhan and before-adhan alerts for 30 days after that. Iqama alerts need the masjid's times, so they continue once the app is opened again.
- `app/src/main/java/app/iqamahub/widget/`: the home-screen widgets and their setup screen (Paper, Rounded with a solid green card, Liquid Glass light or dark, or transparent with white or dark text). The Rounded, Liquid Glass and transparent layouts are made from the paper ones: after changing `res/layout/widget_next.xml` or `widget_day.xml`, run `node tools/make-widget-layouts.mjs`.
- `.github/workflows/build.yml`: tests, lint, debug APK, signed release on tags. Actions are pinned to commits; Dependabot moves them.

## Wake-up alarm

The page sends Tahajjud wake-up times as events with `kind: "wake"` (`alarms/WakePlan.kt` lists the fields), plus a top-level `wake` object with the theme's colours. It rings over and over (`WakeService`) with a full screen that shows over the lock screen (`WakeActivity`), until Stop or Snooze; after 10 minutes with no answer it snoozes itself, and gives up at Fajr. `appInfo().wake` tells the page this build can ring it. The fonts in `assets/fonts/` are the web app's own (SIL Open Font License, texts beside them). `res/font/newsreader_digits.ttf` is Newsreader Bold cut down to the digits and colon for the widgets' countdown (SIL Open Font License, `licenses/Newsreader-OFL.txt`).

## Sounds

`app/src/main/assets/audio/` holds the web app's own alert sounds, copied unchanged from its `audio/` folder: the adhan recordings bundled with the open-source [Adhan Clock](https://github.com/adhanclock/PWA), and hisnmuslim.com's Bismillah recording (only 5.5 to 6.6 s plays). `beep.wav` is made by `node tools/make-beep.mjs /path/to/salahhub` from the web app's `beepWav()`. See the web app's `CREDITS.md`.

## Android Auto

IqamaHub shows in Android Auto as a media app (`car/CarService.kt`): four tabs: **Prayer** (the next prayer on screen, read aloud when tapped, and today's times), **Favorites**, **Playlists** and **Reciters**. Ask by voice too: "Hey Google, play Surah Al-Mulk by Alafasi on IqamaHub", "…continue on IqamaHub" or "…next prayer on IqamaHub". Alerts ring through the car as on the phone.

The player can also be driven by the phone's Quran tab (`window.IqamaApp.player`, reported back to `window.iqamaPlayer`), so phone and car share one queue, place and set of downloads.\n\nThe Quran plays in the car from your favourites, playlists and every reciter, with the Kaaba painting for a Makki surah and Masjid an-Nabawi for a Madani one. The playing screen has Up next and buttons for Other reciter, Favorite reciter, Favorite surah and Repeat; hearts tapped there and favorites changed on the phone show up on both. Where you stopped is kept, so on connecting the car offers to carry on (paused, one tap to play) from whichever was played last, the car or the phone's Quran tab, which in turn offers the car's place on its Carry on card, and surah rows show what is part listened. If the list or a recitation won't load, the car says so with **Try again**.

There is one recitation at a time: if the phone is playing when the car connects, it pauses there and continues in the car from the same place, after the dua and the next prayer; with nothing playing, the car shows the last surah paused, with Skip. A Play the car sends by itself on connecting is ignored, and starting the recitation on the phone pauses the car. On a Bluetooth stereo or speaker without Android Auto, the phone asks "Carry on?" instead: a popup with Play and Skip as it connects (`carry/`), with the app open or not. That needs Nearby devices and, for the popup, Display over other apps (both under Settings, App permissions; on Android 15+ a sideloaded app first needs App info, ⋮, Allow restricted settings). Without the second it is a notification; unanswered for 30 seconds, the popup leaves one too.

When an adhan comes while Android Auto is connected, the car says the time and plays the adhan, even for a prayer whose alert is Message only. Settings, Adhan and alerts can change that to the time only, or to **Nothing in the car**, which leaves just the notification.

While an adhan, the wake-up alarm or a car dua plays, other apps' audio is paused and carried on after; on phones the media volume is also muted during an alert (`Quiet.kt`; not on TV, where one volume serves both).

On connecting, the car plays the dua for riding (Hisn al-Muslim, recording 096) and then says the next prayer, unless that is turned off in Settings, Adhan and alerts. Android Auto gives media apps no connect event, so "connecting" is Android Auto asking IqamaHub for its root after 30 minutes without doing so. The riding dua and the full travel dua (097) are fetched once and kept on the phone (`car/RideDua.kt`); both are also under **Prayer**, and the riding dua's screen has **Full travel dua**.

Android Auto only lists apps installed from the Play Store, so for this sideloaded app turn on unknown sources once, on the phone:

1. Open **Settings → Apps → Android Auto → Additional settings in the app** (on some phones: open Android Auto from Settings → Connected devices).
2. Scroll to **Version** and tap it ten times, then confirm, to turn on developer settings.
3. Tap **⋮ → Developer settings**, and turn on **Unknown sources**.
4. Unplug and plug the phone back in. In the car, tap the apps grid, then **Customize launcher** if IqamaHub is not shown.
