# What was tested in SPARK 1.0.0

All device checks ran on an Android 13 emulator with a 60 Hz display. SPARK has not run on a real phone yet.

## Checked and working

- 40 rule tests and 34 app tests pass, including a rendered picture of the screens. Lint reports no errors and 3 warnings.
- 3 automated device tests pass: first launch and every tab, rotation and recreation, and a real setting applied, verified and restored.
- The final release APK installs, completes first launch and opens all four tabs without a crash.

These were checked by hand on earlier release builds of the same day. Small display and wording changes followed, so they were not repeated on the final APK:

- Shizuku: detected, authorized, and used for real CPU load.
- An Extreme session: 6 operations applied and verified against Android's own values, frame rate measured, then every setting restored when the app being played closed.
- SPARK killed during a session: the session carried on.
- Shizuku lost during a session: SPARK listed what was still changed and restored it once Shizuku was back.

## Not checked yet

- Smoothness on a 120 Hz screen, and changing the refresh rate.
- Android 14 and later on a device. Game Mode needs Android 14, so it has only been tested with sample output.
- Restricting or closing chosen apps, and System Battery Saver, on a device.
- GPU load. Many phones do not expose it, and SPARK then shows it as unavailable.
- Heat alerts on a phone that is actually hot.
- The latency test on a device.

## Limits set by Android

- CPU load, game frame rate and most operations need Shizuku. Without it, SPARK shows them as unavailable.
- SPARK does not promise a higher frame rate.
