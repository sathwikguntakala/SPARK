# Architecture

## Layout

| Part | Where |
| --- | --- |
| Rules without Android: metrics, parsers, allowlist, engine, session rules | `core/` |
| Design system: theme, glass, reactor, dials | `app/.../ui/design` |
| Screens (stateless) | `app/.../ui/screens` |
| Navigation and view models | `app/.../ui` |
| Device readings | `app/.../monitor` |
| Operations | `app/.../tweaks` |
| Shizuku connection and helper process | `app/.../shizuku` |
| Installed apps, profiles, protected apps | `app/.../games` |
| Session control and foreground service | `app/.../session` |
| Room and DataStore | `app/.../data` |

`SparkApp.AppContainer` builds everything by hand. There is no dependency injection library.

## Decisions

**A missing reading is a type, not a number.** `Metric` is either `Available` with a source or `Unavailable` with a reason. The interface has to handle both.

**The engine owns the order of work.** For each value: check support and access, read the old value, write a journal row, change the device, read back, report. The row is written first, so a crash at any point leaves enough to undo the change. A write that cannot be confirmed is a failure.

**Restoring respects the user.** If a value is no longer the one SPARK set, someone changed it since, and SPARK leaves it alone.

**Shizuku gets operations, not commands.** `ShellCommands.build` turns an operation and its arguments into an argument list. The helper process calls it again, so a request that is not described there cannot run. Nothing passes through a shell.

**A hidden game is not a closed game.** Only a missing process ends a session, after two readings. Without Shizuku there is no such signal, so SPARK asks the player.

**Heat blocks Performance and Extreme.** At severe status or a 45°C battery these modes do not start. No operation touches Android's heat protection.

**Blur is used where it shows.** Panels sit on black, where a blurred backdrop would look the same as none, so they use translucency. The navigation bar floats over moving content and gets real blur, plus edge refraction on Android 13 and later.

**Polling follows the screen.** One shared loop feeds every instrument and stops two seconds after the last screen stops watching.

## What Android does not allow

| Wanted | Situation | What SPARK does |
| --- | --- | --- |
| Total CPU load | Hidden from apps since Android 8 | Reads it through Shizuku, otherwise shows core clocks where the device allows it |
| GPU load | No public API | Reads the Adreno driver's value through Shizuku. Unavailable on other GPUs |
| Another game's FPS | Not available to apps | Measures frame times from the system compositor through Shizuku |
| CPU and skin temperature | Not available to apps | Shows heat status and battery temperature. Sensors through Shizuku |
| Battery use per app | Visible only in Settings | Links to that page |
| Ending other apps | Own processes only since Android 14 | `am kill` through Shizuku, which spares anything Android considers important |
| Lower game ping | Not possible from the device | Offers an endpoint test, labelled as such |

## Operations and Android versions

Game Mode needs Android 14, because Android 13 has no command that reports a game's current mode, and SPARK does not change what it cannot restore. Refresh rate settings are read by Android itself on stock devices, but some manufacturers use their own and ignore them. SPARK verifies that the setting was stored, and the monitor shows the rate the display really runs at.
