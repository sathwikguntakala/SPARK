package com.spark.core.session

import com.spark.core.tweak.GamingMode

/** Android's thermal status levels, as reported by PowerManager. */
enum class ThermalLevel(val code: Int, val title: String, val advice: String) {
    NONE(0, "Normal", "No thermal limits reported."),
    LIGHT(1, "Light", "Slightly warm. Play is not affected."),
    MODERATE(2, "Moderate", "Android may start limiting speed. Lower the screen brightness or graphics quality."),
    SEVERE(3, "Severe", "Android is limiting speed. Reduce graphics or frame rate, stop charging, and remove the case."),
    CRITICAL(4, "Critical", "Stop playing and let the phone cool down."),
    EMERGENCY(5, "Emergency", "Stop now. Android is shutting down parts of the device to protect it."),
    SHUTDOWN(6, "Shutdown", "The device is about to turn off to protect itself.");

    companion object {
        fun of(code: Int) = entries.firstOrNull { it.code == code } ?: NONE
    }
}

data class DeviceSnapshot(
    val thermal: ThermalLevel?,
    val batteryPercent: Int?,
    val batteryCelsius: Float?,
    val charging: Boolean?,
    val lowMemory: Boolean,
    val powerSave: Boolean,
)

enum class Readout(val title: String) {
    LIMITED("Heat limited"), WARM("Running warm"), LOW_MEMORY("Low memory"),
    POWER_SAVE("Battery Saver on"), LOW_BATTERY("Low battery"), READY("Ready to play"),
}

data class PreflightIssue(val blocking: Boolean, val message: String)

object SafetyRules {
    private const val HOT_BATTERY = 45f
    private const val WARM_BATTERY = 41f

    /** A plain statement of the most important current condition. Not a score. */
    fun readout(s: DeviceSnapshot): Readout = when {
        (s.thermal?.code ?: 0) >= 3 || (s.batteryCelsius ?: 0f) >= HOT_BATTERY -> Readout.LIMITED
        s.thermal == ThermalLevel.MODERATE || (s.batteryCelsius ?: 0f) >= WARM_BATTERY -> Readout.WARM
        s.lowMemory -> Readout.LOW_MEMORY
        s.powerSave -> Readout.POWER_SAVE
        (s.batteryPercent ?: 100) <= 15 && s.charging != true -> Readout.LOW_BATTERY
        else -> Readout.READY
    }

    /** Checks run before a session. Heat blocks the modes that add load, never the cooling one. */
    fun preflight(mode: GamingMode, s: DeviceSnapshot, shizukuReady: Boolean): List<PreflightIssue> = buildList {
        val hot = (s.thermal?.code ?: 0) >= 3 || (s.batteryCelsius ?: 0f) >= HOT_BATTERY
        if (hot) {
            val raises = mode == GamingMode.PERFORMANCE || mode == GamingMode.EXTREME
            add(
                PreflightIssue(
                    raises,
                    if (raises) "The device is too hot for ${mode.title}. Let it cool, or use Battery Saver."
                    else "The device is hot. Let it cool before you play.",
                ),
            )
        }
        if (mode == GamingMode.EXTREME && !shizukuReady) {
            add(PreflightIssue(true, "Extreme needs Shizuku. Connect it, or choose another mode."))
        }
        if ((s.batteryPercent ?: 100) <= 15 && s.charging != true) {
            add(PreflightIssue(false, "Battery is at ${s.batteryPercent}%."))
        }
        if (s.lowMemory) add(PreflightIssue(false, "Android reports low memory. Close apps you do not need."))
    }
}

enum class EndReason(val label: String) {
    USER("You ended the session"),
    PROCESS_GONE("The game closed"),
    INTERRUPTED("SPARK was stopped by Android"),
}

sealed interface WatchDecision {
    data object Continue : WatchDecision
    data object AskStillPlaying : WatchDecision
    data class End(val reason: EndReason) : WatchDecision
}

/**
 * Decides whether a session is over. A game that is merely out of sight is still running,
 * so only a missing process ends a session. Without that signal SPARK asks the player.
 */
class SessionWatch(private val askAfterMs: Long, private val startupGraceMs: Long = 30_000) {
    private var missing = 0
    private var seenAlive = false
    private var awaySince: Long? = null
    private var asked = false

    /** Null means the signal is not available, which is different from false. */
    fun onSample(elapsedMs: Long, processAlive: Boolean?, inForeground: Boolean?): WatchDecision {
        when (processAlive) {
            true -> { seenAlive = true; missing = 0 }
            false -> {
                missing++
                if (missing >= 2 && (seenAlive || elapsedMs > startupGraceMs)) {
                    return WatchDecision.End(EndReason.PROCESS_GONE)
                }
            }
            null -> missing = 0
        }
        if (inForeground == false) {
            val since = awaySince ?: elapsedMs.also { awaySince = it }
            if (!asked && elapsedMs - since >= askAfterMs) {
                asked = true
                return WatchDecision.AskStillPlaying
            }
        } else if (inForeground == true) {
            awaySince = null
            asked = false
        }
        return WatchDecision.Continue
    }

    /** The player confirmed they are still playing: start the away timer again. */
    fun confirmPlaying(elapsedMs: Long) {
        awaySince = elapsedMs
        asked = false
    }
}

/** Running totals for a session. Averages exist only if something was measured. */
class SessionStats {
    private var fpsSum = 0.0
    var fpsSamples = 0; private set
    var lowestFps: Float? = null; private set
    var peakThermal: Int? = null; private set
    var peakBatteryCelsius: Float? = null; private set

    val averageFps: Float? get() = if (fpsSamples == 0) null else (fpsSum / fpsSamples).toFloat()

    fun addFps(fps: Float) {
        fpsSum += fps; fpsSamples++
        lowestFps = minOf(lowestFps ?: fps, fps)
    }

    fun addThermal(code: Int?, celsius: Float?) {
        if (code != null) peakThermal = maxOf(peakThermal ?: code, code)
        if (celsius != null) peakBatteryCelsius = maxOf(peakBatteryCelsius ?: celsius, celsius)
    }
}
