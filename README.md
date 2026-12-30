# NFC Counter

A lightweight, fully native Android app in Kotlin with one purpose: counting taps of one specific NFC tag.

- **No login, no internet permission, no ads, no analytics, no third-party runtime libraries**
- **Minimum Android version:** Android 8.0 (API 26)
- **Target Android version:** Android 15 (API 35)
- **Permissions:** `NFC` and `VIBRATE` only
- **Local storage:** `SharedPreferences` (state) and built-in SQLite (history)

## Features

- Main screen with a large counter, 12-segment progress ring, **Undo** button, **History** button, and **Change Tag** button.
- The first NFC tag tapped is saved as your tag and counted as Round 1, Tap 1. All other tags are ignored.
- Counts taps when the app is open (via `NfcAdapter.enableReaderMode`) and when the app is closed (via NFC `NDEF_DISCOVERED`, `TECH_DISCOVERED`, and `TAG_DISCOVERED` manifest intent filters) while the phone is unlocked and NFC is on.
- 12 taps complete a round. The counter stays at `12`, and the next tap shows `1` and starts the next round.
- **Undo** removes the last tap immediately if you tapped by mistake and recalculates the counter and round from the remaining taps (12 per round).
- **History** records every tap with local date, time (with seconds), round number, and count (`1` to `12`), highlighting every 12th tap as **Round complete**.
  - Delete any single tap with confirmation; remaining taps are automatically recalculated at 12 per round.
  - **Delete all history** (with confirmation) clears all taps and resets the counter and round to `0` (`Round 0`), while keeping your saved NFC tag. The next tap starts at `Round 1, Tap 1`.
- **Change Tag** works without the old tag: confirms first, then saves the next tag tapped as the new tag without counting the pairing tap while keeping count and history.
- **Long-press the counter** to reset the count to `0` (with confirmation), keeping history and the saved tag.
- Duplicate protection (1.5 s monotonic debounce + presence-check delay + consumed launch intent clearing) ensures one physical tap is counted only once.
- Supports both light and dark system themes and Android 15 edge-to-edge insets.

## Build & Test

```bash
gradle testDebugUnitTest
gradle assembleRelease
```

## Persistent Release Signing

GitHub Actions (`.github/workflows/build-apk.yml`) requires these repository secrets and **fails if any secret is missing** (it never generates a new key):

- `KEYSTORE_BASE64` — base64-encoded `release-keystore.jks`
- `KEYSTORE_PASSWORD` — keystore password
- `KEY_ALIAS` — signing key alias
- `KEY_PASSWORD` — key password

For local builds, place the same values in a gitignored `keystore.properties` file in the repo root:

```properties
storeFile=release-keystore.jks
storePassword=YOUR_STORE_PASSWORD
keyAlias=YOUR_KEY_ALIAS
keyPassword=YOUR_KEY_PASSWORD
```

Never commit `release-keystore.jks`, `keystore.properties`, or passwords to git. Keep an offline backup of the keystore file and passwords in a password manager so future updates can always install over existing installations without losing data.
