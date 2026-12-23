package com.spark.optimizer.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.spark.core.metric.Metric
import com.spark.core.metric.map
import com.spark.core.parse.FrameSample
import com.spark.core.parse.HostValidator
import com.spark.core.parse.ThermalSensor
import com.spark.core.session.ThermalLevel
import com.spark.optimizer.R
import com.spark.optimizer.data.ThermalSample
import com.spark.optimizer.games.InstalledApp
import com.spark.optimizer.network.NetworkMonitor
import com.spark.optimizer.network.NetworkStatus
import com.spark.optimizer.network.ProbeResult
import com.spark.optimizer.ui.MonitorState
import com.spark.optimizer.ui.design.*


private val WAITING = Metric.Unavailable("Reading.")

@Composable
fun PerformanceScreen(state: MonitorState, gpu: Metric<Float>, frames: Metric<FrameSample>, open: (Dest) -> Unit, connectShizuku: () -> Unit) = Page(
    "Live performance", bottomSpace = NavBarSpace + 20.dp,
) {
    val v = state.vitals
    val load = v?.cpuLoad ?: WAITING
    item {
        GlassPanel(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val total = load.valueOrNull()?.total
                Dial(total?.div(100f), "CPU load ${total?.let(::percent) ?: "unavailable"}", Modifier.size(150.dp)) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        if (total != null) AnimatedNumber(total, { percent(it) }, MaterialTheme.typography.displaySmall)
                        else Text("No data", style = MaterialTheme.typography.titleMedium, color = Spark.Grey)
                        Text("CPU load", style = MaterialTheme.typography.labelSmall, color = Spark.Grey)
                    }
                }
                Column(Modifier.padding(start = 18.dp), Arrangement.spacedBy(12.dp)) {
                    if (total == null) {
                        Note(load.reasonOrNull().orEmpty())
                        if (load.reasonOrNull()?.contains("Shizuku") == true) GhostButton("Connect Shizuku", connectShizuku)
                    } else {
                        Reading("Busiest core", load.map { l -> l.cores.filterNotNull().maxOrNull() ?: 0f }) { percent(it) }
                        Reading("Cores", load) { "${it.cores.size}" }
                    }
                }
            }
            if (state.cpu.size > 1) {
                Trace(state.cpu, 0f, 100f, "CPU load over the last ${state.cpu.size * 3 / 2} seconds, 0 to 100 percent", Modifier.fillMaxWidth().height(72.dp).padding(top = 14.dp))
            }
        }
    }
    item {
        GlassPanel(Modifier.fillMaxWidth()) {
            Text("Frame rate", style = MaterialTheme.typography.titleMedium)
            Note("The display can refresh faster than a game draws, so these are separate readings.", Modifier.padding(top = 2.dp, bottom = 16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Reading("Game, measured", frames, Modifier.weight(1f)) { "${Math.round(it.fps)} FPS" }
                Column(Modifier.weight(1f)) {
                    Reading("Display, now", v?.display ?: WAITING) { "${Math.round(it.currentHz)} Hz" }
                    v?.display?.valueOrNull()?.let { d -> Note("Supports ${d.supportedHz.joinToString { "${Math.round(it)}" }} Hz") }
                }
            }
        }
    }
    item {
        GlassPanel(Modifier.fillMaxWidth()) {
            Text("Core clocks", style = MaterialTheme.typography.titleMedium)
            when (val c = v?.clocks ?: WAITING) {
                is Metric.Unavailable -> Note(c.reason, Modifier.padding(top = 4.dp))
                is Metric.Available -> Column(Modifier.padding(top = 12.dp), Arrangement.spacedBy(10.dp)) {
                    c.value.forEach { k ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("${k.core}", Modifier.width(20.dp), style = MaterialTheme.typography.labelMedium, color = Spark.Grey)
                            if (k.maxMhz != null) Meter(k.mhz / k.maxMhz.toFloat(), Modifier.weight(1f)) else Box(Modifier.weight(1f))
                            Text("${k.mhz} MHz", Modifier.width(84.dp), style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.End)
                        }
                    }
                }
            }
            Hairline(Modifier.padding(vertical = 14.dp))
            Reading("GPU load", gpu) { percent(it) }
        }
    }
    item {
        GlassPanel(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = 18.dp, vertical = 6.dp)) {
            LinkRow("Memory", { open(Dest.MEMORY) }, icon = R.drawable.ic_memory_stick, value = v?.let { percent(it.memory.usedPercent) })
            Hairline()
            LinkRow("Heat", { open(Dest.THERMAL) }, icon = R.drawable.ic_thermometer, value = v?.thermal?.valueOrNull()?.title)
            Hairline()
            LinkRow("Network", { open(Dest.NETWORK) }, icon = R.drawable.ic_wifi)
        }
    }
}

