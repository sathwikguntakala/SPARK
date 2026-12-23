package com.spark.optimizer

import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import com.spark.core.metric.Metric
import com.spark.core.parse.FrameSample
import com.spark.core.session.ThermalLevel
import com.spark.core.tweak.GamingMode
import com.spark.optimizer.data.GameProfile
import com.spark.optimizer.games.InstalledApp
import com.spark.optimizer.games.LibraryGame
import com.spark.optimizer.monitor.BatteryInfo
import com.spark.optimizer.monitor.CoreClock
import com.spark.optimizer.monitor.CpuLoad
import com.spark.optimizer.monitor.DisplayInfo
import com.spark.optimizer.monitor.MemoryInfo
import com.spark.optimizer.monitor.StorageInfo
import com.spark.optimizer.monitor.Vitals
import com.spark.optimizer.session.ActiveSession
import com.spark.optimizer.session.SessionPhase

/** Input for layout tests only. This file is in the test source set and never ships. */
object Samples {
    private const val GB = 1_073_741_824L
    private fun <T> real(v: T) = Metric.Available(v, "test")

    val vitals = Vitals(
        MemoryInfo(8 * GB, 3 * GB, 300_000_000, false, 2 * GB, 4 * GB, 3 * GB),
        BatteryInfo(real(78), real(33.4f), false, real(-420), real(4.02f)),
        real(ThermalLevel.NONE), real(0.42f), StorageInfo(128 * GB, 41 * GB), real(DisplayInfo(120f, listOf(60f, 90f, 120f))),
        real(CpuLoad(37f, List(8) { 20f + it * 6 })), real(List(8) { CoreClock(it, 900 + it * 200, 2800) }), false,
    )

    val bareVitals = vitals.copy(
        thermal = Metric.Unavailable("Thermal status needs Android 10 or later."),
        cpuLoad = Metric.Unavailable("Android hides this from apps. Connect Shizuku to read it."),
        clocks = Metric.Unavailable("This device does not let apps read core clocks."),
    )

    fun game(pkg: String, label: String, mode: GamingMode = GamingMode.PERFORMANCE, played: Long? = 1_790_000_000_000) =
        LibraryGame(InstalledApp(pkg, label, true, false), GameProfile(pkg, mode = mode.name, lastPlayedAt = played))

    val games = listOf(
        game("a.a", "Alto's Odyssey"), game("b.b", "Asphalt", GamingMode.EXTREME), game("c.c", "Mini Metro", GamingMode.BALANCED),
        game("d.d", "Stardew Valley", GamingMode.BATTERY_SAVER, null),
    )

    val session = ActiveSession(
        1, "a.a", "Alto's Odyssey", GamingMode.PERFORMANCE, 0, SessionPhase.PLAYING, emptyList(),
        frames = real(FrameSample(59.6f, 18f, 60)), thermal = ThermalLevel.NONE, batteryCelsius = 34.2f,
    )

    fun icon(pkg: String) = ImageBitmap(96, 96).also {
        Canvas(it).drawRect(0f, 0f, 96f, 96f, Paint().apply { color = Color.hsl((pkg.hashCode() * 47 % 360 + 360) % 360f, 0.4f, 0.45f) })
    }
}
