# SPARK

Unlock your device's real potential.

SPARK is an Android app that prepares a phone for gaming. The player picks a game and a profile, SPARK applies the settings they approve, opens the game, watches heat and frame rate, and puts the settings back afterwards.

- Android 8.0 (API 26) and later. Compiled against API 37.2, targets API 36.
- Kotlin, Jetpack Compose, Room, DataStore, Shizuku API.
- No account, no ads, no tracking. The network is used only for a latency test the user starts.

## Build

You need JDK 17 or later and the Android SDK with platform 37.2. Android Studio installs both. Open this folder in Android Studio, or use the command line:

```
./gradlew :app:assembleDebug      # app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:assembleRelease    # app/build/outputs/apk/release/
```

Without a keystore, the release build writes `app-release-unsigned.apk`, which Android will not install. With one, it writes `app-release.apk`.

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

## Test

```
./gradlew :core:test                      # rules, parsers, allowlist, engine
./gradlew :app:testDebugUnitTest          # database, handlers, and a picture of every screen in app/build/screens
./gradlew :app:connectedDebugAndroidTest  # first launch, navigation and a real setting, on a device or emulator
```

See [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) for how it works and why.
