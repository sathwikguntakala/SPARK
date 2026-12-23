package com.spark.optimizer.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.spark.core.metric.Metric
import com.spark.core.metric.map
import com.spark.core.session.Readout
import com.spark.core.session.SafetyRules
import com.spark.core.session.ThermalLevel
import com.spark.optimizer.R
import com.spark.optimizer.games.LibraryGame
import com.spark.optimizer.monitor.Vitals
import com.spark.optimizer.session.ActiveSession
import com.spark.optimizer.session.SessionSummary
import com.spark.optimizer.ui.design.AnimatedNumber
import com.spark.optimizer.ui.design.AppIcon
import com.spark.optimizer.ui.design.GhostButton
import com.spark.optimizer.ui.design.GlassPanel
import com.spark.optimizer.ui.design.Hairline
import com.spark.optimizer.ui.design.IconAction
import com.spark.optimizer.ui.design.LocalMotion
import com.spark.optimizer.ui.design.NavBarSpace
import com.spark.optimizer.ui.design.Note
import com.spark.optimizer.ui.design.PrimaryButton
import com.spark.optimizer.ui.design.Reactor
import com.spark.optimizer.ui.design.ReactorRing
import com.spark.optimizer.ui.design.SectionTitle
import com.spark.optimizer.ui.design.Spark
import com.spark.optimizer.ui.design.SparkIcon

data class CockpitState(
    val vitals: Vitals?,
    val session: ActiveSession? = null,
    val summary: SessionSummary? = null,
    val games: List<LibraryGame>? = null,
    val leftovers: Int = 0,
    val restoring: Boolean = false,
    val needShizuku: Int = 0,
)

enum class Dest { PERFORMANCE, THERMAL, MEMORY, NETWORK, STORAGE, SETTINGS, LIBRARY }

class CockpitActions(
    val open: (Dest) -> Unit = {},
    val openGame: (String) -> Unit = {},
    val restore: () -> Unit = {},
    val dismissSummary: () -> Unit = {},
    val loadIcon: suspend (String) -> ImageBitmap? = { null },
    val connectShizuku: () -> Unit = {},
)

private val MemoryColor = Spark.Neon
private val BatteryColor = Spark.Emerald
private val CpuColor = Spark.White

@Composable
fun CockpitScreen(state: CockpitState, actions: CockpitActions) = BoxWithConstraints(
    Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
) {
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + NavBarSpace + 12.dp
    if (maxWidth > 700.dp && maxWidth > maxHeight) {
        // Landscape: the reactor stays in place and the instruments scroll beside it.
        Row(Modifier.fillMaxSize().padding(top = top)) {
            Column(Modifier.weight(1f).fillMaxHeight().padding(bottom = 12.dp), Arrangement.Center, Alignment.CenterHorizontally) {
                Core(state, Modifier.weight(1f, fill = false).padding(12.dp))
                Legend(state.vitals)
            }
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(end = 20.dp, bottom = bottom), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                item { Header(state, actions) }
                instruments(state, actions)
            }
        }
    } else {
        LazyColumn(
            Modifier.widthIn(max = 680.dp).fillMaxSize().align(Alignment.TopCenter),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = top, bottom = bottom),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            item { Header(state, actions) }
            item { Core(state, Modifier.widthIn(max = 420.dp).fillMaxWidth()) }
            item { Legend(state.vitals) }
            instruments(state, actions)
        }
    }
}