@Composable
fun ThermalScreen(state: MonitorState, sensors: Metric<List<ThermalSensor>>, history: List<ThermalSample>, onBack: () -> Unit) = Page("Heat", onBack) {
    val v = state.vitals
    val level = v?.thermal?.valueOrNull()
    val tint = thermalColor(level)
    item {
        GlassPanel(Modifier.fillMaxWidth(), tint = tint) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val t = v?.battery?.celsius?.valueOrNull()
                Dial(t?.let { (it - 15f) / 40f }, "Battery temperature ${t?.let(::celsius) ?: "unavailable"}", Modifier.size(150.dp), tint) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        if (t != null) AnimatedNumber(t, { celsius(it) }, MaterialTheme.typography.headlineMedium) else Text("No data", style = MaterialTheme.typography.titleMedium, color = Spark.Grey)
                        Text("Battery", style = MaterialTheme.typography.labelSmall, color = Spark.Grey)
                    }
                }
                Column(Modifier.padding(start = 18.dp)) {
                    Reading("Heat status", v?.thermal ?: WAITING, color = tint) { it.title }
                    level?.let { Note(it.advice, Modifier.padding(top = 4.dp)) }
                }
            }
        }
    }
    item {
        GlassPanel(Modifier.fillMaxWidth()) {
            Reading("Thermal headroom, next 10 seconds", v?.headroom ?: WAITING) { "%.2f".format(it) }
            if (v?.headroom is Metric.Available) Note("At 1.00 Android starts severe limiting. Lower is cooler.", Modifier.padding(top = 2.dp))
        }
    }
    item {
        GlassPanel(Modifier.fillMaxWidth()) {
            Text("Battery temperature, last 24 hours", style = MaterialTheme.typography.titleMedium)
            val points = history.mapNotNull { it.batteryCelsius }
            if (points.size < 2) Note("SPARK records this while it is open or a session is running.", Modifier.padding(top = 4.dp))
            else {
                // Average neighbours so a long history fits the width.
                val shown = points.chunked((points.size + 119) / 120) { it.average().toFloat() }
                Trace(shown, 15f, 55f, "Battery temperature history from 15 to 55 degrees", Modifier.fillMaxWidth().height(110.dp).padding(top = 14.dp), tint, shown.size.coerceAtLeast(2))
                Note("Lowest ${celsius(points.min())}, highest ${celsius(points.max())}. Scale 15 to 55°C. Gaps in time are not shown.", Modifier.padding(top = 10.dp))
            }
        }
    }
    item {
        GlassPanel(Modifier.fillMaxWidth()) {
            Text("Sensors", style = MaterialTheme.typography.titleMedium)
            when (sensors) {
                is Metric.Unavailable -> Note(sensors.reason, Modifier.padding(top = 4.dp))
                is Metric.Available -> Column(Modifier.padding(top = 10.dp), Arrangement.spacedBy(10.dp)) {
                    sensors.value.take(16).forEach { s ->
                        Row {
                            Text(s.typeLabel, Modifier.width(120.dp), style = MaterialTheme.typography.titleSmall)
                            Note(s.name, Modifier.weight(1f))
                            Text(celsius(s.celsius), style = MaterialTheme.typography.titleSmall, color = thermalColor(ThermalLevel.of(s.status)))
                        }
                    }
                }
            }
        }
    }
    item { SectionTitle("Cooling down") }
    item {
        GlassPanel(Modifier.fillMaxWidth()) {
            listOf(
                "Lower the game's graphics quality or frame rate first. It makes the most difference.",
                "Take the case off and keep the phone out of the sun.",
                "Avoid charging while you play.",
                "Turn the screen brightness down.",
            ).forEachIndexed { i, t -> StatusLine(R.drawable.ic_wind, t, Spark.Neon, Modifier.padding(top = if (i > 0) 12.dp else 0.dp)) }
            Note("SPARK never changes Android's heat protection. It is there to protect the battery and the processor.", Modifier.padding(top = 16.dp))
        }
    }
}

