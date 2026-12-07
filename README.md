# IqamaHub for Android

One app (`app.iqamahub`) for phone, Android TV and, later, Android Auto. It shows https://iqamahub.app in a WebView locked to that site, and native services are added phase by phase. Sideload only; there is no Play Store plan.

Status: **Phase 1** (shell, CI, install). The web app is in [salahhub](https://github.com/sshafiuddin-dev/salahhub); the plan and test cases are in the Claude Project and test document.

## Install a build

- **Every push / PR:** GitHub → Actions → the run → Artifacts → `iqamahub-debug-apk`. The debug app installs next to the release one (`app.iqamahub.debug`).
- **Releases:** GitHub → Releases → `IqamaHub-vX.Y.Z.apk` (+ `.sha256`). Needs the signing key below.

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

Release: `git tag v0.1.0 && git push origin v0.1.0`. CI builds, signs and publishes the APK. Without the secrets, a tag still builds the debug APK and publishes nothing.

## Build locally

JDK 17, Android SDK 36, Gradle 8.13: `gradle testDebugUnitTest assembleDebug`. (No Gradle wrapper is committed yet; add one with `gradle wrapper` on a machine with Gradle.)

## Layout

- `app/src/main/java/app/iqamahub/MainActivity.kt`: the WebView shell (location, fullscreen, Back, offline screen).
- `app/src/main/java/app/iqamahub/UrlPolicy.kt`: which links stay in the app, open elsewhere, or are blocked. Unit-tested.
- `.github/workflows/build.yml`: tests, lint, debug APK, signed release on tags. Actions are pinned to commits; Dependabot moves them.