@Composable
private fun Header(state: CockpitState, actions: CockpitActions) = Row(
    Modifier.fillMaxWidth().height(60.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Text("SPARK", style = MaterialTheme.typography.headlineSmall, letterSpacing = 6.sp)
    Spacer(Modifier.weight(1f))
    state.vitals?.let { v ->
        val r = SafetyRules.readout(v.snapshot())
        val tint = when (r) {
            Readout.LIMITED -> Spark.Red
            Readout.READY -> Spark.Neon
            else -> Spark.Amber
        }
        Box(Modifier.size(7.dp).clip(CircleShape).background(tint))
        Text(r.title, Modifier.padding(start = 8.dp), style = MaterialTheme.typography.labelMedium)
    }
    IconAction(R.drawable.ic_settings, "Settings", { actions.open(Dest.SETTINGS) }, Modifier.padding(start = 4.dp), Spark.Grey)
}

private data class CoreReading(val label: String, val metric: Metric<Float>, val unit: String, val color: Color)

@Composable
private fun Core(state: CockpitState, modifier: Modifier) {
    var selected by rememberSaveable { mutableIntStateOf(0) }
    val v = state.vitals
    val waiting = Metric.Unavailable("Reading the sensors.")
    val fps = state.session?.frames?.map { it.fps }
    val readings = buildList {
        if (fps is Metric.Available) add(CoreReading("Game frame rate", fps, "FPS", Spark.Neon))
        add(CoreReading("Memory used", v?.let { Metric.Available(it.memory.usedPercent, "") } ?: waiting, "%", MemoryColor))
        add(CoreReading("Battery", v?.battery?.percent?.map { it.toFloat() } ?: waiting, "%", BatteryColor))
        add(CoreReading("CPU load", v?.cpuLoad?.map { it.total } ?: waiting, "%", CpuColor))
        add(CoreReading("Battery temperature", v?.battery?.celsius ?: waiting, "°C", thermalColor(v?.thermal?.valueOrNull())))
    }
    val at = selected % readings.size
    val hot = (v?.thermal?.valueOrNull() ?: ThermalLevel.NONE) >= ThermalLevel.MODERATE
    val accent = if (hot) thermalColor(v?.thermal?.valueOrNull()) else Spark.Neon
    val reduced = LocalMotion.current.reduced
    Reactor(
        rings = listOf(
            ReactorRing(v?.let { it.memory.usedPercent / 100f }, MemoryColor),
            ReactorRing(v?.battery?.percent?.valueOrNull()?.div(100f), BatteryColor),
            ReactorRing(v?.cpuLoad?.valueOrNull()?.total?.div(100f), CpuColor),
        ),
        active = state.session != null,
        accent = accent,
        onTap = { selected = (at + 1) % readings.size },
        onTapLabel = "Show the next reading",
        modifier = modifier,
    ) {
        // Sized from the dial, not the font scale, so the number always fits inside it.
        val dial = maxWidth
        val number = with(LocalDensity.current) { (dial * 0.36f).toSp() }
        val caption = with(LocalDensity.current) { (dial * 0.074f).toSp() }
        AnimatedContent(
            at,
            transitionSpec = {
                if (reduced) fadeIn() togetherWith fadeOut()
                else (fadeIn() + scaleIn(spring(dampingRatio = 0.6f, stiffness = 500f), 0.8f)) togetherWith (fadeOut() + scaleOut(targetScale = 1.12f))
            },
            contentAlignment = Alignment.Center, label = "core",
        ) { i ->
            val r = readings.getOrElse(i) { readings[0] }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                when (val m = r.metric) {
                    is Metric.Available -> Row {
                        AnimatedNumber(m.value, { "${Math.round(it)}" }, MaterialTheme.typography.displayLarge.copy(fontSize = number, lineHeight = number), Modifier.alignByBaseline())
                        Text(r.unit, Modifier.alignByBaseline().padding(start = 3.dp), style = MaterialTheme.typography.titleMedium, color = Spark.Grey)
                    }
                    is Metric.Unavailable -> Text("No data", fontSize = number * 0.55f, style = MaterialTheme.typography.displaySmall, color = Spark.Grey)
                }
                Text(r.label, fontSize = caption, style = MaterialTheme.typography.labelMedium, color = r.color, textAlign = TextAlign.Center)
            }
        }
    }
}

