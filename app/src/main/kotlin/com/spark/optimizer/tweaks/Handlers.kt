package com.spark.optimizer.tweaks

import android.app.NotificationManager
import android.content.ContentResolver
import android.content.Context
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import com.spark.core.parse.GameModeParser
import com.spark.core.parse.PsParser
import com.spark.core.shell.AllowedSetting
import com.spark.core.shell.PrivilegedShell
import com.spark.core.shell.ShellCommands
import com.spark.core.shell.ShellOp
import com.spark.core.shell.ShellResult
import com.spark.core.shell.run
import com.spark.core.tweak.Access
import com.spark.core.tweak.ActionHandler
import com.spark.core.tweak.ActionResult
import com.spark.core.tweak.Change
import com.spark.core.tweak.Readiness
import com.spark.core.tweak.TweakContext
import com.spark.core.tweak.TweakHandler
import com.spark.core.tweak.TweakId
import com.spark.optimizer.games.AppCatalog
import com.spark.optimizer.games.AppPolicy
import com.spark.optimizer.monitor.DeviceMonitor
import kotlinx.coroutines.delay

private const val LOST = "Shizuku is not connected"

/** Checks shared by every operation: Android version first, then access. */
private fun gate(context: Context, shell: PrivilegedShell, id: TweakId): Readiness {
    if (Build.VERSION.SDK_INT < id.minSdk) {
        return Readiness.NotSupported("Needs Android ${androidName(id.minSdk)} or later")
    }
    val granted = when (id.access) {
        Access.NONE -> true
        Access.WRITE_SETTINGS -> Settings.System.canWrite(context)
        Access.NOTIFICATION_POLICY -> context.getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted
        Access.SHIZUKU -> shell.isReady
    }
    return if (granted) Readiness.Ready else Readiness.NeedsAccess(id.access)
}

fun androidName(sdk: Int) = when (sdk) {
    26 -> "8.0"; 27 -> "8.1"; 28 -> "9"; 29 -> "10"; 30 -> "11"; 31 -> "12"; 32 -> "12L"
    else -> (sdk - 20).toString()
}

private fun ShellResult?.orFail(): ShellResult {
    val r = this ?: error(LOST)
    if (!r.ok) error(r.stderr.lineSequence().firstOrNull { it.isNotBlank() } ?: "The operation was refused")
    return r
}

/** Some system services apply a value a moment after the call returns. */
private suspend fun settle(done: () -> Boolean) {
    repeat(15) { if (done()) return; delay(100) }
}

class DoNotDisturbHandler(private val context: Context, private val shell: PrivilegedShell) : TweakHandler {
    override val id = TweakId.DO_NOT_DISTURB
    private val nm = context.getSystemService(NotificationManager::class.java)
    override suspend fun readiness(ctx: TweakContext) = gate(context, shell, id)
    override suspend fun plan(ctx: TweakContext): List<Change> {
        val now = nm.currentInterruptionFilter
        // Never loosen a stricter mode the user turned on.
        val stricter = now == NotificationManager.INTERRUPTION_FILTER_NONE || now == NotificationManager.INTERRUPTION_FILTER_ALARMS
        val want = if (stricter) now else NotificationManager.INTERRUPTION_FILTER_PRIORITY
        return listOf(Change("interruption_filter", now.toString(), want.toString()))
    }
    override suspend fun read(target: String) = nm.currentInterruptionFilter.toString()
    override suspend fun write(target: String, value: String?) {
        val v = value?.toInt() ?: NotificationManager.INTERRUPTION_FILTER_ALL
        nm.setInterruptionFilter(v)
        settle { nm.currentInterruptionFilter == v }
    }
}

/** Public Settings.System values, written with the "Modify system settings" permission. */
class SystemSettingHandler(
    private val context: Context,
    private val shell: PrivilegedShell,
    override val id: TweakId,
    private val key: String,
    private val desired: (TweakContext, String?) -> String,
) : TweakHandler {
    override suspend fun readiness(ctx: TweakContext) = gate(context, shell, id)
    override suspend fun plan(ctx: TweakContext) = read(key).let { now -> listOf(Change(key, now, desired(ctx, now))) }
    override suspend fun read(target: String): String? = Settings.System.getString(context.contentResolver, target)
    override suspend fun write(target: String, value: String?) {
        check(Settings.System.putString(context.contentResolver, target, value)) { "Android refused the setting" }
    }
}

