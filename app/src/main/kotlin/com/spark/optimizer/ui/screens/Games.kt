package com.spark.optimizer.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.spark.core.metric.Metric
import com.spark.core.session.PreflightIssue
import com.spark.core.tweak.Access
import com.spark.core.tweak.GamingMode
import com.spark.core.tweak.Outcome
import com.spark.core.tweak.Readiness
import com.spark.core.tweak.TweakId
import com.spark.optimizer.R
import com.spark.optimizer.data.SessionRow
import com.spark.optimizer.games.InstalledApp
import com.spark.optimizer.games.LibraryGame
import com.spark.optimizer.session.ActiveSession
import com.spark.optimizer.session.SessionPhase
import com.spark.optimizer.session.SessionSummary
import com.spark.optimizer.session.appliedCount
import com.spark.optimizer.ui.PlanItem
import com.spark.optimizer.ui.design.*
import com.spark.optimizer.ui.missingText


val GamingMode.icon get() = when (this) {
    GamingMode.BALANCED -> R.drawable.ic_scale
    GamingMode.PERFORMANCE -> R.drawable.ic_zap
    GamingMode.EXTREME -> R.drawable.ic_flame
    GamingMode.BATTERY_SAVER -> R.drawable.ic_leaf
}

@Composable
fun SparkField(
    value: String, onChange: (String) -> Unit, hint: String, modifier: Modifier = Modifier,
    icon: Int? = null, keyboard: KeyboardType = KeyboardType.Text, action: ImeAction = ImeAction.Search, onAction: () -> Unit = {},
) = BasicTextField(
    value, onChange, modifier.fillMaxWidth().semantics { contentDescription = hint },
    singleLine = true, textStyle = MaterialTheme.typography.bodyLarge.copy(color = Spark.White), cursorBrush = SolidColor(Spark.Neon),
    keyboardOptions = KeyboardOptions(keyboardType = keyboard, imeAction = action, autoCorrectEnabled = false),
    keyboardActions = KeyboardActions { onAction() },
) { inner ->
    Row(
        Modifier.heightIn(min = 52.dp).clip(RoundedCornerShape(26.dp)).background(Color.White.copy(alpha = 0.06f))
            .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(26.dp)).padding(start = 18.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) SparkIcon(icon, Modifier.padding(end = 12.dp), Spark.Grey, 20.dp)
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) Text(hint, style = MaterialTheme.typography.bodyLarge, color = Spark.Grey)
            inner()
        }
        if (value.isNotEmpty()) IconAction(R.drawable.ic_x, "Clear", { onChange("") }, tint = Spark.Grey)
    }
}

@Composable
fun LibraryScreen(games: List<LibraryGame>?, onOpen: (String) -> Unit, onAdd: () -> Unit, loadIcon: suspend (String) -> ImageBitmap?) {
    var query by rememberSaveable { mutableStateOf("") }
    val shown = games?.filter { it.app.label.contains(query.trim(), true) }
    Page("Games", actions = { IconAction(R.drawable.ic_plus, "Add an app", onAdd, tint = Spark.Neon) }, bottomSpace = NavBarSpace + 20.dp) {
        if (games == null) {
            item { Note("Reading your installed apps.") }
        } else if (games.isEmpty()) item {
            Column(Modifier.fillMaxWidth().padding(vertical = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                SparkIcon(R.drawable.ic_gamepad_2, tint = Spark.Grey, size = 44.dp)
                Text("No games found", Modifier.padding(top = 18.dp), style = MaterialTheme.typography.titleMedium)
                Note("SPARK lists apps that call themselves games. Add any other app yourself.", Modifier.padding(top = 6.dp, bottom = 20.dp).widthIn(max = 300.dp))
                PrimaryButton("Add an app", onAdd, icon = R.drawable.ic_plus)
            }
        } else {
            if (games.size > 6) item { SparkField(query, { query = it }, "Search your games", icon = R.drawable.ic_search) }
            if (shown!!.isEmpty()) item { Note("No game matches \"$query\".") }
            items(shown, key = { it.app.packageName }) { g ->
                GlassPanel(Modifier.fillMaxWidth().animateItem(), onClick = { onOpen(g.app.packageName) }, padding = PaddingValues(12.dp), corner = 22.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AppIcon(g.app.packageName, loadIcon, size = 56.dp)
                        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                            Text(g.app.label, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                g.profile.lastPlayedAt?.let { "Played ${dateTime(it)}" } ?: "Not played with SPARK yet",
                                style = MaterialTheme.typography.bodySmall, color = Spark.Grey, maxLines = 1,
                            )
                        }
                        SparkIcon(g.mode.icon, tint = Spark.Neon, size = 20.dp, label = g.mode.title)
                        SparkIcon(R.drawable.ic_chevron_right, Modifier.padding(horizontal = 6.dp), Spark.Grey, 18.dp)
                    }
                }
            }
        }
    }
}

