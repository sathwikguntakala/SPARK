package com.spark.optimizer.ui.screens

import android.content.Intent
import android.provider.Settings
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.semantics.Role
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.spark.core.tweak.Access
import com.spark.core.tweak.JournalState
import com.spark.core.tweak.Outcome
import com.spark.core.tweak.Readiness
import com.spark.core.tweak.RestoreReport
import com.spark.core.tweak.TweakId
import com.spark.core.tweak.TweakReport
import com.spark.optimizer.BuildConfig
import com.spark.optimizer.R
import com.spark.optimizer.data.ChangeRow
import com.spark.optimizer.data.SessionRow
import com.spark.optimizer.data.SettingsStore
import com.spark.optimizer.data.SparkSettings
import com.spark.optimizer.games.InstalledApp
import com.spark.optimizer.monitor.Vitals
import com.spark.optimizer.shizuku.ShizukuPhase
import com.spark.optimizer.shizuku.ShizukuStatus
import com.spark.optimizer.ui.HeavyApp
import com.spark.optimizer.ui.PlanItem
import com.spark.optimizer.ui.design.*
import com.spark.optimizer.ui.missingText


data class OptimizeState(
    val plan: List<PlanItem> = emptyList(),
    val reports: Map<TweakId, TweakReport> = emptyMap(),
    val busy: TweakId? = null,
    val outstanding: List<ChangeRow> = emptyList(),
    val restored: RestoreReport? = null,
    val usage: List<HeavyApp>? = null,
    val chosenCount: Int = 0,
    val sessionRunning: Boolean = false,
    val vitals: Vitals? = null,
)

class OptimizeActions(
    val apply: (TweakId) -> Unit = {},
    val restore: () -> Unit = {},
    val fix: (Access) -> Unit = {},
    val chooseApps: () -> Unit = {},
    val history: () -> Unit = {},
    val usageAccess: () -> Unit = {},
    val loadIcon: suspend (String) -> ImageBitmap? = { null },
)

@Composable
fun OptimizeScreen(s: OptimizeState, a: OptimizeActions) {
    val context = LocalContext.current
    var open by rememberSaveable { mutableStateOf<TweakId?>(null) }
    Page("Optimization center", actions = { IconAction(R.drawable.ic_history, "History", a.history, tint = Spark.Grey) }, bottomSpace = NavBarSpace + 20.dp) {
        item {
            GlassPanel(Modifier.fillMaxWidth()) {
                val n = s.outstanding.size
                Text(if (n == 0) "No SPARK changes are active" else "$n ${if (n == 1) "setting" else "settings"} changed by SPARK", style = MaterialTheme.typography.titleMedium)
                when {
                    s.sessionRunning -> Note("A gaming session is running. End it to restore its settings.", Modifier.padding(top = 4.dp))
                    n > 0 -> GhostButton("Restore all", a.restore, Modifier.padding(top = 14.dp), icon = R.drawable.ic_rotate_ccw)
                    else -> Note("Apply a single operation below, or let a game's profile do it for you.", Modifier.padding(top = 4.dp))
                }
                s.restored?.let { r ->
                    if (r.total > 0) Note("${r.restored} restored, ${r.leftAlone} left alone because they had changed, ${r.failed} failed.", Modifier.padding(top = 10.dp), if (r.failed > 0) Spark.Red else Spark.Neon)
                }
            }
        }
        item { SectionTitle("Operations") }
        item {
            GlassPanel(Modifier.fillMaxWidth(), padding = PaddingValues(0.dp)) {
                s.plan.forEachIndexed { i, p ->
                    if (i > 0) Hairline()
                    OperationRow(p, s, a, open == p.id) { open = if (open == p.id) null else p.id }
                }
            }
        }
        item { SectionTitle("Background apps") }
        item {
            GlassPanel(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = 18.dp, vertical = 6.dp)) {
                LinkRow("Apps SPARK may close or restrict", a.chooseApps, "Only the apps you choose. System apps cannot be chosen.", R.drawable.ic_layers, "${s.chosenCount}")
            }
        }
        item { SectionTitle("Most used in the last day") }
        val usage = s.usage
        if (usage == null) item {
            Note("Allow usage access to see which apps take the most screen time.")
            GhostButton("Allow usage access", a.usageAccess, Modifier.padding(top = 12.dp))
        } else if (usage.isEmpty()) item { Note("Android has no app usage for the last day.") }
        else items(usage, key = { "use" + it.app.packageName }) { h -> AppRow(h.app, a.loadIcon, detail = "On screen for ${duration(h.usage.foregroundMs)}") }

        item { SectionTitle("Settings only you can change") }
        item {
            GlassPanel(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = 18.dp, vertical = 6.dp)) {
                LinkRow("Battery use by app", { context.openSettings(Intent.ACTION_POWER_USAGE_SUMMARY) }, "Find apps that drain the battery. Android shows this only in Settings.", R.drawable.ic_battery, external = true)
                Hairline()
                LinkRow("Free up storage", { context.openSettings(Settings.ACTION_INTERNAL_STORAGE_SETTINGS) }, s.vitals?.storage?.let { "${gigabytes(it.freeBytes)} free. Games slow down when storage is nearly full. SPARK never deletes files." }, R.drawable.ic_hard_drive, external = true)
                Hairline()
                LinkRow("Display settings", { context.openSettings(Settings.ACTION_DISPLAY_SETTINGS) }, "Look for smooth display or motion smoothness.", R.drawable.ic_monitor, external = true)
                Hairline()
                LinkRow("Manage apps", { context.openSettings(Settings.ACTION_MANAGE_ALL_APPLICATIONS_SETTINGS) }, "Uninstall or limit apps you no longer use.", R.drawable.ic_smartphone, external = true)
            }
        }
    }
}

