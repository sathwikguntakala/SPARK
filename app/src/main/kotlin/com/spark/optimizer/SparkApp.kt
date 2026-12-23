package com.spark.optimizer

import android.app.Application
import android.content.Context
import com.spark.core.tweak.OptimizationEngine
import com.spark.optimizer.data.RoomJournal
import com.spark.optimizer.data.SettingsStore
import com.spark.optimizer.data.SparkDatabase
import com.spark.optimizer.data.ThermalSample
import com.spark.optimizer.games.AppCatalog
import com.spark.optimizer.games.AppPolicy
import com.spark.optimizer.games.GameLibrary
import com.spark.optimizer.games.UsageReader
import com.spark.optimizer.monitor.DeviceMonitor
import com.spark.optimizer.monitor.Vitals
import com.spark.optimizer.network.NetworkMonitor
import com.spark.optimizer.session.SessionController
import com.spark.optimizer.shizuku.ShizukuBridge
import com.spark.optimizer.tweaks.buildHandlers
import com.spark.optimizer.util.ErrorLog
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.launch

class SparkApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        ErrorLog.install(this)
        container = AppContainer(this)
        container.start()
    }
}

/** Hand-written dependency graph. One place, no annotation processing, nothing to configure. */
class AppContainer(context: Context) {
    val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Main.immediate + CoroutineExceptionHandler { _, e -> ErrorLog.add("Background work", e) },
    )
    val database = SparkDatabase.open(context)
    val settings = SettingsStore(context)
    val shizuku = ShizukuBridge(context, scope)
    val monitor = DeviceMonitor(context, shizuku)
    val catalog = AppCatalog(context)
    val policy = AppPolicy(context)
    val usage = UsageReader(context)
    val library = GameLibrary(catalog, database.profiles())
    val network = NetworkMonitor(context)
    val engine = buildHandlers(context, shizuku, monitor, catalog, policy).let { (handlers, actions) ->
        OptimizationEngine(handlers, actions, RoomJournal(database.changes()))
    }
    val sessions = SessionController(context, scope, database, engine, monitor, usage, library, settings)

    /**
     * One polling loop shared by every screen. It stops two seconds after the last screen
     * stops collecting, so nothing is read while SPARK is in the background.
     */
    val vitals: SharedFlow<Vitals> = flow {
        var tick = 0
        while (true) {
            val v = monitor.vitals()
            emit(v)
            if (tick++ % 10 == 0) {
                database.thermal().insert(
                    ThermalSample(System.currentTimeMillis(), v.battery.celsius.valueOrNull(), v.thermal.valueOrNull()?.code),
                )
            }
            delay(1_500)
        }
    }.shareIn(scope, SharingStarted.WhileSubscribed(2_000), replay = 1)

    fun start() {
        shizuku.start()
        scope.launch {
            // Give a restarted session service the first chance to pick up an open session.
            delay(1_500)
            sessions.closeOrphans()
            database.thermal().prune(System.currentTimeMillis() - THERMAL_HISTORY_MS)
        }
    }

    private companion object { const val THERMAL_HISTORY_MS = 7 * 24 * 60 * 60 * 1000L }
}