@Composable
fun AddAppScreen(apps: List<InstalledApp>?, onAdd: (String) -> Unit, onBack: () -> Unit, loadIcon: suspend (String) -> ImageBitmap?) {
    var query by rememberSaveable { mutableStateOf("") }
    Page("Add an app", onBack) {
        item { SparkField(query, { query = it }, "Search installed apps", icon = R.drawable.ic_search) }
        val shown = apps?.filter { it.label.contains(query.trim(), true) || it.packageName.contains(query.trim(), true) }
        if (shown == null) item { Note("Reading your installed apps.") }
        else if (shown.isEmpty()) item { Note(if (query.isBlank()) "Every app is already in your library." else "No app matches \"$query\".") }
        else items(shown, key = { it.packageName }) { a ->
            AppRow(a, loadIcon, Modifier.animateItem(), onClick = { onAdd(a.packageName) }) {
                SparkIcon(R.drawable.ic_plus, tint = Spark.Neon, label = "Add")
            }
        }
    }
}

@Composable
fun AppRow(a: InstalledApp, loadIcon: suspend (String) -> ImageBitmap?, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, detail: String? = null, end: @Composable () -> Unit = {}) = Row(
    modifier.fillMaxWidth().heightIn(min = 60.dp).then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier),
    verticalAlignment = Alignment.CenterVertically,
) {
    AppIcon(a.packageName, loadIcon, size = 44.dp)
    Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
        Text(a.label, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(detail ?: a.packageName, style = MaterialTheme.typography.bodySmall, color = Spark.Grey, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    end()
}

@Composable
fun ModePicker(selected: GamingMode, onSelect: (GamingMode) -> Unit, modifier: Modifier = Modifier) = Column(modifier.fillMaxWidth().selectableGroup(), Arrangement.spacedBy(10.dp)) {
    GamingMode.entries.chunked(2).forEach { pair ->
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            pair.forEach { m ->
                val on = m == selected
                val shape = RoundedCornerShape(20.dp)
                Row(
                    Modifier.weight(1f).heightIn(min = 58.dp).clip(shape)
                        .background(if (on) Spark.Neon.copy(alpha = 0.13f) else Color.White.copy(alpha = 0.045f))
                        .border(1.dp, if (on) Spark.Neon.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.10f), shape)
                        .selectable(on, role = Role.RadioButton) { onSelect(m) }.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SparkIcon(m.icon, tint = if (on) Spark.Neon else Spark.Grey, size = 20.dp)
                    Text(m.title, Modifier.padding(start = 10.dp), style = MaterialTheme.typography.titleSmall, color = if (on) Spark.White else Spark.Grey)
                }
            }
        }
    }
}

class GameActions(
    val back: () -> Unit = {},
    val mode: (GamingMode) -> Unit = {},
    val toggle: (TweakId, Boolean) -> Unit = { _, _ -> },
    val openGamingMode: () -> Unit = {},
    val remove: () -> Unit = {},
    val fix: (Access) -> Unit = {},
    val chooseApps: () -> Unit = {},
    val start: () -> Unit = {},
    val launch: () -> Unit = {},
    val end: () -> Unit = {},
    val stillPlaying: () -> Unit = {},
    val dismissSummary: () -> Unit = {},
    val loadIcon: suspend (String) -> ImageBitmap? = { null },
)