/** One operation. It opens in place to explain itself before it can be applied. */
@Composable
private fun OperationRow(p: PlanItem, s: OptimizeState, a: OptimizeActions, expanded: Boolean, onToggle: () -> Unit) = Column(
    Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = if (expanded) "Hide details" else "Show details", onClick = onToggle)
        .animateContentSize(spring(dampingRatio = 0.85f, stiffness = 500f)).padding(horizontal = 18.dp, vertical = 17.dp),
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        val applied = s.outstanding.any { it.tweak == p.id.name }
        val ready = p.readiness == Readiness.Ready
        SparkIcon(if (applied) R.drawable.ic_circle_check else if (ready) p.id.access.icon else R.drawable.ic_lock, tint = if (applied || ready) Spark.Neon else Spark.Grey, size = 20.dp)
        Text(p.id.title, Modifier.weight(1f).padding(horizontal = 14.dp), style = MaterialTheme.typography.titleSmall)
        Text(if (applied) "Active" else if (ready) "" else "Unavailable", style = MaterialTheme.typography.labelMedium, color = if (applied) Spark.Neon else Spark.Grey)
    }
    if (expanded) {
        Text(p.id.changes, Modifier.padding(top = 12.dp), style = MaterialTheme.typography.bodyMedium)
        Note(p.id.tradeOff, Modifier.padding(top = 6.dp))
        Note("Uses ${p.id.access.label}. ${p.id.risk.label} risk. ${if (p.id.reversible) "Can be restored." else "Nothing to restore: apps can start again by themselves."}", Modifier.padding(top = 6.dp))
        when (val r = p.readiness) {
            Readiness.Ready -> if (!s.sessionRunning) GhostButton(if (s.busy == p.id) "Applying" else "Apply now", { a.apply(p.id) }, Modifier.padding(top = 14.dp), Spark.Neon)
            is Readiness.NeedsAccess -> GhostButton(r.access.missingText(), { a.fix(r.access) }, Modifier.padding(top = 14.dp))
            is Readiness.NotSupported -> {
                StatusLine(R.drawable.ic_info, r.reason, Spark.Amber, Modifier.padding(top = 12.dp))
                if (p.id == TweakId.CLOSE_APPS || p.id == TweakId.RESTRICT_APPS) GhostButton("Choose apps", a.chooseApps, Modifier.padding(top = 12.dp))
            }
        }
        s.reports[p.id]?.let { r -> Hairline(Modifier.padding(vertical = 14.dp)); OutcomeLine(when (r.outcome) {
            Outcome.APPLIED -> "Applied"; Outcome.ALREADY_SET -> "No change needed"; Outcome.FAILED -> "Failed"; Outcome.SKIPPED -> "Skipped"
        }, r.outcome, r.detail) }
    }
}