@Composable
fun MemoryScreen(state: MonitorState, apps: Metric<List<Pair<InstalledApp, Long>>>, onBack: () -> Unit, chooseApps: () -> Unit, connectShizuku: () -> Unit, loadIcon: suspend (String) -> ImageBitmap?) = Page("Memory", onBack) {
    val m = state.vitals?.memory
    item {
        GlassPanel(Modifier.fillMaxWidth(), tint = if (m?.low == true) Spark.Amber else Spark.Neon) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Dial(m?.usedPercent?.div(100f), "Memory used ${m?.usedPercent?.let(::percent) ?: ""}", Modifier.size(150.dp)) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        if (m != null) AnimatedNumber(m.usedPercent, { percent(it) }, MaterialTheme.typography.displaySmall)
                        Text("Used", style = MaterialTheme.typography.labelSmall, color = Spark.Grey)
                    }
                }
                if (m != null) Column(Modifier.padding(start = 18.dp), Arrangement.spacedBy(12.dp)) {
                    Reading("Available", Metric.Available(m.availableBytes, "")) { gigabytes(it) }
                    Reading("Total", Metric.Available(m.totalBytes, "")) { gigabytes(it) }
                }
            }
            if (state.memory.size > 1) Trace(state.memory, 0f, 100f, "Memory used over the last ${state.memory.size * 3 / 2} seconds, 0 to 100 percent", Modifier.fillMaxWidth().height(72.dp).padding(top = 14.dp))
        }
    }
    if (m != null) item {
        GlassPanel(Modifier.fillMaxWidth()) {
            StatusLine(
                if (m.low) R.drawable.ic_triangle_alert else R.drawable.ic_circle_check,
                if (m.low) "Android reports low memory and is closing background apps." else "No memory pressure. Android starts closing apps when less than ${megabytes(m.thresholdBytes)} is available.",
                if (m.low) Spark.Amber else Spark.Neon,
            )
            FlowRow(Modifier.padding(top = 16.dp), Arrangement.spacedBy(28.dp), Arrangement.spacedBy(12.dp)) {
                m.cachedBytes?.let { b -> Reading("File cache", Metric.Available(b, "")) { megabytes(it) } }
                val total = m.swapTotalBytes; val free = m.swapFreeBytes
                if (total != null && free != null && total > 0) Reading("Swap used", Metric.Available(total - free, "")) { "${megabytes(it)} of ${megabytes(total)}" }
            }
            Note("Cached memory is not wasted. Android gives it back when a game asks for it.", Modifier.padding(top = 14.dp))
        }
    }
    item { SectionTitle("Memory by app") }
    when (apps) {
        is Metric.Unavailable -> item {
            Note(apps.reason)
            if ("Shizuku" in apps.reason) GhostButton("Connect Shizuku", connectShizuku, Modifier.padding(top = 12.dp))
        }
        is Metric.Available -> {
            item { Note("Memory shared between apps is counted for each of them, so the sum is higher than the total.") }
            items(apps.value, key = { it.first.packageName }) { (a, b) ->
                AppRow(a, loadIcon, Modifier.animateItem()) { Text(megabytes(b), style = MaterialTheme.typography.titleSmall) }
            }
        }
    }
    item { GhostButton("Choose apps to close before games", chooseApps, Modifier.fillMaxWidth(), icon = R.drawable.ic_layers) }
}

