# EMCC Trainer — Android App

A standalone, installable Android app (`.apk`) wrapping both tools in this
repo. No browser, no server, no URL to type — install it once and everything
(trainer + tag writer + all 49 cards) is on the phone, fully offline.

## How it's built

- **UI**: the repo's existing web app (`../app`, `../nfc-writer`, `../data`)
  is bundled into the APK as assets at build time and rendered in a WebView.
  There is exactly one copy of the card data and game logic in this repo —
  the Android build syncs it in via a Gradle task (`syncWebAssets`), so
  editing `data/cards.json` and rebuilding is all it takes to update the app.
- **NFC**: WebViews don't support Web NFC, so NFC is implemented natively
  (Kotlin, `NfcAdapter` foreground dispatch) and bridged to the page:
  - Reading: tap a tag anywhere in the trainer and the matching casualty
    loads — you don't even need to press "TAP CARD" first.
  - Writing/verifying: the tag writer's Write / Verify / Batch modes call
    into the native side (`window.EmccNative`), which writes NDEF text
    records exactly compatible with tags written by the browser version.
- Tags written by the app read fine in Chrome's Web NFC and vice versa —
  both write the same `emcc:card:N` text record.

## Getting the APK (no Android Studio needed)

Every push that touches the app builds an APK in CI and refreshes the
rolling **latest** release. On your phone, just open:

> **https://github.com/Pres323/emcc-nfc-trainer/releases/latest**

and tap **`emcc-trainer.apk`** under Assets — a direct download, no zip, no
login. Then tap the downloaded file, allow **Install unknown apps** for
your browser when prompted, and install. Android will warn that it's not
from the Play Store — that's expected for a sideloaded personal app.

(The same APK is also attached to each CI run as an Actions artifact named
`emcc-trainer-apk`, and you can trigger a fresh build manually via
Actions → android-apk → **Run workflow**.)

> **Upgrading from v1.0:** builds up to v1.0 were signed with a throwaway
> per-runner key, so Android will refuse to install v1.1+ over them —
> uninstall the old copy once, then install the new APK. From v1.1 on, a
> fixed debug keystore is checked into `android/keystore/` (standard
> well-known "android" password — sideload convenience, not a secret), so
> future updates install straight over the top.

> The CI build is debug-signed, which is fine for personal sideloading.
> If you ever want a Play-Store-ready release build, generate a keystore and
> add a `signingConfig` for the `release` build type.

## Building locally instead

Open the `android/` folder in Android Studio (it will offer to set up the
Gradle wrapper) and run the `app` configuration, or from a terminal with
Gradle 8.7+ and JDK 17:

```sh
gradle -p android :app:assembleDebug
# APK lands in android/app/build/outputs/apk/debug/app-debug.apk
```

## Using the app

- Launches into the **Trainer** (same screens as the web version — scan,
  casualty, treat, history, and the long-press-title + PIN admin mode).
- The action-bar menu (⋮) switches between **Trainer** and **Tag writer**.
- Requires Android 8.0+ (API 26). Installs on devices without NFC too —
  everything works via manual card-number entry there.
- App data (scenario ledgers, PIN, grades) lives in the app's WebView
  storage. Use OC/T admin → Export/Import JSON to move an exercise's
  results between phones, exactly like the web version.
