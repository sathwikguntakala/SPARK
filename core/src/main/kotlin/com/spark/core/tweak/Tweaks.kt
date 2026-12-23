package com.spark.core.tweak

/** What an operation needs before it can run. */
enum class Access(val label: String) {
    NONE("No extra access"),
    WRITE_SETTINGS("Modify system settings"),
    NOTIFICATION_POLICY("Do Not Disturb access"),
    SHIZUKU("Shizuku"),
}

enum class Risk(val label: String) { LOW("Low"), MEDIUM("Medium") }

/** Every optimization SPARK knows. Nothing outside this list can be applied. */
enum class TweakId(
    val title: String,
    val changes: String,
    val tradeOff: String,
    val access: Access,
    val risk: Risk,
    val minSdk: Int,
    val reversible: Boolean = true,
) {
    DO_NOT_DISTURB(
        "Silence interruptions",
        "Turns on Do Not Disturb in priority mode while you play.",
        "Calls and alerts outside your priority list stay silent until the session ends.",
        Access.NOTIFICATION_POLICY, Risk.LOW, 26,
    ),
    BRIGHTNESS_MODE(
        "Brightness control",
        "Switches adaptive brightness off for a steady picture, or on in Battery Saver.",
        "With it off, the screen will not adjust when the room gets brighter or darker.",
        Access.WRITE_SETTINGS, Risk.LOW, 26,
    ),
    SCREEN_TIMEOUT(
        "Screen timeout",
        "Sets how long the screen stays on without a touch: 10 minutes, or 30 seconds in Battery Saver.",
        "A longer timeout uses more battery if you put the phone down.",
        Access.WRITE_SETTINGS, Risk.LOW, 26,
    ),
    PAUSE_SYNC(
        "Pause account sync",
        "Turns off automatic account sync so mail, photos and contacts do not sync mid-game.",
        "Some apps will not refresh in the background until sync is restored.",
        Access.NONE, Risk.LOW, 26,
    ),
    GAME_MODE(
        "Android Game Mode",
        "Asks Android to run this game in its own performance or battery mode.",
        "Only works for games that support it. Android decides what the mode does.",
        Access.SHIZUKU, Risk.LOW, 34,
    ),
    REFRESH_RATE(
        "Display refresh rate",
        "Requests the highest refresh rate your screen reports, or 60 Hz in Battery Saver.",
        "Higher rates use more battery. Some manufacturers ignore this setting.",
        Access.SHIZUKU, Risk.LOW, 30,
    ),
    ANIMATION_SCALE(
        "Shorter system animations",
        "Sets the three system animation scales to 0.5x.",
        "Changes how quickly windows open. It does not change game frame rate.",
        Access.SHIZUKU, Risk.LOW, 26,
    ),
    HEADS_UP(
        "Hide pop-up notifications",
        "Stops notifications from dropping over the game. They still arrive in the shade.",
        "You can miss incoming call pop-ups on some phones.",
        Access.SHIZUKU, Risk.MEDIUM, 26,
    ),
    RESTRICT_APPS(
        "Restrict chosen apps",
        "Moves the apps you chose to Android's rare standby bucket, which limits their background jobs.",
        "Their notifications can arrive late until the previous bucket is restored.",
        Access.SHIZUKU, Risk.MEDIUM, 28,
    ),
    BATTERY_SAVER(
        "System Battery Saver",
        "Turns on Android's own Battery Saver.",
        "Android lowers performance and background work. It stays off while charging.",
        Access.SHIZUKU, Risk.LOW, 29,
    ),
    CLOSE_APPS(
        "Close chosen background apps",
        "Asks Android to end background processes of the apps you chose.",
        "Only processes Android considers safe to end are closed. They can start again by themselves.",
        Access.SHIZUKU, Risk.LOW, 26, reversible = false,
    ),
}

enum class GamingMode(val title: String, val summary: String, val defaults: Set<TweakId>) {
    BALANCED(
        "Balanced", "Fewer interruptions, normal power use.",
        setOf(TweakId.DO_NOT_DISTURB, TweakId.SCREEN_TIMEOUT),
    ),
    PERFORMANCE(
        "Performance", "Performance settings first, with less background work.",
        setOf(
            TweakId.DO_NOT_DISTURB, TweakId.SCREEN_TIMEOUT, TweakId.BRIGHTNESS_MODE, TweakId.PAUSE_SYNC,
            TweakId.GAME_MODE, TweakId.REFRESH_RATE, TweakId.CLOSE_APPS,
        ),
    ),
    EXTREME(
        "Extreme", "Every supported operation. Needs Shizuku.",
        setOf(
            TweakId.DO_NOT_DISTURB, TweakId.SCREEN_TIMEOUT, TweakId.BRIGHTNESS_MODE, TweakId.PAUSE_SYNC,
            TweakId.GAME_MODE, TweakId.REFRESH_RATE, TweakId.ANIMATION_SCALE, TweakId.HEADS_UP,
            TweakId.RESTRICT_APPS, TweakId.CLOSE_APPS,
        ),
    ),
    BATTERY_SAVER(
        "Battery Saver", "Longer play time, lower power use.",
        setOf(
            TweakId.BRIGHTNESS_MODE, TweakId.SCREEN_TIMEOUT, TweakId.PAUSE_SYNC, TweakId.GAME_MODE,
            TweakId.REFRESH_RATE, TweakId.BATTERY_SAVER, TweakId.RESTRICT_APPS,
        ),
    );

    val savesPower get() = this == BATTERY_SAVER

    /** Operations that make sense in this mode, for the per-game switches. */
    fun offers(id: TweakId) = id != TweakId.BATTERY_SAVER || savesPower
}

/** What a set of operations is being applied for. */
data class TweakContext(
    val mode: GamingMode,
    val gamePackage: String?,
    val chosenApps: List<String> = emptyList(),
)

/** One concrete value to change. [previous] null means the key did not exist. */
data class Change(val target: String, val previous: String?, val desired: String)

sealed interface Readiness {
    data object Ready : Readiness
    data class NeedsAccess(val access: Access) : Readiness
    data class NotSupported(val reason: String) : Readiness
}

/** Device-specific half of an operation. The engine owns ordering, journaling and verification. */
interface TweakHandler {
    val id: TweakId
    suspend fun readiness(ctx: TweakContext): Readiness
    /** Values this operation would set, with the value each has now. */
    suspend fun plan(ctx: TweakContext): List<Change>
    suspend fun read(target: String): String?
    /** Null removes the value. Throws when the write is refused. */
    suspend fun write(target: String, value: String?)
}

/** Handler for operations without a stored value, such as ending processes. */
interface ActionHandler {
    val id: TweakId
    suspend fun readiness(ctx: TweakContext): Readiness
    suspend fun perform(ctx: TweakContext): ActionResult
}

data class ActionResult(val done: Boolean, val detail: String)

enum class Outcome { APPLIED, ALREADY_SET, FAILED, SKIPPED }

data class TweakReport(val id: TweakId, val outcome: Outcome, val detail: String)
