# Working on IqamaHub for Android

A WebView shell around https://iqamahub.app (`UrlPolicy.HOME`) plus native alarms, widgets and Android Auto. The web app lives in [salahhub](https://github.com/sshafiuddin-dev/salahhub); most visual changes belong there, not here. Layout of the code is in [README.md](README.md).

- **Build and test:** JDK 17, Android SDK 36, Gradle 8.13: `gradle testDebugUnitTest assembleDebug`. CI runs the same on every push and PR and publishes a debug APK (`IqamaHub (test)`, `app.iqamahub.debug`).
- **Insets:** `MainActivity` pads the root by the system bars and cutout and then consumes the insets, so the page's `env(safe-area-inset-*)` stays 0 and the web app does not pad twice. Keep that when touching the insets listener.
- **Widgets:** after changing `res/layout/widget_next.xml` or `widget_day.xml`, run `node tools/make-widget-layouts.mjs`.
- **Prayer times math** is ported from the web app's `lib/PrayTimes.js` and checked against it (`tools/make-golden.mjs`); change both together.
- **Release signing:** the keystore and its passwords stay on the owner's computer and in GitHub secrets, never in a chat, a commit or a file here.

## Pull requests

The repo is public: no private links, tokens or session links in commits or PR text. One change per PR; the owner merges them one at a time. If PRs are stacked, merge the bottom one first and retarget the next to `main` before merging it. State what was checked on a real device and what was not.