@Composable
fun GameDetailsScreen(game: LibraryGame?, plan: List<PlanItem>, sessions: List<SessionRow>, active: ActiveSession?, a: GameActions) {
    var confirmRemove by rememberSaveable { mutableStateOf(false) }
    Page(
        "Game details", a.back,
        actions = { if (game != null) IconAction(R.drawable.ic_trash_2, "Remove from library", { confirmRemove = !confirmRemove }, tint = Spark.Grey) },
    ) {
        if (game == null) { item { Note("This app is no longer installed.") }; return@Page }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIcon(game.app.packageName, a.loadIcon, size = 76.dp)
                Column(Modifier.padding(start = 18.dp)) {
                    Text(game.app.label, style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Note(if (sessions.isEmpty()) "No sessions yet" else "${sessions.size} ${if (sessions.size == 1) "session" else "sessions"}, ${duration(sessions.sumOf { (it.endedAt ?: it.startedAt) - it.startedAt })} played")
                }
            }
        }
        if (confirmRemove) item {
            GlassPanel(Modifier.fillMaxWidth(), tint = Spark.Amber) {
                Text("Remove ${game.app.label} from the library?", style = MaterialTheme.typography.titleSmall)
                Note("The game stays installed. You can add it again later.", Modifier.padding(top = 4.dp))
                Row(Modifier.padding(top = 14.dp), Arrangement.spacedBy(10.dp)) {
                    GhostButton("Remove", a.remove, tint = Spark.Amber)
                    GhostButton("Keep", { confirmRemove = false })
                }
            }
        }
        item {
            val running = active?.packageName == game.app.packageName
            PrimaryButton(if (running) "Open session" else "Set up and play", a.openGamingMode, Modifier.fillMaxWidth(), icon = if (running) R.drawable.ic_activity else R.drawable.ic_play)
        }
        item { SectionTitle("Profile") }
        item { ModePicker(game.mode, a.mode); Note(game.mode.summary, Modifier.padding(top = 10.dp)) }
        item { SectionTitle("Operations for this game") }
        item {
            GlassPanel(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = 18.dp, vertical = 6.dp)) {
                TweakId.entries.filter { game.mode.offers(it) }.forEachIndexed { i, id ->
                    if (i > 0) Hairline()
                    val r = plan.firstOrNull { it.id == id }?.readiness
                    ToggleRow(id.title, id in game.tweaks, { a.toggle(id, it) }, when (r) {
                        is Readiness.NeedsAccess -> r.access.missingText()
                        is Readiness.NotSupported -> r.reason
                        else -> null
                    })
                }
            }
        }
        if (sessions.isNotEmpty()) {
            item { SectionTitle("Past sessions") }
            items(sessions.take(10), key = { it.id }) { SessionCard(it) }
        }
    }
}

@Composable
fun SessionCard(s: SessionRow, showGame: Boolean = false) = GlassPanel(Modifier.fillMaxWidth(), padding = PaddingValues(16.dp), corner = 20.dp) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(if (showGame) s.label else dateTime(s.startedAt), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(duration((s.endedAt ?: s.startedAt) - s.startedAt), style = MaterialTheme.typography.titleSmall, color = Spark.Neon)
    }
    if (showGame) Note(dateTime(s.startedAt), Modifier.padding(top = 2.dp))
    val mode = GamingMode.entries.firstOrNull { it.name == s.mode }?.title ?: s.mode
    val facts = listOfNotNull(
        mode,
        s.averageFps?.let { "average ${Math.round(it)} FPS, lowest ${Math.round(s.lowestFps ?: it)}" } ?: "frame rate not measured",
        if (s.batteryStart != null && s.batteryEnd != null) "battery ${s.batteryStart}% to ${s.batteryEnd}%" else null,
        s.peakBatteryCelsius?.let { "battery peak ${celsius(it)}" },
    )
    Note(facts.joinToString(", "), Modifier.padding(top = 4.dp))
    com.spark.core.session.EndReason.entries.firstOrNull { it.name == s.endReason }?.let { Note(it.label, Modifier.padding(top = 2.dp)) }
}

