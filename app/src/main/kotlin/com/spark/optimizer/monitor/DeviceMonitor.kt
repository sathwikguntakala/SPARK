package com.spark.optimizer.monitor

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.display.DisplayManager
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.os.StatFs
import android.os.SystemClock
import android.view.Display
import com.spark.core.metric.Metric
import com.spark.core.metric.metricOf
import com.spark.core.parse.CpuTimes
import com.spark.core.parse.FrameSample
import com.spark.core.parse.MemInfoParser
import com.spark.core.parse.ProcStatParser
import com.spark.core.parse.PsParser
import com.spark.core.parse.SurfaceFlingerParser
import com.spark.core.parse.ThermalSensor
import com.spark.core.parse.ThermalServiceParser
import com.spark.core.session.DeviceSnapshot
import com.spark.core.session.ThermalLevel
import com.spark.core.shell.PrivilegedShell
import com.spark.core.shell.ShellOp
import com.spark.core.shell.run
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class MemoryInfo(
    val totalBytes: Long, val availableBytes: Long, val thresholdBytes: Long, val low: Boolean,
    val cachedBytes: Long?, val swapTotalBytes: Long?, val swapFreeBytes: Long?,
) {
    val usedBytes get() = totalBytes - availableBytes
    val usedPercent get() = usedBytes * 100f / totalBytes
}

data class BatteryInfo(
    val percent: Metric<Int>, val celsius: Metric<Float>, val charging: Boolean,
    val milliAmps: Metric<Int>, val volts: Metric<Float>,
)

data class StorageInfo(val totalBytes: Long, val freeBytes: Long) {
    val usedPercent get() = (totalBytes - freeBytes) * 100f / totalBytes
}

data class DisplayInfo(val currentHz: Float, val supportedHz: List<Float>) {
    val maxHz get() = supportedHz.max()
}

data class CpuLoad(val total: Float, val cores: List<Float?>)
data class CoreClock(val core: Int, val mhz: Int, val maxMhz: Int?)

/** Everything the instrument screens show, read at one moment. */
data class Vitals(
    val memory: MemoryInfo,
    val battery: BatteryInfo,
    val thermal: Metric<ThermalLevel>,
    val headroom: Metric<Float>,
    val storage: StorageInfo,
    val display: Metric<DisplayInfo>,
    val cpuLoad: Metric<CpuLoad>,
    val clocks: Metric<List<CoreClock>>,
    val powerSave: Boolean,
) {
    fun snapshot() = DeviceSnapshot(
        thermal.valueOrNull(), battery.percent.valueOrNull(), battery.celsius.valueOrNull(),
        battery.charging, memory.low, powerSave,
    )
}

const val NEEDS_SHIZUKU = "Android hides this from apps. Connect Shizuku to read it."

class DeviceMonitor(private val context: Context, private val shell: PrivilegedShell) {
    private val activityManager = context.getSystemService(ActivityManager::class.java)
    private val powerManager = context.getSystemService(PowerManager::class.java)
    private val batteryManager = context.getSystemService(BatteryManager::class.java)
    private val displayManager = context.getSystemService(DisplayManager::class.java)

    private var lastCpu: Map<Int, CpuTimes>? = null
    private var lastHeadroom: Pair<Long, Float>? = null

    suspend fun vitals(): Vitals = withContext(Dispatchers.IO) {
        Vitals(
            memory(), battery(), thermal(), headroom(), storage(), display(), cpuLoad(), clocks(),
            powerManager.isPowerSaveMode,
        )
    }

    suspend fun snapshot(): DeviceSnapshot = withContext(Dispatchers.IO) {
        val b = battery()
        DeviceSnapshot(
            thermal().valueOrNull(), b.percent.valueOrNull(), b.celsius.valueOrNull(), b.charging,
            memory().low, powerManager.isPowerSaveMode,
        )
    }

