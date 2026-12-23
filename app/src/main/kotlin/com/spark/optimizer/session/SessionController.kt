package com.spark.optimizer.session

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import com.spark.core.metric.Metric
import com.spark.core.parse.FrameSample
import com.spark.core.session.EndReason
import com.spark.core.session.SessionStats
import com.spark.core.session.SessionWatch
import com.spark.core.session.ThermalLevel
import com.spark.core.session.WatchDecision
import com.spark.core.tweak.GamingMode
import com.spark.core.tweak.OptimizationEngine
import com.spark.core.tweak.Outcome
import com.spark.core.tweak.RestoreReport
import com.spark.core.tweak.TweakContext
import com.spark.core.tweak.TweakId
import com.spark.core.tweak.TweakReport
import com.spark.optimizer.data.SessionRow
import com.spark.optimizer.data.SettingsStore
import com.spark.optimizer.data.SparkDatabase
import com.spark.optimizer.data.ThermalSample
import com.spark.optimizer.games.GameLibrary
import com.spark.optimizer.games.UsageReader
import com.spark.optimizer.monitor.DeviceMonitor
import com.spark.optimizer.util.ErrorLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class SessionPhase { PREPARING, READY_TO_LAUNCH, PLAYING, RESTORING }

data class ActiveSession(
    val id: Long,
    val packageName: String,
    val label: String,
    val mode: GamingMode,
    val startedAt: Long,
    val phase: SessionPhase,
    val planned: List<TweakId>,
    val reports: List<TweakReport> = emptyList(),
    val frames: Metric<FrameSample> = Metric.Unavailable("Not measured yet."),
    val thermal: ThermalLevel? = null,
    val batteryCelsius: Float? = null,
    val askStillPlaying: Boolean = false,
)

data class SessionSummary(val row: SessionRow, val restore: RestoreReport)

