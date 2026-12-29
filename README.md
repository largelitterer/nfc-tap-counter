# NFC Counter

A lightweight, fully native Android app in Kotlin with one purpose: counting taps of one specific NFC tag.

- **No login, no internet permission, no ads, no analytics, no third-party runtime libraries**
- **Minimum Android version:** Android 8.0 (API 26)
- **Target Android version:** Android 15 (API 35)
- **Permissions:** `NFC` and `VIBRATE` only
- **Local storage:** `SharedPreferences` (state) and built-in SQLite (history)

## Features

- Main screen with a large counter, 12-segment progress ring, **History** button, and **Change Tag** button.
- The first NFC tag tapped is saved as your tag and counted as tap 1. All other tags are ignored.
- Counts taps when the app is open (via `NfcAdapter.enableReaderMode`) and when the app is closed (via NFC `NDEF_DISCOVERED`, `TECH_DISCOVERED`, and `TAG_DISCOVERED` manifest intent filters) while the phone is unlocked and NFC is on.
- 12 taps complete a round. The counter stays at `12`, and the next tap shows `1` and starts the next round.
- **History** records every tap with local date, time (with seconds), round number, and count (`1` to `12`), highlighting every 12th tap as **Round complete**.
- **Change Tag** works without the old tag: confirms first, then saves the next tag tapped as the new tag without counting the pairing tap while keeping count and history.
- **Long-press the counter** to reset the count to `0` (with confirmation), keeping history and the saved tag.
- Duplicate protection (1.5 s monotonic debounce + presence-check delay + consumed launch intent clearing) ensures one physical tap is counted only once.
- Supports both light and dark system themes and Android 15 edge-to-edge insets.

## Build & Test

```bash
gradle testDebugUnitTest
gradle assembleRelease
```

### Release Signing

Configure signing via either a gitignored `keystore.properties` file in the repo root:

```properties
storeFile=release-keystore.jks
storePassword=YOUR_STORE_PASSWORD
keyAlias=YOUR_KEY_ALIAS
keyPassword=YOUR_KEY_PASSWORD
```

or environment variables (`KEYSTORE_PATH`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`). A GitHub Actions workflow is included at `.github/workflows/build-apk.yml`.
