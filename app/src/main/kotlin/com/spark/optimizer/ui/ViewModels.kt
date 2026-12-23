package com.spark.optimizer.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.spark.core.metric.Metric
import com.spark.core.metric.RingSeries
import com.spark.core.parse.FrameSample
import com.spark.core.parse.ThermalSensor
import com.spark.core.session.EndReason
import com.spark.core.session.PreflightIssue
import com.spark.core.session.SafetyRules
import com.spark.core.tweak.Access
import com.spark.core.tweak.GamingMode
import com.spark.core.tweak.Readiness
import com.spark.core.tweak.RestoreReport
import com.spark.core.tweak.TweakContext
import com.spark.core.tweak.TweakId
import com.spark.core.tweak.TweakReport
import com.spark.optimizer.AppContainer
import com.spark.optimizer.data.ChangeRow
import com.spark.optimizer.data.SessionRow
import com.spark.optimizer.data.SparkSettings
import com.spark.optimizer.data.ThermalSample
import com.spark.optimizer.games.AppUsage
import com.spark.optimizer.games.InstalledApp
import com.spark.optimizer.games.LibraryGame
import com.spark.optimizer.monitor.Vitals
import com.spark.optimizer.network.NetworkStatus
import com.spark.optimizer.network.ProbeResult
import com.spark.optimizer.session.ActiveSession
import com.spark.optimizer.session.SessionSummary
import com.spark.optimizer.shizuku.ShizukuStatus
import com.spark.optimizer.util.ErrorLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Collection stops shortly after the screen goes away, and with it the polling behind it. */
private val whileVisible = SharingStarted.WhileSubscribed(2_000)

private fun <T> Flow<T>.held(vm: ViewModel, initial: T): StateFlow<T> = stateIn(vm.viewModelScope, whileVisible, initial)

private fun <T> poll(everyMs: Long, read: suspend () -> T): Flow<T> = flow {
    while (true) { emit(read()); delay(everyMs) }
}

class CockpitViewModel(private val c: AppContainer) : ViewModel() {
    val vitals = c.vitals.map<Vitals, Vitals?> { it }.held(this, null)
    val session: StateFlow<ActiveSession?> = c.sessions.active
    val summary: StateFlow<SessionSummary?> = c.sessions.summary
    val games = c.library.games.held(this, null)
    val shizuku: StateFlow<ShizukuStatus> = c.shizuku.status
    /** Changes still in effect although no session is running. */
    val leftovers = combine(c.database.changes().outstandingFlow(), c.sessions.active) { rows, active ->
        if (active != null) emptyList() else rows
    }.held(this, emptyList())
    /** How many of them only the shell user can put back. */
    val needShizuku = combine(leftovers, c.shizuku.status) { rows, s ->
        if (s.ready) 0 else rows.count { r -> TweakId.entries.firstOrNull { it.name == r.tweak }?.access == Access.SHIZUKU }
    }.held(this, 0)
    private val _restoring = MutableStateFlow(false)
    val restoring = _restoring.asStateFlow()

    fun dismissSummary() = c.sessions.dismissSummary()
    fun restore() {
        if (_restoring.value) return
        c.scope.launch {
            _restoring.value = true
            try { c.engine.restore() } finally { _restoring.value = false }
        }
    }
}

class LibraryViewModel(private val c: AppContainer) : ViewModel() {
    val games = c.library.games.held(this, null)
    /** Installed apps that are not in the library yet. */
    val candidates = combine(c.catalog.apps, c.library.games) { apps, games ->
        val have = games.orEmpty().map { it.app.packageName }.toSet()
        apps?.filter { it.packageName !in have }
    }.held(this, null)

    init { refresh() }
    fun refresh() { viewModelScope.launch { c.catalog.refresh() } }
    fun add(pkg: String) { viewModelScope.launch { c.library.add(pkg) } }
}

data class PlanItem(val id: TweakId, val readiness: Readiness)

@OptIn(ExperimentalCoroutinesApi::class)
class GameViewModel(private val c: AppContainer, private val pkg: String) : ViewModel() {
    val game: StateFlow<LibraryGame?> = c.library.game(pkg).held(this, null)
    val sessions = c.database.sessions().history().map { all -> all.filter { it.packageName == pkg } }
        .held(this, emptyList<SessionRow>())
    val active: StateFlow<ActiveSession?> = c.sessions.active
    val summary: StateFlow<SessionSummary?> = c.sessions.summary
    fun dismissSummary() = c.sessions.dismissSummary()

    private val _plan = MutableStateFlow<List<PlanItem>>(emptyList())
    val plan = _plan.asStateFlow()
    private val _issues = MutableStateFlow<List<PreflightIssue>>(emptyList())
    val issues = _issues.asStateFlow()
    private var check: Job? = null