@Composable
fun ChooseAppsScreen(apps: List<InstalledApp>?, chosen: Set<String>, onToggle: (String, Boolean) -> Unit, onBack: () -> Unit, loadIcon: suspend (String) -> ImageBitmap?) {
    var query by rememberSaveable { mutableStateOf("") }
    Page("Background apps", onBack) {
        item { Note("SPARK may close or restrict the apps you turn on here, and only while you use those operations. System apps, your launcher, keyboard, phone, messages and accessibility apps are left out.") }
        item { SparkField(query, { query = it }, "Search apps", icon = R.drawable.ic_search) }
        val shown = apps?.filter { it.label.contains(query.trim(), true) }
        if (shown == null) item { Note("Reading your installed apps.") }
        else if (shown.isEmpty()) item { Note(if (query.isBlank()) "There are no apps SPARK may safely manage." else "No app matches \"$query\".") }
        else item {
            GlassPanel(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)) {
                shown.forEach { a ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AppIcon(a.packageName, loadIcon, Modifier.padding(end = 14.dp), 36.dp)
                        ToggleRow(a.label, a.packageName in chosen, { onToggle(a.packageName, it) })
                    }
                }
            }
        }
    }
}

@Composable
fun ShizukuScreen(status: ShizukuStatus, onRequest: () -> Unit, onReconnect: () -> Unit, onRefresh: () -> Unit, onOpenApp: () -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    Page("Shizuku", onBack, actions = { IconAction(R.drawable.ic_refresh_cw, "Check again", onRefresh, tint = Spark.Grey) }) {
        item {
            val good = status.ready
            GlassPanel(Modifier.fillMaxWidth(), tint = if (good) Spark.Neon else Spark.Amber) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SparkIcon(if (good) R.drawable.ic_link else R.drawable.ic_unlink, tint = if (good) Spark.Neon else Spark.Grey, size = 30.dp)
                    Column(Modifier.padding(start = 16.dp)) {
                        Text(status.phase.title, style = MaterialTheme.typography.headlineSmall)
                        status.uid?.let { Note(if (it == 0) "Running with root rights" else if (it == 2000) "Running with ADB rights" else "Running as user $it") }
                    }
                }
                Text(
                    when (status.phase) {
                        ShizukuPhase.NOT_INSTALLED -> "Shizuku is a separate, open source app. Install it from its official site or Google Play, then follow its steps to start it."
                        ShizukuPhase.NOT_RUNNING -> "Open Shizuku and start it with Wireless debugging, or with a computer. After a restart of the phone it must be started again."
                        ShizukuPhase.OUTDATED -> "This version of Shizuku is too old. Update it, then start it again."
                        ShizukuPhase.NEEDS_PERMISSION -> "Shizuku is running. Allow SPARK to use it."
                        ShizukuPhase.DENIED -> "You denied access and asked not to be asked again. Open Shizuku and turn SPARK on under authorized apps."
                        ShizukuPhase.CONNECTING -> "Starting SPARK's helper process."
                        ShizukuPhase.CONNECTION_FAILED -> "SPARK has permission, but its helper process did not start. Try again, or restart Shizuku."
                        ShizukuPhase.READY -> "SPARK can use its approved list of operations. You can take access back in the Shizuku app at any time."
                    },
                    Modifier.padding(top = 14.dp), style = MaterialTheme.typography.bodyMedium,
                )
                Row(Modifier.padding(top = 16.dp), Arrangement.spacedBy(10.dp)) {
                    when (status.phase) {
                        ShizukuPhase.NOT_INSTALLED, ShizukuPhase.OUTDATED -> GhostButton("Open the official site", { context.openUrl("https://shizuku.rikka.app/download/") }, tint = Spark.Neon)
                        ShizukuPhase.NOT_RUNNING, ShizukuPhase.DENIED -> GhostButton("Open Shizuku", onOpenApp, tint = Spark.Neon)
                        ShizukuPhase.NEEDS_PERMISSION -> GhostButton("Allow access", onRequest, tint = Spark.Neon)
                        ShizukuPhase.CONNECTION_FAILED, ShizukuPhase.READY -> GhostButton("Reconnect", onReconnect)
                        ShizukuPhase.CONNECTING -> Unit
                    }
                }
            }
        }
        item { SectionTitle("Four kinds of access") }
        item {
            GlassPanel(Modifier.fillMaxWidth()) {
                listOf(
                    "Normal Android permissions" to "You grant these in Settings. SPARK uses them for Do Not Disturb, brightness, screen timeout and app usage.",
                    "Shizuku authorization" to "Lets SPARK ask Shizuku to do something for it. It is worth exactly as much as the rights Shizuku was started with.",
                    "ADB operations" to "What a computer can do over USB debugging. It covers everything SPARK offers: system settings keys, game mode, standby buckets and frame times.",
                    "Root operations" to "Full control of the system. SPARK does not need root, never asks for it, and offers no operation that depends on it.",
                ).forEachIndexed { i, (t, d) ->
                    if (i > 0) Hairline(Modifier.padding(vertical = 14.dp))
                    Text(t, style = MaterialTheme.typography.titleSmall)
                    Note(d, Modifier.padding(top = 3.dp))
                }
            }
        }
        item { SectionTitle("What SPARK does with it") }
        item {
            GlassPanel(Modifier.fillMaxWidth()) {
                TweakId.entries.filter { it.access == Access.SHIZUKU }.forEachIndexed { i, t ->
                    StatusLine(R.drawable.ic_check, t.title, Spark.Neon, Modifier.padding(top = if (i > 0) 10.dp else 0.dp))
                }
                StatusLine(R.drawable.ic_check, "Read CPU load, sensors, app memory and game frame rate", Spark.Neon, Modifier.padding(top = 10.dp))
                Note("The list is fixed in the app and checked again in the helper process. There is no way to enter a command.", Modifier.padding(top = 16.dp))
            }
        }
    }
}

