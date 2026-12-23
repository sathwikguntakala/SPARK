package com.spark.core.parse

/** Cumulative CPU time counters from one line of /proc/stat. */
data class CpuTimes(val total: Long, val idle: Long)

object ProcStatParser {
    /** Key -1 is the whole processor; 0..n are cores. */
    fun parse(text: String): Map<Int, CpuTimes> = buildMap {
        for (line in text.lineSequence()) {
            if (!line.startsWith("cpu")) continue
            val parts = line.trim().split(Regex("\\s+"))
            val id = if (parts[0] == "cpu") -1 else parts[0].drop(3).toIntOrNull() ?: continue
            // user nice system idle iowait irq softirq steal; guest time is already inside user.
            val n = parts.drop(1).take(8).mapNotNull { it.toLongOrNull() }
            if (n.size < 5) continue
            put(id, CpuTimes(total = n.sum(), idle = n[3] + n[4]))
        }
    }

    /** Busy share between two snapshots, 0..100, or null when no time has passed. */
    fun loadPercent(before: CpuTimes?, after: CpuTimes?): Float? {
        if (before == null || after == null) return null
        val total = after.total - before.total
        if (total <= 0) return null
        val idle = (after.idle - before.idle).coerceIn(0, total)
        return (total - idle) * 100f / total
    }
}

object MemInfoParser {
    /** Values in bytes. */
    fun parse(text: String): Map<String, Long> = text.lineSequence().mapNotNull { line ->
        val m = LINE.matchEntire(line.trim()) ?: return@mapNotNull null
        m.groupValues[1] to m.groupValues[2].toLong() * 1024
    }.toMap()

    private val LINE = Regex("([A-Za-z_()0-9]+):\\s+(\\d+)\\s+kB")
}

data class ProcessMemory(val pid: Int, val residentBytes: Long, val name: String)

object PsParser {
    fun parse(text: String): List<ProcessMemory> = text.lineSequence().drop(1).mapNotNull { line ->
        val p = line.trim().split(Regex("\\s+"), limit = 3)
        if (p.size < 3) return@mapNotNull null
        val pid = p[0].toIntOrNull() ?: return@mapNotNull null
        val rss = p[1].toLongOrNull() ?: return@mapNotNull null
        ProcessMemory(pid, rss * 1024, p[2])
    }.toList()

    /** Sums the processes of each package. "com.foo:remote" belongs to "com.foo". */
    fun byPackage(list: List<ProcessMemory>): Map<String, Long> =
        list.groupBy { it.name.substringBefore(':') }.mapValues { (_, v) -> v.sumOf { it.residentBytes } }
}

data class ThermalSensor(val name: String, val type: Int, val celsius: Float, val status: Int) {
    val typeLabel get() = TYPES[type] ?: "Sensor"

    private companion object {
        val TYPES = mapOf(
            0 to "CPU", 1 to "GPU", 2 to "Battery", 3 to "Skin", 4 to "USB port", 5 to "Power amplifier",
            6 to "Battery charge", 7 to "Battery voltage", 8 to "Battery current", 9 to "NPU",
        )
    }
}

object ThermalServiceParser {
    fun parse(text: String): List<ThermalSensor> {
        // Prefer live HAL readings: the cached block can be stale.
        val live = text.substringAfter("Current temperatures from HAL:", "")
            .substringBefore("Current cooling devices from HAL:")
        val sensors = read(live).ifEmpty { read(text) }
        // Types 7 and 8 are volts and amps, not degrees.
        return sensors.filter { it.type != 7 && it.type != 8 && it.celsius > -40f && it.celsius < 200f }
            .distinctBy { it.name }
    }

    private fun read(block: String) = ENTRY.findAll(block).mapNotNull { m ->
        val v = m.groupValues[1].toFloatOrNull() ?: return@mapNotNull null
        ThermalSensor(m.groupValues[3], m.groupValues[2].toInt(), v, m.groupValues[4].toInt())
    }.toList()