    /** Re-checks the device and every operation. Called when the screen opens, resumes or changes mode. */
    fun recheck() {
        check?.cancel()
        check = viewModelScope.launch {
            val g = c.library.game(pkg).first() ?: return@launch
            _issues.value = SafetyRules.preflight(g.mode, c.monitor.snapshot(), c.shizuku.isReady)
            _plan.value = readinessFor(c, g.mode, pkg)
        }
    }

    fun setMode(mode: GamingMode) { viewModelScope.launch { c.library.setMode(pkg, mode); recheck() } }
    fun setTweak(id: TweakId, on: Boolean) { viewModelScope.launch { c.library.setTweak(pkg, id, on) } }
    fun remove() { viewModelScope.launch { c.library.remove(pkg) } }

    /** Runs outside this screen, so leaving it cannot stop a half-applied session. */
    fun start() {
        val g = game.value ?: return
        c.scope.launch {
            // Conditions can change between opening the screen and pressing the button.
            val now = SafetyRules.preflight(g.mode, c.monitor.snapshot(), c.shizuku.isReady)
            _issues.value = now
            if (now.none { it.blocking }) c.sessions.start(pkg, g.app.label, g.mode, g.tweaks)
        }
    }

    fun launch(from: android.content.Context) = c.sessions.launchGame(from)
    fun end() { c.sessions.endAsync(EndReason.USER) }
    fun confirmPlaying() = c.sessions.confirmPlaying()
}

private suspend fun readinessFor(c: AppContainer, mode: GamingMode, pkg: String?): List<PlanItem> {
    val ctx = TweakContext(mode, pkg, c.settings.flow.first().chosenApps.toList())
    return withContext(Dispatchers.IO) {
        TweakId.entries.filter { mode.offers(it) }.map { PlanItem(it, c.engine.readiness(it, ctx)) }
    }
}

data class MonitorState(
    val vitals: Vitals? = null,
    val cpu: List<Float> = emptyList(),
    val memory: List<Float> = emptyList(),
)

class MonitorViewModel(private val c: AppContainer) : ViewModel() {
    private val cpuSeries = RingSeries(60)
    private val memorySeries = RingSeries(60)
    val state = c.vitals.map { v ->
        MonitorState(
            v, v.cpuLoad.valueOrNull()?.let { cpuSeries.add(it.total) }.orEmpty(), memorySeries.add(v.memory.usedPercent),
        )
    }.held(this, MonitorState())
    val gpu = poll(2_000) { c.monitor.gpuLoad() }.held(this, Metric.Unavailable("Reading."))
    val sensors: StateFlow<Metric<List<ThermalSensor>>> = poll(3_000) { c.monitor.sensors() }.held(this, Metric.Unavailable("Reading."))
    val session = c.sessions.active
    val gameFrames: StateFlow<Metric<FrameSample>> = c.sessions.active.map {
        it?.frames ?: Metric.Unavailable("Start a gaming session to measure a game's frame rate.")
    }.held(this, Metric.Unavailable("Reading."))

    val thermalHistory: StateFlow<List<ThermalSample>> =
        c.database.thermal().since(System.currentTimeMillis() - 24 * 60 * 60 * 1000L).held(this, emptyList())

    val appMemory: StateFlow<Metric<List<Pair<InstalledApp, Long>>>> = poll(5_000) {
        when (val m = c.monitor.memoryByPackage()) {
            is Metric.Unavailable -> m
            is Metric.Available -> Metric.Available(
                m.value.entries.sortedByDescending { it.value }.mapNotNull { (p, b) -> c.catalog.find(p)?.let { it to b } }.take(15),
                m.source,
            )
        }
    }.flowOn(Dispatchers.IO).held(this, Metric.Unavailable("Reading."))
}

class NetworkViewModel(private val c: AppContainer) : ViewModel() {
    val status = c.network.status.held(this, NetworkStatus(false, "Checking"))
    val host = c.settings.flow.map { it.pingHost }.held(this, null)
    private val _progress = MutableStateFlow<Int?>(null)
    val progress = _progress.asStateFlow()
    private val _result = MutableStateFlow<ProbeResult?>(null)
    val result = _result.asStateFlow()
    private var job: Job? = null

    fun test(input: String) {
        if (job?.isActive == true) return
        job = viewModelScope.launch {
            _result.value = null
            _progress.value = 0
            try {
                val r = c.network.probe(input) { _progress.value = it }
                _result.value = r
                if (r is ProbeResult.Done) c.settings.setPingHost(r.host)
            } finally {
                _progress.value = null
            }
        }
    }

    fun cancel() { job?.cancel() }
}

data class HeavyApp(val app: InstalledApp, val usage: AppUsage)