@Composable
fun HistoryScreen(sessions: List<SessionRow>?, changes: List<ChangeRow>, onClear: () -> Unit, onBack: () -> Unit) {
    var showChanges by rememberSaveable { mutableStateOf(false) }
    var confirm by rememberSaveable { mutableStateOf(false) }
    Page("History", onBack, actions = {
        if (sessions?.isNotEmpty() == true || changes.isNotEmpty()) IconAction(R.drawable.ic_trash_2, "Clear history", { confirm = !confirm }, tint = Spark.Grey)
    }) {
        if (confirm) item {
            GlassPanel(Modifier.fillMaxWidth(), tint = Spark.Amber) {
                Text("Clear the history?", style = MaterialTheme.typography.titleSmall)
                Note("Settings that still need to be restored stay on the list.", Modifier.padding(top = 4.dp))
                Row(Modifier.padding(top = 14.dp), Arrangement.spacedBy(10.dp)) {
                    GhostButton("Clear", { onClear(); confirm = false }, tint = Spark.Amber)
                    GhostButton("Keep", { confirm = false })
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GhostButton("Sessions", { showChanges = false }, Modifier.weight(1f), if (!showChanges) Spark.Neon else Spark.Grey)
                GhostButton("Setting changes", { showChanges = true }, Modifier.weight(1f), if (showChanges) Spark.Neon else Spark.Grey)
            }
        }
        if (!showChanges) {
            if (sessions?.isEmpty() == true) item { Note("Your gaming sessions will be listed here.", Modifier.padding(top = 20.dp)) }
            items(sessions.orEmpty(), key = { "s${it.id}" }) { SessionCard(it, showGame = true) }
        } else {
            if (changes.isEmpty()) item { Note("Every setting SPARK changes will be listed here, with its old and new value.", Modifier.padding(top = 20.dp)) }
            items(changes, key = { "c${it.id}" }) { c ->
                val state = JournalState.entries.firstOrNull { it.name == c.state }
                val (label, tint) = when (state) {
                    JournalState.APPLIED -> "Active" to Spark.Neon
                    JournalState.RESTORED -> "Restored" to Spark.White
                    JournalState.LEFT_ALONE -> "Left alone" to Spark.Grey
                    JournalState.FAILED -> "Not applied" to Spark.Red
                    JournalState.RESTORE_FAILED -> "Restore failed" to Spark.Red
                    JournalState.PENDING, null -> "Unfinished" to Spark.Amber
                }
                GlassPanel(Modifier.fillMaxWidth(), padding = PaddingValues(16.dp), corner = 20.dp) {
                    Row {
                        Text(TweakId.entries.firstOrNull { it.name == c.tweak }?.title ?: c.tweak, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                        Text(label, style = MaterialTheme.typography.labelMedium, color = tint)
                    }
                    Note("${c.target.lowercase()}: ${c.previous ?: "not set"} to ${c.desired}", Modifier.padding(top = 4.dp))
                    Note("${dateTime(c.updatedAt)}. ${c.note}", Modifier.padding(top = 2.dp))
                }
            }
        }
    }
}

class SettingsActions(
    val edit: (suspend SettingsStore.() -> Unit) -> Unit = {},
    val permissions: () -> Unit = {},
    val shizuku: () -> Unit = {},
    val history: () -> Unit = {},
    val about: () -> Unit = {},
    val log: () -> Unit = {},
    val back: () -> Unit = {},
)

@Composable
fun SettingsScreen(s: SparkSettings, shizuku: ShizukuStatus, a: SettingsActions) = Page("Settings", a.back) {
    item {
        GlassPanel(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = 18.dp, vertical = 6.dp)) {
            LinkRow("Permissions", a.permissions, icon = R.drawable.ic_lock)
            Hairline()
            LinkRow("Shizuku", a.shizuku, icon = R.drawable.ic_shield_check, value = if (shizuku.ready) "Connected" else "Off")
            Hairline()
            LinkRow("History", a.history, icon = R.drawable.ic_history)
        }
    }
    item { SectionTitle("Appearance") }
    item {
        GlassPanel(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = 18.dp, vertical = 6.dp)) {
            ToggleRow("Reduce animations", s.reducedMotion, { v -> a.edit { setReducedMotion(v) } }, "Stops the reactor, particles and large movements.")
            Hairline()
            ToggleRow("High refresh rate", s.highRefresh, { v -> a.edit { setHighRefresh(v) } }, "Runs SPARK at your screen's highest rate. Android can still lower it.")
            Hairline()
            ToggleRow("Glass blur", s.glassBlur, { v -> a.edit { setGlassBlur(v) } }, "Blurs what moves under the navigation bar. Needs Android 12 or later.")
        }
    }
    item { SectionTitle("Gaming sessions") }
    item {
        GlassPanel(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = 18.dp, vertical = 6.dp)) {
            ToggleRow("Measure game frame rate", s.measureFps, { v -> a.edit { setMeasureFps(v) } }, "Reads the game's frame times every 2 seconds. Needs Shizuku.")
            Hairline()
            ToggleRow("Heat alerts", s.heatAlerts, { v -> a.edit { setHeatAlerts(v) } }, "Notifies you when Android reports severe heat.")
            Hairline()
            var minutes by rememberSaveable(s.askAfterMinutes) { mutableFloatStateOf(s.askAfterMinutes.toFloat()) }
            Column(Modifier.padding(vertical = 10.dp)) {
                Text("Ask if you are still playing", style = MaterialTheme.typography.titleSmall)
                Note("After the game has been out of view for ${Math.round(minutes)} minutes. Needs usage access.")
                Slider(
                    minutes, { minutes = it }, Modifier.semantics { contentDescription = "Minutes before asking" }, valueRange = 2f..60f,
                    onValueChangeFinished = { val m = Math.round(minutes); a.edit { setAskAfter(m) } },
                    colors = SliderDefaults.colors(thumbColor = Spark.Neon, activeTrackColor = Spark.Neon, inactiveTrackColor = Color.White.copy(alpha = 0.12f)),
                )
            }
        }
    }
    item {
        GlassPanel(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = 18.dp, vertical = 6.dp)) {
            LinkRow("Error log", a.log, icon = R.drawable.ic_file_text)
            Hairline()
            LinkRow("About SPARK", a.about, icon = R.drawable.ic_info, value = BuildConfig.VERSION_NAME)
        }
    }
}