/** The whole session workflow: check, explain, approve, apply, launch, watch, restore. */
@Composable
fun GamingModeScreen(game: LibraryGame?, plan: List<PlanItem>, issues: List<PreflightIssue>, active: ActiveSession?, a: GameActions, summary: SessionSummary? = null) {
    if (active != null) { ActiveSessionScreen(active, a); return }
    val selected = plan.filter { it.id in game?.tweaks.orEmpty() }
    val ready = selected.filter { it.readiness == Readiness.Ready }
    val blocked = selected - ready.toSet()
    Page("Gaming mode", a.back, footer = if (game == null) null else {
        {
            PrimaryButton(
                if (ready.isEmpty()) "Start session" else "Apply ${ready.size} and start",
                a.start, Modifier.fillMaxWidth(), enabled = issues.none { it.blocking }, icon = R.drawable.ic_zap,
            )
        }
    }) {
        if (game == null) { item { Note("This app is no longer installed.") }; return@Page }
        if (summary != null) item { Summary(summary, a.dismissSummary) }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIcon(game.app.packageName, a.loadIcon, size = 52.dp)
                Text(game.app.label, Modifier.padding(start = 14.dp), style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        item { ModePicker(game.mode, a.mode); Note(game.mode.summary, Modifier.padding(top = 10.dp)) }
        item { SectionTitle("Device check") }
        item {
            GlassPanel(Modifier.fillMaxWidth(), tint = if (issues.any { it.blocking }) Spark.Red else Spark.Neon) {
                if (issues.isEmpty()) StatusLine(R.drawable.ic_circle_check, "Heat, battery and memory look fine.", Spark.Neon)
                issues.forEachIndexed { i, p ->
                    StatusLine(if (p.blocking) R.drawable.ic_circle_x else R.drawable.ic_triangle_alert, p.message, if (p.blocking) Spark.Red else Spark.Amber, Modifier.padding(top = if (i > 0) 10.dp else 0.dp))
                }
                if (game.mode == GamingMode.EXTREME && issues.any { "Shizuku" in it.message }) {
                    GhostButton("Connect Shizuku", { a.fix(Access.SHIZUKU) }, Modifier.padding(top = 14.dp))
                }
            }
        }
        item { SectionTitle(if (ready.isEmpty()) "No changes will be made" else "What SPARK will change") }
        if (ready.isEmpty()) item { Note("Nothing you selected is available right now. You can still play and record the session.") }
        items(ready, key = { it.id }) { p -> OperationCard(p.id) }
        if (blocked.isNotEmpty()) {
            item { SectionTitle("Not available now") }
            item {
                GlassPanel(Modifier.fillMaxWidth(), strength = 0.7f) {
                    blocked.forEachIndexed { i, p ->
                        if (i > 0) Hairline(Modifier.padding(vertical = 12.dp))
                        Text(p.id.title, style = MaterialTheme.typography.titleSmall)
                        when (val r = p.readiness) {
                            is Readiness.NeedsAccess -> LinkRow(r.access.missingText(), { a.fix(r.access) })
                            is Readiness.NotSupported -> {
                                Note(r.reason, Modifier.padding(top = 2.dp))
                                if (p.id == TweakId.CLOSE_APPS || p.id == TweakId.RESTRICT_APPS) GhostButton("Choose apps", a.chooseApps, Modifier.padding(top = 10.dp))
                            }
                            Readiness.Ready -> Unit
                        }
                    }
                }
            }
        }
        item { Note("SPARK puts these settings back when the session ends.") }
    }
}

@Composable
fun OperationCard(id: TweakId, footer: @Composable () -> Unit = {}) = GlassPanel(Modifier.fillMaxWidth(), padding = PaddingValues(16.dp), corner = 20.dp) {
    Text(id.title, style = MaterialTheme.typography.titleSmall)
    Text(id.changes, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium)
    Note(id.tradeOff, Modifier.padding(top = 4.dp))
    footer()
}

@Composable
fun OutcomeLine(title: String, outcome: Outcome, detail: String, modifier: Modifier = Modifier) = Row(modifier.fillMaxWidth()) {
    val (icon, tint) = when (outcome) {
        Outcome.APPLIED, Outcome.ALREADY_SET -> R.drawable.ic_circle_check to Spark.Neon
        Outcome.FAILED -> R.drawable.ic_circle_x to Spark.Red
        Outcome.SKIPPED -> R.drawable.ic_info to Spark.Grey
    }
    SparkIcon(icon, Modifier.padding(top = 1.dp), tint, 18.dp)
    Column(Modifier.padding(start = 12.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        Note(detail)
    }
}

@Composable
private fun ActiveSessionScreen(s: ActiveSession, a: GameActions) = Page("Gaming session", a.back) {
    item {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AppIcon(s.packageName, a.loadIcon, size = 60.dp)
            Column(Modifier.padding(start = 16.dp)) {
                Text(s.label, style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    when (s.phase) {
                        SessionPhase.PREPARING -> "Applying ${s.reports.size + 1} of ${s.planned.size}".takeIf { s.reports.size < s.planned.size } ?: "Preparing"
                        SessionPhase.READY_TO_LAUNCH -> "Ready to launch"
                        SessionPhase.PLAYING -> "Running in ${s.mode.title}"
                        SessionPhase.RESTORING -> "Restoring your settings"
                    },
                    style = MaterialTheme.typography.bodyMedium, color = Spark.Neon,
                )
            }
        }
    }
    if (s.askStillPlaying) item {
        GlassPanel(Modifier.fillMaxWidth(), tint = Spark.Amber) {
            Text("Still playing ${s.label}?", style = MaterialTheme.typography.titleMedium)
            Note("It has been out of view for a while. SPARK will not end the session on its own.", Modifier.padding(top = 4.dp))
            GhostButton("Still playing", a.stillPlaying, Modifier.padding(top = 14.dp))
        }
    }
    if (s.phase == SessionPhase.PLAYING || s.phase == SessionPhase.READY_TO_LAUNCH) {
        item {
            PrimaryButton(
                if (s.phase == SessionPhase.PLAYING) "Return to game" else "Launch ${s.label}", a.launch,
                Modifier.fillMaxWidth(), icon = R.drawable.ic_play,
            )
        }
        if (s.phase == SessionPhase.PLAYING) item {
            GlassPanel(Modifier.fillMaxWidth()) {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Reading("Game frame rate", s.frames, Modifier.weight(1f)) { "${Math.round(it.fps)} FPS" }
                    Reading("Battery", s.batteryCelsius?.let { Metric.Available(it, "") } ?: Metric.Unavailable("Not read yet."), Modifier.weight(1f)) { celsius(it) }
                }
                s.thermal?.let { StatusLine(R.drawable.ic_thermometer, "Heat status: ${it.title}. ${it.advice}", thermalColor(it), Modifier.padding(top = 16.dp)) }
            }
        }
        item { GhostButton("End session and restore", a.end, Modifier.fillMaxWidth(), icon = R.drawable.ic_square) }
    }
    if (s.reports.isNotEmpty()) {
        item { SectionTitle("${s.reports.appliedCount} of ${s.reports.size} operations in place") }
        item {
            GlassPanel(Modifier.fillMaxWidth()) {
                s.reports.forEachIndexed { i, r -> OutcomeLine(r.id.title, r.outcome, r.detail, Modifier.padding(top = if (i > 0) 14.dp else 0.dp)) }
            }
        }
    }
}