@Composable
fun NetworkScreen(status: NetworkStatus, savedHost: String?, progress: Int?, result: ProbeResult?, onTest: (String) -> Unit, onCancel: () -> Unit, onBack: () -> Unit) {
    var host by rememberSaveable(savedHost) { mutableStateOf(savedHost.orEmpty()) }
    val valid = HostValidator.clean(host) != null
    Page("Network", onBack) {
        item {
            GlassPanel(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SparkIcon(if (status.type == "Mobile data") R.drawable.ic_signal else R.drawable.ic_wifi, tint = if (status.connected) Spark.Neon else Spark.Grey, size = 30.dp)
                    Column(Modifier.padding(start = 16.dp)) {
                        Text(status.type, style = MaterialTheme.typography.headlineSmall)
                        Note(
                            when {
                                !status.connected -> "Android reports no active network."
                                !status.validated -> "Connected, but Android could not confirm internet access."
                                else -> listOfNotNull("Internet access confirmed", if (status.metered) "metered" else null, if (status.vpn) "through a VPN" else null).joinToString(", ")
                            },
                        )
                    }
                }
                Row(Modifier.padding(top = 18.dp), Arrangement.spacedBy(16.dp)) {
                    Reading("Signal", status.signalDbm, Modifier.weight(1f)) { "$it dBm" }
                    Reading("Link estimate", status.linkDownMbps, Modifier.weight(1f)) { "${Math.round(it)} Mbps" }
                }
                Note("The link estimate is Android's own figure, not a speed test.", Modifier.padding(top = 12.dp))
            }
        }
        item { SectionTitle("Latency test") }
        item {
            Column {
                SparkField(host, { host = it }, "Host name or IPv4 address", icon = R.drawable.ic_globe, keyboard = KeyboardType.Uri, action = ImeAction.Go, onAction = { if (valid && progress == null) onTest(host) })
                if (host.isNotEmpty() && !valid) Note("Enter only a host name, such as example.com.", Modifier.padding(start = 18.dp, top = 8.dp), Spark.Amber)
                Note("Sends ${NetworkMonitor.PROBES} probes to this host. It is not your game's server, and SPARK cannot lower a game's ping.", Modifier.padding(top = 12.dp))
            }
        }
        item {
            if (progress == null) PrimaryButton("Test latency", { onTest(host) }, Modifier.fillMaxWidth(), valid)
            else Column {
                Note("$progress of ${NetworkMonitor.PROBES} probes sent")
                Meter(progress / NetworkMonitor.PROBES.toFloat(), Modifier.padding(vertical = 12.dp))
                GhostButton("Cancel", onCancel, Modifier.fillMaxWidth())
            }
        }
        when (result) {
            is ProbeResult.Failed -> item { GlassPanel(Modifier.fillMaxWidth(), tint = Spark.Red) { StatusLine(R.drawable.ic_circle_x, result.message, Spark.Red) } }
            is ProbeResult.Done -> item {
                val s = result.summary
                GlassPanel(Modifier.fillMaxWidth()) {
                    Text(result.host, style = MaterialTheme.typography.titleMedium)
                    Note(result.method.label)
                    Row(Modifier.padding(top = 14.dp), Arrangement.spacedBy(16.dp)) {
                        val none = Metric.Unavailable("No reply")
                        Reading("Average", s.avgMs?.let { Metric.Available(it, "") } ?: none, Modifier.weight(1f)) { "%.0f ms".format(it) }
                        Reading("Best to worst", s.minMs?.let { Metric.Available(it to (s.maxMs ?: it), "") } ?: none, Modifier.weight(1.3f)) { "%.0f to %.0f ms".format(it.first, it.second) }
                    }
                    Hairline(Modifier.padding(vertical = 14.dp))
                    Text("${s.received} of ${s.sent} answered, ${percent(s.lossPercent)} lost", style = MaterialTheme.typography.titleSmall, color = if (s.received < s.sent) Spark.Amber else Spark.White)
                }
            }
            null -> Unit
        }
    }
}