class PauseSyncHandler(private val context: Context, private val shell: PrivilegedShell) : TweakHandler {
    override val id = TweakId.PAUSE_SYNC
    override suspend fun readiness(ctx: TweakContext) = gate(context, shell, id)
    override suspend fun plan(ctx: TweakContext) = listOf(Change("auto_sync", read("auto_sync"), "false"))
    override suspend fun read(target: String) = ContentResolver.getMasterSyncAutomatically().toString()
    override suspend fun write(target: String, value: String?) {
        val v = value != "false"
        ContentResolver.setMasterSyncAutomatically(v)
        settle { ContentResolver.getMasterSyncAutomatically() == v }
    }
}

/** Allowlisted settings keys that only the shell user can write. */
class ShellSettingHandler(
    private val context: Context,
    private val shell: PrivilegedShell,
    override val id: TweakId,
    private val check: () -> Readiness = { Readiness.Ready },
    private val desired: (TweakContext) -> Map<AllowedSetting, String>,
) : TweakHandler {
    override suspend fun readiness(ctx: TweakContext): Readiness =
        gate(context, shell, id).let { if (it == Readiness.Ready) check() else it }

    override suspend fun plan(ctx: TweakContext) = desired(ctx).map { (s, v) -> Change(s.name, read(s.name), v) }

    override suspend fun read(target: String): String? {
        val s = AllowedSetting.valueOf(target)
        return shell.run(ShellOp.SETTING_GET, s.namespace, s.key).orFail().stdout.trim().takeIf { it != "null" && it.isNotEmpty() }
    }

    override suspend fun write(target: String, value: String?) {
        val s = AllowedSetting.valueOf(target)
        if (value == null) shell.run(ShellOp.SETTING_DELETE, s.namespace, s.key).orFail()
        else shell.run(ShellOp.SETTING_PUT, s.namespace, s.key, value).orFail()
    }
}

class GameModeHandler(private val context: Context, private val shell: PrivilegedShell) : TweakHandler {
    override val id = TweakId.GAME_MODE
    private fun want(ctx: TweakContext) = if (ctx.mode.savesPower) "battery" else "performance"

    override suspend fun readiness(ctx: TweakContext): Readiness {
        val g = gate(context, shell, id)
        if (g != Readiness.Ready) return g
        val pkg = ctx.gamePackage ?: return Readiness.NotSupported("Choose a game first")
        val modes = GameModeParser.parse(shell.run(ShellOp.GAME_MODE_LIST, pkg).orFail().stdout)
        return if (want(ctx) in modes.available && modes.current in ShellCommands.GAME_MODES) Readiness.Ready
        else Readiness.NotSupported("This game does not offer Android's ${want(ctx)} mode")
    }

    override suspend fun plan(ctx: TweakContext): List<Change> {
        val pkg = ctx.gamePackage ?: return emptyList()
        return listOf(Change(pkg, read(pkg), want(ctx)))
    }

    override suspend fun read(target: String) =
        GameModeParser.parse(shell.run(ShellOp.GAME_MODE_LIST, target).orFail().stdout).current

    override suspend fun write(target: String, value: String?) {
        shell.run(ShellOp.GAME_MODE_SET, target, value ?: "standard").orFail()
    }
}

class RestrictAppsHandler(
    private val context: Context, private val shell: PrivilegedShell,
    private val catalog: AppCatalog, private val policy: AppPolicy,
) : TweakHandler {
    override val id = TweakId.RESTRICT_APPS

    override suspend fun readiness(ctx: TweakContext): Readiness {
        val g = gate(context, shell, id)
        return if (g == Readiness.Ready && ctx.chosenApps.isEmpty()) Readiness.NotSupported(CHOOSE_APPS) else g
    }

    override suspend fun plan(ctx: TweakContext) = targets(ctx, catalog, policy).mapNotNull { pkg ->
        // Buckets above "rare" are already stricter. Unknown buckets, such as exempt apps, are not touched.
        val now = read(pkg)
        if (now == null || now == "restricted") null else Change(pkg, now, "rare")
    }

    override suspend fun read(target: String): String? =
        shell.run(ShellOp.BUCKET_GET, target).orFail().stdout.trim().toIntOrNull()?.let { ShellCommands.BUCKETS[it] }

    override suspend fun write(target: String, value: String?) {
        shell.run(ShellOp.BUCKET_SET, target, value ?: "active").orFail()
    }
}