/** The only place that starts, watches and ends sessions. The service just keeps it alive. */
class SessionController(
    private val context: Context,
    private val scope: CoroutineScope,
    private val db: SparkDatabase,
    private val engine: OptimizationEngine,
    private val monitor: DeviceMonitor,
    private val usage: UsageReader,
    private val library: GameLibrary,
    private val settings: SettingsStore,
) {
    private val _active = MutableStateFlow<ActiveSession?>(null)
    val active: StateFlow<ActiveSession?> = _active.asStateFlow()

    private val _summary = MutableStateFlow<SessionSummary?>(null)
    val summary: StateFlow<SessionSummary?> = _summary.asStateFlow()

    private val lifecycle = Mutex()
    private var watch: SessionWatch? = null
    private var stats = SessionStats()
    private var startedElapsed = 0L

    /** Records the session and applies the operations the player just confirmed. */
    suspend fun start(pkg: String, label: String, mode: GamingMode, tweaks: Set<TweakId>) = lifecycle.withLock {
        if (_active.value != null) return@withLock
        _summary.value = null
        stats = SessionStats()
        startedElapsed = SystemClock.elapsedRealtime()
        val now = System.currentTimeMillis()
        val battery = monitor.battery().percent.valueOrNull()
        val id = db.sessions().insert(
            SessionRow(packageName = pkg, label = label, mode = mode.name, startedAt = now, batteryStart = battery),
        )
        val ordered = TweakId.entries.filter { it in tweaks && mode.offers(it) }
        _active.value = ActiveSession(id, pkg, label, mode, now, SessionPhase.PREPARING, ordered)
        try {
            context.startForegroundService(Intent(context, SessionService::class.java))
        } catch (e: Exception) {
            ErrorLog.add("Session service", e)
        }
        val ctx = TweakContext(mode, pkg, settings.flow.first().chosenApps.toList())
        for (t in ordered) {
            val report = engine.apply(t, ctx, id)
            _active.update { it?.copy(reports = it.reports + report) }
        }
        library.markPlayed(pkg)
        _active.update { it?.copy(phase = SessionPhase.READY_TO_LAUNCH) }
    }

    /** Opens the game. Must be called while SPARK is on screen. */
    fun launchGame(from: Context): Boolean {
        val s = _active.value ?: return false
        val intent = context.packageManager.getLaunchIntentForPackage(s.packageName) ?: return false
        return try {
            from.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            // The start-up grace period counts from the launch, not from the preparation.
            startedElapsed = SystemClock.elapsedRealtime()
            watch = null
            _active.update { it?.copy(phase = SessionPhase.PLAYING) }
            true
        } catch (e: Exception) {
            ErrorLog.add("Launch game", e)
            false
        }
    }

    suspend fun end(reason: EndReason) = lifecycle.withLock {
        val s = _active.value ?: return@withLock
        _active.value = s.copy(phase = SessionPhase.RESTORING, askStillPlaying = false)
        val restore = engine.restore(s.id)
        val row = closeRow(s.id, reason)
        _active.value = null
        watch = null
        if (row != null) _summary.value = SessionSummary(row, restore)
    }

    fun endAsync(reason: EndReason) = scope.launch { end(reason) }

    fun dismissSummary() { _summary.value = null }

    fun confirmPlaying() {
        watch?.confirmPlaying(SystemClock.elapsedRealtime() - startedElapsed)
        _active.update { it?.copy(askStillPlaying = false) }
    }

    /** After process death: continue the session if the service was restarted, otherwise close it. */
    suspend fun resumeAfterRestart(): Boolean = lifecycle.withLock {
        if (_active.value != null) return@withLock true
        val row = db.sessions().open().firstOrNull() ?: return@withLock false
        stats = SessionStats()
        startedElapsed = SystemClock.elapsedRealtime()
        _active.value = ActiveSession(
            row.id, row.packageName, row.label,
            GamingMode.entries.firstOrNull { it.name == row.mode } ?: GamingMode.BALANCED,
            row.startedAt, SessionPhase.PLAYING, emptyList(),
        )
        true
    }

    /** Closes sessions left open by a crash. Their settings stay listed until the user restores them. */
    suspend fun closeOrphans() = lifecycle.withLock {
        if (_active.value == null) db.sessions().open().forEach { closeRow(it.id, EndReason.INTERRUPTED) }
    }

    private suspend fun closeRow(id: Long, reason: EndReason): SessionRow? {
        val row = db.sessions().find(id) ?: return null
        val interrupted = reason == EndReason.INTERRUPTED
        val closed = withStats(row).copy(
            endedAt = if (interrupted) row.lastSeenAt else System.currentTimeMillis(),
            endReason = reason.name,
            batteryEnd = if (interrupted) row.batteryEnd else monitor.battery().percent.valueOrNull(),
        )
        db.sessions().update(closed)
        return closed
    }

    /** Statistics are saved during play, so a killed process loses at most a minute. */
    private fun withStats(row: SessionRow): SessionRow = if (stats.fpsSamples == 0 && stats.peakBatteryCelsius == null && stats.peakThermal == null) row else row.copy(
        averageFps = stats.averageFps ?: row.averageFps,
        lowestFps = stats.lowestFps ?: row.lowestFps,
        fpsSamples = maxOf(stats.fpsSamples, row.fpsSamples),
        peakThermal = listOfNotNull(stats.peakThermal, row.peakThermal).maxOrNull(),
        peakBatteryCelsius = listOfNotNull(stats.peakBatteryCelsius, row.peakBatteryCelsius).maxOrNull(),
    )

    /** Runs inside the service until the session is over. */
    suspend fun watchLoop(onEvent: suspend (WatchEvent) -> Unit) {
        var tick = 0
        var lastLevel = ThermalLevel.NONE
        while (true) {
            val s = _active.value ?: return
            if (s.phase == SessionPhase.PLAYING) {
                val prefs = settings.flow.first()
                val elapsed = SystemClock.elapsedRealtime() - startedElapsed
                val w = watch ?: SessionWatch(prefs.askAfterMinutes * 60_000L).also { watch = it }

                if (prefs.measureFps) {
                    val f = monitor.frames(s.packageName)
                    f.valueOrNull()?.let { stats.addFps(it.fps) }
                    _active.update { it?.copy(frames = f) }
                }
                if (tick % 3 == 0) {
                    val front = usage.foregroundPackage()
                    when (val d = w.onSample(elapsed, monitor.isRunning(s.packageName), front?.let { it == s.packageName })) {
                        is WatchDecision.End -> { end(d.reason); return }
                        WatchDecision.AskStillPlaying -> {
                            _active.update { it?.copy(askStillPlaying = true) }
                            onEvent(WatchEvent.AskStillPlaying)
                        }
                        WatchDecision.Continue -> Unit
                    }
                }
                if (tick % 5 == 0) {
                    val level = monitor.thermal().valueOrNull()
                    val celsius = monitor.battery().celsius.valueOrNull()
                    stats.addThermal(level?.code, celsius)
                    _active.update { it?.copy(thermal = level, batteryCelsius = celsius) }
                    db.thermal().insert(ThermalSample(System.currentTimeMillis(), celsius, level?.code))
                    if (level != null) {
                        if (prefs.heatAlerts && level >= ThermalLevel.SEVERE && level > lastLevel) onEvent(WatchEvent.Hot(level))
                        lastLevel = level
                    }
                    onEvent(WatchEvent.Tick)
                }
                if (tick % 30 == 29) {
                    db.sessions().find(s.id)?.let {
                        db.sessions().update(
                            withStats(it).copy(
                                lastSeenAt = System.currentTimeMillis(),
                                batteryEnd = monitor.battery().percent.valueOrNull(),
                            ),
                        )
                    }
                }
                tick++
            }
            delay(TICK_MS)
        }
    }

    suspend fun applyNow(id: TweakId, ctx: TweakContext): TweakReport = engine.apply(id, ctx, null)

    private companion object { const val TICK_MS = 2_000L }
}

sealed interface WatchEvent {
    data object Tick : WatchEvent
    data object AskStillPlaying : WatchEvent
    data class Hot(val level: ThermalLevel) : WatchEvent
}

val List<TweakReport>.appliedCount get() = count { it.outcome == Outcome.APPLIED || it.outcome == Outcome.ALREADY_SET }