class OptimizeViewModel(private val c: AppContainer) : ViewModel() {
    private val _plan = MutableStateFlow<List<PlanItem>>(emptyList())
    val plan = _plan.asStateFlow()
    private val _reports = MutableStateFlow<Map<TweakId, TweakReport>>(emptyMap())
    val reports = _reports.asStateFlow()
    private val _busy = MutableStateFlow<TweakId?>(null)
    val busy = _busy.asStateFlow()
    private val _restored = MutableStateFlow<RestoreReport?>(null)
    val restored = _restored.asStateFlow()
    private val _usage = MutableStateFlow<List<HeavyApp>?>(null)
    /** Null when usage access is missing. */
    val usage = _usage.asStateFlow()
    private val _targets = MutableStateFlow<List<InstalledApp>?>(null)
    val targets = _targets.asStateFlow()

    val outstanding: StateFlow<List<ChangeRow>> = c.database.changes().outstandingFlow().held(this, emptyList())
    val session = c.sessions.active
    val chosen = c.settings.flow.map { it.chosenApps }.held(this, emptySet())
    val vitals = c.vitals.map<Vitals, Vitals?> { it }.held(this, null)

    fun recheck() {
        viewModelScope.launch {
            _plan.value = readinessFor(c, GamingMode.PERFORMANCE, null).filter { it.id != TweakId.GAME_MODE } +
                PlanItem(TweakId.BATTERY_SAVER, c.engine.readiness(TweakId.BATTERY_SAVER, manualContext(TweakId.BATTERY_SAVER)))
            _usage.value = withContext(Dispatchers.IO) {
                if (!c.usage.hasAccess()) null
                else c.usage.lastDay().mapNotNull { u -> c.catalog.find(u.packageName)?.let { HeavyApp(it, u) } }.take(8)
            }
        }
    }

    fun loadTargets() {
        viewModelScope.launch {
            c.catalog.refresh()
            _targets.value = withContext(Dispatchers.IO) {
                val guarded = c.policy.protectedPackages()
                c.catalog.apps.first().orEmpty().filter { c.policy.canTarget(it, guarded) }
            }
        }
    }

    fun toggleTarget(pkg: String, on: Boolean) {
        viewModelScope.launch {
            val now = c.settings.flow.first().chosenApps
            c.settings.setChosenApps(if (on) now + pkg else now - pkg)
        }
    }

    private suspend fun manualContext(id: TweakId) = TweakContext(
        if (id == TweakId.BATTERY_SAVER) GamingMode.BATTERY_SAVER else GamingMode.PERFORMANCE, null,
        c.settings.flow.first().chosenApps.toList(),
    )

    fun apply(id: TweakId) {
        if (_busy.value != null) return
        c.scope.launch {
            _busy.value = id
            _restored.value = null
            try {
                val r = c.engine.apply(id, manualContext(id), null)
                _reports.value += id to r
            } finally {
                _busy.value = null
            }
        }
    }

    fun restoreAll() {
        c.scope.launch {
            _restored.value = c.engine.restore()
            _reports.value = emptyMap()
            recheck()
        }
    }
}

class ShizukuViewModel(private val c: AppContainer) : ViewModel() {
    val status = c.shizuku.status
    fun refresh() = c.shizuku.refresh()
    fun request() = c.shizuku.requestPermission()
    fun reconnect() = c.shizuku.reconnect()
}

class HistoryViewModel(private val c: AppContainer) : ViewModel() {
    val sessions = c.database.sessions().history().map<List<SessionRow>, List<SessionRow>?> { it }.held(this, null)
    val changes = c.database.changes().recent().held(this, emptyList())
    fun clear() {
        viewModelScope.launch {
            c.database.sessions().clearHistory()
            c.database.changes().clearFinished()
        }
    }
}

class SettingsViewModel(private val c: AppContainer) : ViewModel() {
    val settings = c.settings.flow.held(this, SparkSettings())
    private val _log = MutableStateFlow("")
    val log = _log.asStateFlow()

    fun edit(block: suspend com.spark.optimizer.data.SettingsStore.() -> Unit) { viewModelScope.launch { c.settings.block() } }
    fun loadLog() { viewModelScope.launch(Dispatchers.IO) { _log.value = ErrorLog.read() } }
    fun clearLog() { viewModelScope.launch(Dispatchers.IO) { ErrorLog.clear(); _log.value = "" } }
}

fun Access.missingText() = when (this) {
    Access.SHIZUKU -> "Connect Shizuku to use this"
    Access.WRITE_SETTINGS -> "Allow SPARK to change system settings"
    Access.NOTIFICATION_POLICY -> "Allow Do Not Disturb access"
    Access.NONE -> ""
}