    fun memory(): MemoryInfo {
        val mi = ActivityManager.MemoryInfo().also(activityManager::getMemoryInfo)
        val extra = runCatching { MemInfoParser.parse(File("/proc/meminfo").readText()) }.getOrDefault(emptyMap())
        return MemoryInfo(
            mi.totalMem, mi.availMem, mi.threshold, mi.lowMemory,
            extra["Cached"], extra["SwapTotal"], extra["SwapFree"],
        )
    }

    fun battery(): BatteryInfo {
        val i = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = i?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = i?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val temp = i?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE) ?: Int.MIN_VALUE
        val volt = i?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) ?: 0
        val micro = batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        val source = "BatteryManager"
        return BatteryInfo(
            percent = metricOf(if (level >= 0 && scale > 0) level * 100 / scale else null, source, NOT_REPORTED),
            // Zero or below 0 V is what devices send when the sensor is missing.
            celsius = metricOf(if (temp != Int.MIN_VALUE && temp != 0) temp / 10f else null, source, NOT_REPORTED),
            charging = (i?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0,
            // The unit is microamps by contract, but some devices report milliamps, which cannot be told apart
            // reliably below this range. Such readings are reported as unavailable instead of guessed.
            milliAmps = metricOf(
                if (micro != Int.MIN_VALUE && kotlin.math.abs(micro) in 10_000..20_000_000) micro / 1000 else null,
                source, NOT_REPORTED,
            ),
            volts = metricOf(if (volt in 2000..20000) volt / 1000f else null, source, NOT_REPORTED),
        )
    }

    fun thermal(): Metric<ThermalLevel> =
        if (Build.VERSION.SDK_INT >= 29) {
            Metric.Available(ThermalLevel.of(powerManager.currentThermalStatus), "PowerManager")
        } else {
            Metric.Unavailable("Thermal status needs Android 10 or later.")
        }

    /** Forecast for 10 seconds ahead; 1.0 is the point where severe throttling starts. */
    private fun headroom(): Metric<Float> {
        if (Build.VERSION.SDK_INT < 30) return Metric.Unavailable("Thermal headroom needs Android 11 or later.")
        val now = SystemClock.elapsedRealtime()
        val cached = lastHeadroom?.takeIf { now - it.first < HEADROOM_INTERVAL_MS }
        val v = cached?.second ?: powerManager.getThermalHeadroom(10).also { lastHeadroom = now to it }
        return metricOf(v.takeIf { !it.isNaN() && it >= 0f }, "PowerManager", NOT_REPORTED)
    }

    fun storage(): StorageInfo {
        val s = StatFs(Environment.getDataDirectory().path)
        return StorageInfo(s.totalBytes, s.availableBytes)
    }

    fun display(): Metric<DisplayInfo> {
        val d = displayManager.getDisplay(Display.DEFAULT_DISPLAY) ?: return Metric.Unavailable(NOT_REPORTED)
        val rates = d.supportedModes.map { it.refreshRate }.distinctBy { Math.round(it) }.sorted()
        return Metric.Available(DisplayInfo(d.refreshRate, rates.ifEmpty { listOf(d.refreshRate) }), "Display")
    }

    /** Whole-system load. Blocked for apps since Android 8, so it only exists through Shizuku. */
    suspend fun cpuLoad(): Metric<CpuLoad> {
        if (!shell.isReady) { lastCpu = null; return Metric.Unavailable(NEEDS_SHIZUKU) }
        val r = shell.run(ShellOp.READ_PROC_STAT)?.takeIf { it.ok } ?: return Metric.Unavailable("The reading failed.")
        val now = ProcStatParser.parse(r.stdout)
        val before = lastCpu
        lastCpu = now
        val total = ProcStatParser.loadPercent(before?.get(-1), now[-1])
            ?: return Metric.Unavailable("Taking the first reading.")
        val cores = (0..(now.keys.maxOrNull() ?: -1)).map { ProcStatParser.loadPercent(before?.get(it), now[it]) }
        return Metric.Available(CpuLoad(total, cores), "/proc/stat through Shizuku")
    }

    private fun clocks(): Metric<List<CoreClock>> {
        val list = (0 until Runtime.getRuntime().availableProcessors()).mapNotNull { c ->
            val dir = "/sys/devices/system/cpu/cpu$c/cpufreq"
            val khz = readInt("$dir/scaling_cur_freq")?.takeIf { it >= 1000 } ?: return@mapNotNull null
            CoreClock(c, khz / 1000, readInt("$dir/cpuinfo_max_freq")?.takeIf { it >= 1000 }?.div(1000))
        }
        return metricOf(list.ifEmpty { null }, "cpufreq", "This device does not let apps read core clocks.")
    }

    private fun readInt(path: String) = runCatching { File(path).readText().trim().toInt() }.getOrNull()

    suspend fun gpuLoad(): Metric<Float> {
        if (!shell.isReady) return Metric.Unavailable(NEEDS_SHIZUKU)
        val r = shell.run(ShellOp.READ_GPU_BUSY)?.takeIf { it.ok }
        val v = r?.stdout?.trim()?.removeSuffix("%")?.trim()?.toFloatOrNull()
        return metricOf(v?.takeIf { it in 0f..100f }, "Adreno driver through Shizuku", "This GPU does not publish its load.")
    }

    suspend fun sensors(): Metric<List<ThermalSensor>> {
        if (Build.VERSION.SDK_INT < 29) return Metric.Unavailable("Sensor readings need Android 10 or later.")
        if (!shell.isReady) return Metric.Unavailable(NEEDS_SHIZUKU)
        val r = shell.run(ShellOp.THERMAL_DUMP)?.takeIf { it.ok }
        return metricOf(
            r?.let { ThermalServiceParser.parse(it.stdout) }?.ifEmpty { null },
            "Thermal service through Shizuku", "This device does not publish its sensors.",
        )
    }

    /** Memory held by each package's processes. Includes pages shared between processes. */
    suspend fun memoryByPackage(): Metric<Map<String, Long>> {
        if (!shell.isReady) return Metric.Unavailable(NEEDS_SHIZUKU)
        val r = shell.run(ShellOp.LIST_PROCESSES)?.takeIf { it.ok }
        return metricOf(
            r?.let { PsParser.byPackage(PsParser.parse(it.stdout)) }?.ifEmpty { null },
            "Process list through Shizuku", "The reading failed.",
        )
    }

    /** Frame rate of another app, measured from its real frame times in the system compositor. */
    suspend fun frames(pkg: String): Metric<FrameSample> {
        if (!shell.isReady) return Metric.Unavailable(NEEDS_SHIZUKU)
        val listing = shell.run(ShellOp.LIST_LAYERS)?.takeIf { it.ok } ?: return Metric.Unavailable("The reading failed.")
        for (layer in SurfaceFlingerParser.candidateLayers(listing.stdout, pkg).take(4)) {
            val r = shell.run(ShellOp.LAYER_LATENCY, layer)?.takeIf { it.ok } ?: continue
            val s = SurfaceFlingerParser.measure(r.stdout, System.nanoTime()) ?: continue
            return Metric.Available(s, "SurfaceFlinger frame times")
        }
        return Metric.Unavailable("No recent frames from this game.")
    }

    /** True or false when known, null when there is no way to tell. */
    suspend fun isRunning(pkg: String): Boolean? {
        if (!shell.isReady) return null
        val r = shell.run(ShellOp.PROCESS_ID, pkg) ?: return null
        // pidof exits with 1 and prints nothing when there is no such process.
        return when {
            r.stdout.isNotBlank() -> true
            r.exitCode == 1 && r.stderr.isBlank() -> false
            else -> null
        }
    }

    private companion object {
        const val NOT_REPORTED = "This device does not report it."
        const val HEADROOM_INTERVAL_MS = 10_000L
    }
}