@Composable
fun ErrorLogScreen(log: String, onClear: () -> Unit, onBack: () -> Unit) = Page("Error log", onBack, actions = {
    if (log.isNotEmpty()) IconAction(R.drawable.ic_trash_2, "Clear log", onClear, tint = Spark.Grey)
}) {
    item { Note("Kept only on this device. Press and hold to copy a part of it.") }
    if (log.isEmpty()) item { Text("No errors recorded.", style = MaterialTheme.typography.titleSmall) }
    else item {
        SelectionContainer {
            Text(log, Modifier.horizontalScroll(rememberScrollState()), style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace), softWrap = false)
        }
    }
}

@Composable
fun AboutScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    Page("About", onBack) {
        item {
            Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                SparkIcon(R.drawable.spark_mark, tint = Color.Unspecified, size = 150.dp)
                Text("SPARK", style = MaterialTheme.typography.displaySmall)
                Note("Unlock your device's real potential.", Modifier.padding(top = 4.dp))
                Note("Version ${BuildConfig.VERSION_NAME}", Modifier.padding(top = 4.dp))
            }
        }
        item {
            GlassPanel(Modifier.fillMaxWidth()) {
                Text("What to expect", style = MaterialTheme.typography.titleMedium)
                Note("SPARK reduces interruptions and background work, and requests the settings Android offers for games. How much that helps depends on the phone and the game. It does not overclock, does not change a game's files, and does not promise more FPS.", Modifier.padding(top = 6.dp))
            }
        }
        item {
            GlassPanel(Modifier.fillMaxWidth()) {
                Text("Privacy", style = MaterialTheme.typography.titleMedium)
                Note("Profiles, sessions and logs stay on this device. SPARK has no account, no ads and no tracking. It uses the network only when you run a latency test.", Modifier.padding(top = 6.dp))
            }
        }
        item {
            GlassPanel(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = 18.dp, vertical = 6.dp)) {
                LinkRow("Shizuku", { context.openUrl("https://shizuku.rikka.app/") }, "Apache License 2.0", external = true)
                Hairline()
                LinkRow("Saira typeface", { context.openUrl("https://fonts.google.com/specimen/Saira+Semi+Condensed") }, "SIL Open Font License 1.1", external = true)
                Hairline()
                LinkRow("Lucide icons", { context.openUrl("https://lucide.dev/license") }, "ISC License", external = true)
                Hairline()
                LinkRow("Jetpack Compose, Room and Kotlin", { context.openUrl("https://www.apache.org/licenses/LICENSE-2.0") }, "Apache License 2.0", external = true)
            }
        }
    }
}