class BatterySaverHandler(private val context: Context, private val shell: PrivilegedShell) : TweakHandler {
    override val id = TweakId.BATTERY_SAVER
    private val pm = context.getSystemService(PowerManager::class.java)
    override suspend fun readiness(ctx: TweakContext): Readiness {
        val g = gate(context, shell, id)
        val charging = context.getSystemService(BatteryManager::class.java).isCharging
        return if (g == Readiness.Ready && charging) Readiness.NotSupported("Android keeps Battery Saver off while charging") else g
    }
    override suspend fun plan(ctx: TweakContext) = listOf(Change("power_save", read("power_save"), "1"))
    override suspend fun read(target: String) = if (pm.isPowerSaveMode) "1" else "0"
    override suspend fun write(target: String, value: String?) {
        val v = value ?: "0"
        shell.run(ShellOp.POWER_SAVER_SET, v).orFail()
        settle { pm.isPowerSaveMode == (v == "1") }
    }
}

class CloseAppsAction(
    private val context: Context, private val shell: PrivilegedShell,
    private val catalog: AppCatalog, private val policy: AppPolicy,
) : ActionHandler {
    override val id = TweakId.CLOSE_APPS

    override suspend fun readiness(ctx: TweakContext): Readiness {
        val g = gate(context, shell, id)
        return if (g == Readiness.Ready && ctx.chosenApps.isEmpty()) Readiness.NotSupported(CHOOSE_APPS) else g
    }

    override suspend fun perform(ctx: TweakContext): ActionResult {
        val before = running()
        val targets = targets(ctx, catalog, policy).filter { it in before }
        if (targets.isEmpty()) return ActionResult(true, "None of the chosen apps were running")
        targets.forEach { shell.run(ShellOp.KILL_BACKGROUND, it).orFail() }
        delay(600)
        val after = running()
        val closed = targets.count { it !in after }
        val kept = targets.size - closed
        val detail = "Closed $closed of ${targets.size} running" + if (kept > 0) ". Android kept the rest open" else ""
        return ActionResult(closed > 0, detail)
    }

    private suspend fun running() =
        PsParser.byPackage(PsParser.parse(shell.run(ShellOp.LIST_PROCESSES).orFail().stdout)).keys
}

private const val CHOOSE_APPS = "Choose apps in the Optimization Center first"

private fun targets(ctx: TweakContext, catalog: AppCatalog, policy: AppPolicy): List<String> {
    val guarded = policy.protectedPackages()
    return ctx.chosenApps.filter { pkg ->
        pkg != ctx.gamePackage && catalog.find(pkg)?.let { policy.canTarget(it, guarded) } == true
    }
}

fun buildHandlers(
    context: Context, shell: PrivilegedShell, monitor: DeviceMonitor, catalog: AppCatalog, policy: AppPolicy,
): Pair<List<TweakHandler>, List<ActionHandler>> {
    fun maxHz() = monitor.display().valueOrNull()?.maxHz ?: 60f
    val handlers = listOf(
        DoNotDisturbHandler(context, shell),
        SystemSettingHandler(context, shell, TweakId.BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE) { ctx, _ ->
            if (ctx.mode.savesPower) "1" else "0"
        },
        SystemSettingHandler(context, shell, TweakId.SCREEN_TIMEOUT, Settings.System.SCREEN_OFF_TIMEOUT) { ctx, now ->
            val current = now?.toLongOrNull() ?: 0
            // Move in the wanted direction only: a longer or shorter choice of the user's own stays.
            if (ctx.mode.savesPower) minOf(current.takeIf { it > 0 } ?: 30_000, 30_000).toString()
            else maxOf(current, 600_000).toString()
        },
        PauseSyncHandler(context, shell),
        GameModeHandler(context, shell),
        ShellSettingHandler(
            context, shell, TweakId.REFRESH_RATE,
            check = {
                if (maxHz() > 61f) Readiness.Ready
                else Readiness.NotSupported("This screen reports only ${Math.round(maxHz())} Hz")
            },
        ) {
            if (it.mode.savesPower) mapOf(AllowedSetting.PEAK_REFRESH to "60", AllowedSetting.MIN_REFRESH to "0")
            else maxHz().toString().let { hz -> mapOf(AllowedSetting.PEAK_REFRESH to hz, AllowedSetting.MIN_REFRESH to hz) }
        },
        ShellSettingHandler(context, shell, TweakId.ANIMATION_SCALE) {
            mapOf(
                AllowedSetting.WINDOW_ANIMATION to "0.5", AllowedSetting.TRANSITION_ANIMATION to "0.5",
                AllowedSetting.ANIMATOR_DURATION to "0.5",
            )
        },
        ShellSettingHandler(context, shell, TweakId.HEADS_UP) { mapOf(AllowedSetting.HEADS_UP to "0") },
        RestrictAppsHandler(context, shell, catalog, policy),
        BatterySaverHandler(context, shell),
    )
    return handlers to listOf(CloseAppsAction(context, shell, catalog, policy))
}