/** Names the three rings, from the outside in. */
@Composable
private fun Legend(v: Vitals?) = Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
    listOf(
        Triple("Memory", MemoryColor, v != null),
        Triple("Battery", BatteryColor, v?.battery?.percent is Metric.Available),
        Triple("CPU", CpuColor, v?.cpuLoad is Metric.Available),
    ).forEach { (name, color, known) ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(14.dp, 3.dp).clip(CircleShape).background(if (known) color else Color.White.copy(alpha = 0.2f)))
            Text(if (known) name else "$name, no data", Modifier.padding(start = 8.dp), style = MaterialTheme.typography.labelSmall, color = Spark.Grey)
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.instruments(state: CockpitState, actions: CockpitActions) {
    if (state.leftovers > 0) item(key = "leftovers") {
        GlassPanel(Modifier.fillMaxWidth(), tint = Spark.Amber) {
            Text("${state.leftovers} ${if (state.leftovers == 1) "setting is" else "settings are"} still changed", style = MaterialTheme.typography.titleMedium)
            Note("SPARK changed ${if (state.leftovers == 1) "it" else "them"} earlier and no session is running. Restore to put back what you had before.", Modifier.padding(top = 4.dp))
            if (state.needShizuku > 0) {
                Note("${state.needShizuku} of them can only be restored while Shizuku is connected.", Modifier.padding(top = 8.dp), Spark.Amber)
                GhostButton("Connect Shizuku", actions.connectShizuku, Modifier.padding(top = 12.dp))
            }
            GhostButton(if (state.restoring) "Restoring" else "Restore settings", actions.restore, Modifier.padding(top = 14.dp), Spark.Amber, R.drawable.ic_rotate_ccw)
        }
    }
    state.summary?.let { item(key = "summary") { Summary(it, actions.dismissSummary) } }
    item(key = "play") { PlayControl(state, actions) }
    item(key = "cluster") { Cluster(state.vitals, actions) }
    val played = state.games.orEmpty().filter { it.profile.lastPlayedAt != null }.drop(1).take(8)
    if (played.isNotEmpty()) item(key = "recent") {
        Column(Modifier.fillMaxWidth()) {
            SectionTitle("Played recently")
            LazyRow(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                items(played, key = { it.app.packageName }) { g ->
                    Column(
                        Modifier.width(68.dp).clickable(role = Role.Button, onClickLabel = "Open ${g.app.label}") { actions.openGame(g.app.packageName) },
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        AppIcon(g.app.packageName, actions.loadIcon, size = 60.dp)
                        Text(g.app.label, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.labelSmall, color = Spark.Grey, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

/** One main action at a time: return to the session, play the last game, or choose one. */
@Composable
private fun PlayControl(state: CockpitState, actions: CockpitActions) {
    val s = state.session
    val last = state.games?.firstOrNull { it.profile.lastPlayedAt != null }
    if (s == null && last == null) {
        PrimaryButton("Choose a game", { actions.open(Dest.LIBRARY) }, Modifier.fillMaxWidth(), icon = R.drawable.ic_gamepad_2)
        return
    }
    val pkg = s?.packageName ?: last!!.app.packageName
    GlassPanel(Modifier.fillMaxWidth(), onClick = { actions.openGame(pkg) }, padding = PaddingValues(14.dp), strength = 1.3f) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AppIcon(pkg, actions.loadIcon, size = 52.dp)
            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                Text(s?.label ?: last!!.app.label, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    if (s != null) "Session running in ${s.mode.title}" else "Last played, ${last!!.mode.title}",
                    style = MaterialTheme.typography.bodySmall, color = if (s != null) Spark.Neon else Spark.Grey,
                )
            }
            Box(Modifier.size(44.dp).clip(CircleShape).background(Spark.Neon), Alignment.Center) {
                SparkIcon(if (s != null) R.drawable.ic_activity else R.drawable.ic_play, tint = Spark.Black, size = 20.dp)
            }
        }
    }
}

@Composable
fun Summary(s: SessionSummary, onDismiss: () -> Unit) = GlassPanel(Modifier.fillMaxWidth()) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("${s.row.label}, ${duration((s.row.endedAt ?: s.row.startedAt) - s.row.startedAt)}", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        IconAction(R.drawable.ic_x, "Close summary", onDismiss, tint = Spark.Grey)
    }
    val r = s.restore
    val text = buildList {
        s.row.averageFps?.let { add("Average ${Math.round(it)} FPS, measured from the game's frames.") }
        add(
            when {
                r.failed > 0 -> "${r.failed} of ${r.total} settings could not be restored. Try again from the cockpit."
                r.total == 0 -> "There were no settings to restore."
                r.leftAlone > 0 -> "${r.restored} settings restored. ${r.leftAlone} had been changed since, so SPARK left them alone."
                else -> "All ${r.total} changed settings are back to what they were."
            },
        )
    }.joinToString(" ")
    Note(text)
}

/** All readings in one glass panel, split by hairlines like a real instrument cluster. */
@Composable
private fun Cluster(v: Vitals?, actions: CockpitActions) = GlassPanel(Modifier.fillMaxWidth(), padding = PaddingValues(0.dp)) {
    val none = Metric.Unavailable("")
    val cells = listOf(
        Cell(R.drawable.ic_cpu, "CPU", v?.cpuLoad?.map { percent(it.total) + " load" }
            .takeIf { it is Metric.Available } ?: v?.clocks?.map { c -> "${c.maxOf { it.mhz }} MHz peak" } ?: none, Dest.PERFORMANCE),
        Cell(R.drawable.ic_memory_stick, "Memory", v?.let { Metric.Available("${gigabytes(it.memory.availableBytes)} free", "") } ?: none, Dest.MEMORY),
        Cell(R.drawable.ic_thermometer, "Heat status", v?.thermal?.map { it.title } ?: none, Dest.THERMAL, thermalColor(v?.thermal?.valueOrNull())),
        Cell(R.drawable.ic_battery, "Battery", v?.battery?.celsius?.map { celsius(it) } ?: none, Dest.THERMAL),
        Cell(R.drawable.ic_monitor, "Display", v?.display?.map { "${Math.round(it.currentHz)} Hz" } ?: none, Dest.PERFORMANCE),
        Cell(R.drawable.ic_hard_drive, "Storage", v?.let { Metric.Available("${gigabytes(it.storage.freeBytes)} free", "") } ?: none, Dest.STORAGE),
    )
    cells.chunked(2).forEachIndexed { row, pair ->
        if (row > 0) Hairline()
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
            pair.forEachIndexed { i, c ->
                if (i > 0) Box(Modifier.width(1.dp).fillMaxHeight().background(Color.White.copy(alpha = 0.07f)))
                Row(
                    Modifier.weight(1f).clickable(remember { MutableInteractionSource() }, androidx.compose.material3.ripple(color = Spark.Neon), role = Role.Button) { actions.open(c.dest) }
                        .padding(horizontal = 16.dp, vertical = 15.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SparkIcon(c.icon, tint = c.tint, size = 20.dp)
                    Column(Modifier.padding(start = 12.dp)) {
                        Text(c.label, style = MaterialTheme.typography.labelSmall, color = Spark.Grey)
                        Text(
                            c.value.valueOrNull() ?: if (v == null) "Reading" else "Unavailable",
                            style = MaterialTheme.typography.titleSmall, maxLines = 2,
                            color = if (c.value is Metric.Available) Spark.White else Spark.Grey,
                        )
                    }
                }
            }
        }
    }
}

private data class Cell(val icon: Int, val label: String, val value: Metric<String>, val dest: Dest, val tint: Color = Spark.Neon)
