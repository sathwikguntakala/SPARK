# SPARK

**Unlock your device's real potential.**

SPARK is an Android app that prepares a phone for gaming. Pick a game and a mode, approve the settings SPARK will change, and play. SPARK watches heat and frame rate during the game and puts your settings back afterwards.

It has no account, no ads and no tracking.

## Screenshots

| Cockpit | Games | Monitor | Optimize |
| :---: | :---: | :---: | :---: |
| ![Cockpit with memory, battery and heat readings](docs/screenshots/cockpit.png) | ![Games screen with a button to add an app](docs/screenshots/games.png) | ![Live performance screen with frame rate and core clocks](docs/screenshots/monitor.png) | ![Optimization center listing each operation](docs/screenshots/optimize.png) |

Taken on an Android 13 emulator with no games installed and without Shizuku. That is why some readings and operations show as unavailable: SPARK says when it cannot read something and never invents a number.

## Features

- **Cockpit:** memory, battery and heat at a glance, plus CPU load with Shizuku.
- **Games:** finds installed games and keeps a profile for each one. You can add any other app yourself.
- **Monitor:** frame rate, display refresh rate, temperature, memory and network.
- **Optimize:** apply one operation at a time and see what it changes and what it costs you.
- **Automatic restore:** SPARK records each old value before changing it, and restores it when the session ends. If you changed a setting yourself in the meantime, SPARK leaves it alone.
- **Heat safety:** Performance and Extreme do not start on a phone that is already too hot. SPARK never touches Android's heat protection.

## Gaming modes

| Mode | What it is for |
| --- | --- |
| Balanced | Fewer interruptions, normal power use |
| Performance | Performance settings first, with less background work |
| Extreme | Every supported operation. Needs Shizuku |
| Battery Saver | Longer play time, lower power use |

## What each operation needs

| Operation | Access | Android |
| --- | --- | --- |
| Silence interruptions | Do Not Disturb access | 8+ |
| Brightness control | Modify system settings | 8+ |
| Screen timeout | Modify system settings | 8+ |
| Pause account sync | None | 8+ |
| Shorter system animations | Shizuku | 8+ |
| Hide pop-up notifications | Shizuku | 8+ |
| Close chosen background apps | Shizuku | 8+ |
| Restrict chosen apps | Shizuku | 9+ |
| System Battery Saver | Shizuku | 10+ |
| Display refresh rate | Shizuku | 11+ |
| Android Game Mode | Shizuku | 14+ |

Everything except closing background apps can be restored. Apps that were closed can start again by themselves.

[Shizuku](https://shizuku.rikka.app/) is a separate free app that lets SPARK use system functions without rooting the phone. SPARK works without it, but CPU load, game frame rate and the operations marked above stay unavailable.

## What SPARK does not do

- It does not promise more FPS. The effect depends on the phone and the game.
- It does not overclock, and it does not change a game's files.
- It does not lower a game's ping. The latency test measures the connection to a server you choose.

## Project status

Version 1.0.0 has been tested on an Android 13 emulator only, not yet on a real phone. [docs/TESTING.md](docs/TESTING.md) lists what was checked and what was not.

## Build it

You need:

- JDK 17 or later
- Android SDK with platform 37.2 (Android Studio can install it)

```
git clone https://github.com/sathwikguntakala/SPARK.git
cd SPARK
./gradlew :app:assembleDebug
```

On Windows, use `gradlew.bat` instead of `./gradlew`. The APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

To use Android Studio instead, open the `SPARK` folder and press **Run**.

## Sign a release

1. Create a key once, and keep it and its passwords somewhere safe. Every future update must be signed with the same key.

   ```
   keytool -genkeypair -v -keystore spark-release.jks -alias spark -keyalg RSA -keysize 4096 -validity 10000
   ```

2. Create `keystore.properties` in this folder. Git ignores this file and all keystores.

   ```
   storeFile=/absolute/path/to/spark-release.jks
   storePassword=...
   keyAlias=spark
   keyPassword=...
   ```

   On a build server, set `SPARK_KEYSTORE`, `SPARK_KEYSTORE_PASSWORD`, `SPARK_KEY_ALIAS` and `SPARK_KEY_PASSWORD` instead.

3. Run `./gradlew :app:assembleRelease` and check the result:

   ```
   apksigner verify --print-certs app/build/outputs/apk/release/app-release.apk
   ```

Without a keystore, the release build writes `app-release-unsigned.apk`, which Android will not install.

## Test

```
./gradlew :core:test                      # rules, parsers, allowlist, engine
./gradlew :app:testDebugUnitTest          # database, handlers, and a picture of every screen in app/build/screens
./gradlew :app:connectedDebugAndroidTest  # first launch, navigation and a real setting, on a device or emulator
```

## How it is built

Kotlin, Jetpack Compose, Room, DataStore and the Shizuku API. Runs on Android 8.0 (API 26) and later, targets API 36.

| Folder | Contents |
| --- | --- |
| `core/` | Rules without Android code: parsers, command allowlist, optimization engine, session rules |
| `app/` | The Android app: screens, monitoring, Shizuku connection, database |
| `docs/` | [Architecture](docs/ARCHITECTURE.md), [testing](docs/TESTING.md) and screenshots |

## Author

Made by **Sathwik Guntakala**. [GitHub](https://github.com/sathwikguntakala) · [LinkedIn](https://www.linkedin.com/in/sathwik-guntakala-226213411) · [Portfolio](https://sathwik-guntakala.netlify.app/)

## Credits

[Shizuku](https://shizuku.rikka.app/) (Apache 2.0), [Saira typeface](https://fonts.google.com/specimen/Saira+Semi+Condensed) (SIL Open Font License 1.1), [Lucide icons](https://lucide.dev/license) (ISC).