    private val ENTRY =
        Regex("Temperature\\{mValue=([-0-9.NaE]+), mType=(-?\\d+), mName=([^,}]*), mStatus=(\\d+)\\}")
}

data class FrameSample(val fps: Float, val slowestFrameMs: Float, val frames: Int)

object SurfaceFlingerParser {
    /** Layers that can carry the game's picture, most likely first. */
    fun candidateLayers(listing: String, pkg: String): List<String> = listing.lineSequence()
        .map { it.trim() }
        .map { if (it.startsWith("RequestedLayerState{")) it.substringAfter('{').substringBefore(" parentId=") else it }
        .filter { it.contains("$pkg/") }
        .filterNot { l -> IGNORED.any { l.startsWith(it) } || "ActivityRecord" in l }
        .distinct()
        .sortedByDescending { rank(it) }
        .toList()

    private val IGNORED = listOf("Background for", "Bounds for", "ActivityRecord", "Task", "InputSink", "Splash Screen")

    private fun rank(layer: String): Int {
        var r = 0
        if (layer.startsWith("SurfaceView")) r += 4
        if (layer.contains("(BLAST)")) r += 2
        if (layer.contains("#")) r += 1
        return r
    }

    /**
     * Reads frame presentation times and measures the rate over the last [windowNs] of them.
     * [nowNs] is CLOCK_MONOTONIC; a layer whose newest frame is older than two windows is stale.
     */
    fun measure(latency: String, nowNs: Long, windowNs: Long = 1_000_000_000L): FrameSample? {
        val presents = latency.lineSequence().drop(1).mapNotNull { line ->
            val p = line.trim().split(Regex("\\s+"))
            if (p.size != 3) null else p[1].toLongOrNull()
        }.filter { it > 0 && it != Long.MAX_VALUE }.distinct().sorted().toList()
        val last = presents.lastOrNull() ?: return null
        if (nowNs - last > 2 * windowNs) return null
        val window = presents.filter { it >= last - windowNs }
        if (window.size < 3) return null
        val gaps = window.zipWithNext { a, b -> b - a }
        val span = window.last() - window.first()
        if (span <= 0) return null
        return FrameSample(gaps.size * 1e9f / span, gaps.max() / 1e6f, gaps.size)
    }
}

data class GameModes(val current: String?, val available: Set<String>)

object GameModeParser {
    fun parse(text: String): GameModes {
        val available = Regex("available game modes: \\[([^]]*)]").find(text)?.groupValues?.get(1)
            ?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }?.toSet().orEmpty()
        val current = Regex("current mode: ([a-z]+)").find(text)?.groupValues?.get(1)
        return GameModes(current, available)
    }
}

data class PingSummary(
    val sent: Int,
    val received: Int,
    val minMs: Float?,
    val avgMs: Float?,
    val maxMs: Float?,
) {
    val lossPercent get() = if (sent == 0) 0f else (sent - received) * 100f / sent
}

object PingParser {
    fun parse(text: String): PingSummary? {
        val counts = Regex("(\\d+) packets transmitted, (\\d+) (?:packets )?received").find(text) ?: return null
        val rtt = Regex("= ([0-9.]+)/([0-9.]+)/([0-9.]+)").find(text)?.groupValues
        return PingSummary(
            counts.groupValues[1].toInt(), counts.groupValues[2].toInt(),
            rtt?.get(1)?.toFloatOrNull(), rtt?.get(2)?.toFloatOrNull(), rtt?.get(3)?.toFloatOrNull(),
        )
    }
}

object HostValidator {
    private val HOST = Regex("[A-Za-z0-9]([A-Za-z0-9-]{0,61}[A-Za-z0-9])?(\\.[A-Za-z0-9]([A-Za-z0-9-]{0,61}[A-Za-z0-9])?)*")

    /** Accepts a host name or IPv4 address, nothing that could be read as an option or a URL. */
    fun clean(input: String): String? = input.trim().takeIf { it.length in 1..253 && HOST.matches(it) }
}
