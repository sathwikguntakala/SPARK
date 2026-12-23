package com.spark.optimizer.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.spark.core.tweak.Access
import com.spark.optimizer.AppContainer
import com.spark.optimizer.R
import com.spark.optimizer.session.SessionPhase
import com.spark.optimizer.shizuku.ShizukuBridge
import com.spark.optimizer.ui.design.Backdrop
import com.spark.optimizer.ui.design.BackdropGlass
import com.spark.optimizer.ui.design.BottomFade
import com.spark.optimizer.ui.design.LocalMotion
import com.spark.optimizer.ui.design.Spark
import com.spark.optimizer.ui.design.SparkIcon
import com.spark.optimizer.ui.design.backdropSource
import com.spark.optimizer.ui.design.rememberBackdrop
import com.spark.optimizer.ui.screens.*

object Routes {
    const val SPLASH = "splash"
    const val ONBOARDING = "onboarding"
    const val PERMISSIONS = "permissions?setup={setup}"
    const val COCKPIT = "cockpit"
    const val LIBRARY = "library"
    const val ADD = "library/add"
    const val GAME = "game/{pkg}"
    const val MODE = "mode/{pkg}"
    const val PERFORMANCE = "performance"
    const val THERMAL = "thermal"
    const val MEMORY = "memory"
    const val NETWORK = "network"
    const val OPTIMIZE = "optimize"
    const val TARGETS = "optimize/apps"
    const val SHIZUKU = "shizuku"
    const val HISTORY = "history"
    const val SETTINGS = "settings"
    const val LOG = "settings/log"
    const val ABOUT = "about"
    fun permissions(setup: Boolean) = "permissions?setup=$setup"
    fun game(pkg: String) = "game/$pkg"
    fun mode(pkg: String) = "mode/$pkg"
}

private data class Tab(val route: String, val label: String, val icon: Int)

private val TABS = listOf(
    Tab(Routes.COCKPIT, "Cockpit", R.drawable.ic_gauge),
    Tab(Routes.LIBRARY, "Games", R.drawable.ic_gamepad_2),
    Tab(Routes.PERFORMANCE, "Monitor", R.drawable.ic_activity),
    Tab(Routes.OPTIMIZE, "Optimize", R.drawable.ic_sliders_horizontal),
)

@Composable
fun SparkRoot(c: AppContainer, onboarded: Boolean, nav: NavHostController = rememberNavController()) {
    val backdrop = rememberBackdrop()
    val motion = LocalMotion.current
    val route = nav.currentBackStackEntryAsState().value?.destination?.route
    Box(Modifier.fillMaxSize().background(Spark.Black)) {
        Box(Modifier.fillMaxSize().backdropSource(backdrop, motion.blur && TABS.any { it.route == route }).background(Spark.Black)) {
            Graph(c, nav, onboarded, motion.reduced)
        }
        BottomFade(Modifier.align(Alignment.BottomCenter))
        AnimatedVisibility(
            TABS.any { it.route == route }, Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically(spring(dampingRatio = 0.8f, stiffness = 300f)) { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut(),
        ) { NavBar(backdrop, route) { nav.tab(it) } }
    }
}

private fun NavHostController.tab(route: String) = navigate(route) {
    popUpTo(Routes.COCKPIT) { saveState = true }
    launchSingleTop = true
    restoreState = true
}

@Composable
private fun NavBar(backdrop: Backdrop, current: String?, onSelect: (String) -> Unit) = BackdropGlass(
    backdrop, Modifier.navigationBarsPadding().padding(start = 20.dp, end = 20.dp, bottom = 14.dp).widthIn(max = 480.dp).fillMaxWidth(),
) {
    val index = TABS.indexOfFirst { it.route == current }.coerceAtLeast(0)
    val at by animateFloatAsState(index.toFloat(), spring(dampingRatio = 0.68f, stiffness = 420f), label = "tab")
    Row(
        Modifier.fillMaxWidth().height(66.dp).selectableGroup().drawBehind {
            // The lit lens follows the selected tab.
            val w = size.width / TABS.size
            val x = w * at
            drawCircle(
                Brush.radialGradient(listOf(Spark.Neon.copy(alpha = 0.26f), Color.Transparent), Offset(x + w / 2, size.height), w * 0.62f),
                w * 0.62f, Offset(x + w / 2, size.height),
            )
            drawRoundRect(Spark.Neon, Offset(x + w / 2 - 12.dp.toPx(), size.height - 3.dp.toPx()), Size(24.dp.toPx(), 2.dp.toPx()), CornerRadius(2.dp.toPx()))
        },
    ) {
        TABS.forEachIndexed { i, t ->
            val on = i == index
            Column(
                Modifier.weight(1f).height(66.dp).selectable(on, remember { MutableInteractionSource() }, null, role = Role.Tab) { onSelect(t.route) },
                Arrangement.Center, Alignment.CenterHorizontally,
            ) {
                SparkIcon(t.icon, Modifier.graphicsLayer { val s = 1f + 0.12f * (1f - kotlin.math.abs(at - i)).coerceIn(0f, 1f); scaleX = s; scaleY = s }, if (on) Spark.Neon else Spark.Grey)
                Text(t.label, Modifier.padding(top = 3.dp), style = MaterialTheme.typography.labelSmall, color = if (on) Spark.White else Spark.Grey)
            }
        }
    }
}

@Composable
private fun Graph(c: AppContainer, nav: NavHostController, onboarded: Boolean, reduced: Boolean) {
    val context = LocalContext.current
    val icon: suspend (String) -> androidx.compose.ui.graphics.ImageBitmap? = { c.catalog.icon(it) }
    val back: () -> Unit = { nav.popBackStack() }
    val grant: (Access) -> Unit = { a ->
        when (a) {
            Access.SHIZUKU -> nav.navigate(Routes.SHIZUKU)
            Access.WRITE_SETTINGS -> context.openSettings(Settings.ACTION_MANAGE_WRITE_SETTINGS, forThisApp = true)
            Access.NOTIFICATION_POLICY -> context.openSettings(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
            Access.NONE -> Unit
        }
    }
    val open: (Dest) -> Unit = { d ->
        when (d) {
            Dest.PERFORMANCE -> nav.tab(Routes.PERFORMANCE)
            Dest.THERMAL -> nav.navigate(Routes.THERMAL)
            Dest.MEMORY -> nav.navigate(Routes.MEMORY)
            Dest.NETWORK -> nav.navigate(Routes.NETWORK)
            Dest.STORAGE -> context.openSettings(Settings.ACTION_INTERNAL_STORAGE_SETTINGS)
            Dest.SETTINGS -> nav.navigate(Routes.SETTINGS)
            Dest.LIBRARY -> nav.tab(Routes.LIBRARY)
        }
    }
    val first = if (onboarded) Routes.COCKPIT else Routes.ONBOARDING

    NavHost(
        nav, Routes.SPLASH,
        enterTransition = { if (reduced) fadeIn() else fadeIn(spring(stiffness = 500f)) + scaleIn(spring(dampingRatio = 0.85f, stiffness = 380f), 0.94f) },
        exitTransition = { fadeOut(spring(stiffness = 900f)) },
        popEnterTransition = { if (reduced) fadeIn() else fadeIn(spring(stiffness = 500f)) + scaleIn(spring(dampingRatio = 0.85f, stiffness = 380f), 1.04f) },
        popExitTransition = { if (reduced) fadeOut() else fadeOut(spring(stiffness = 700f)) + scaleOut(targetScale = 0.94f) },
    ) {
        composable(Routes.SPLASH) {
            var done by remember { mutableIntStateOf(0) }
            SplashScreen { if (done++ == 0) nav.navigate(first) { popUpTo(Routes.SPLASH) { inclusive = true } } }
        }
        composable(Routes.ONBOARDING) {
            OnboardingScreen { nav.navigate(Routes.permissions(true)) }
        }
        composable(Routes.PERMISSIONS, listOf(navArgument("setup") { type = NavType.BoolType; defaultValue = false })) { entry ->
            val setup = entry.arguments?.getBoolean("setup") == true
            val items = permissionItems(c, grant)
            val vm = viewModel { SettingsViewModel(c) }
            PermissionScreen(items, back, if (!setup) null else {
                {
                    vm.edit { setOnboarded(true) }
                    nav.navigate(Routes.COCKPIT) { popUpTo(nav.graph.id) { inclusive = true } }
                }
            })
        }
        composable(Routes.COCKPIT) {
            val vm = viewModel { CockpitViewModel(c) }
            val apps = viewModel { LibraryViewModel(c) }
            LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { apps.refresh() }
            val vitals by vm.vitals.collectAsStateWithLifecycle()
            val session by vm.session.collectAsStateWithLifecycle()
            val summary by vm.summary.collectAsStateWithLifecycle()
            val games by vm.games.collectAsStateWithLifecycle()
            val leftovers by vm.leftovers.collectAsStateWithLifecycle()
            val needShizuku by vm.needShizuku.collectAsStateWithLifecycle()
            val restoring by vm.restoring.collectAsStateWithLifecycle()
            CockpitScreen(
                CockpitState(vitals, session, summary, games, leftovers.size, restoring, needShizuku),
                remember(vm) {
                    CockpitActions(open, { pkg -> nav.navigate(Routes.mode(pkg)) }, vm::restore, vm::dismissSummary, icon) { nav.navigate(Routes.SHIZUKU) }
                },
            )
        }
        composable(Routes.LIBRARY) {
            val vm = viewModel { LibraryViewModel(c) }
            LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refresh() }
            val games by vm.games.collectAsStateWithLifecycle()
            LibraryScreen(games, { nav.navigate(Routes.game(it)) }, { nav.navigate(Routes.ADD) }, icon)
        }
        composable(Routes.ADD) {
            val vm = viewModel { LibraryViewModel(c) }
            val apps by vm.candidates.collectAsStateWithLifecycle()
            AddAppScreen(apps, vm::add, back, icon)
        }
        for (r in listOf(Routes.GAME, Routes.MODE)) composable(r) { entry ->
            val pkg = entry.arguments?.getString("pkg").orEmpty()
            val vm = viewModel { GameViewModel(c, pkg) }
            LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.recheck() }
            val shizuku by c.shizuku.status.collectAsStateWithLifecycle()
            LaunchedEffect(shizuku.ready) { vm.recheck() }
            val game by vm.game.collectAsStateWithLifecycle()
            val plan by vm.plan.collectAsStateWithLifecycle()
            val active by vm.active.collectAsStateWithLifecycle()
            val actions = remember(vm) {
                GameActions(
                    back = back, mode = vm::setMode, toggle = vm::setTweak, openGamingMode = { nav.navigate(Routes.mode(pkg)) },
                    remove = { vm.remove(); back() }, fix = grant, chooseApps = { nav.navigate(Routes.TARGETS) },
                    start = vm::start, launch = { vm.launch(context) }, end = vm::end, stillPlaying = vm::confirmPlaying, dismissSummary = vm::dismissSummary, loadIcon = icon,
                )
            }
            if (r == Routes.GAME) {
                val sessions by vm.sessions.collectAsStateWithLifecycle()
                GameDetailsScreen(game, plan, sessions, active, actions)
            } else {
                val issues by vm.issues.collectAsStateWithLifecycle()
                // Applying has finished and the player already asked for the game, so open it.
                LaunchedEffect(active?.phase) { if (active?.phase == SessionPhase.READY_TO_LAUNCH) vm.launch(context) }
                val summary by vm.summary.collectAsStateWithLifecycle()
                GamingModeScreen(game, plan, issues, active, actions, summary?.takeIf { it.row.packageName == pkg })
            }
        }
        composable(Routes.PERFORMANCE) {
            val vm = viewModel { MonitorViewModel(c) }
            val s by vm.state.collectAsStateWithLifecycle()
            val gpu by vm.gpu.collectAsStateWithLifecycle()
            val frames by vm.gameFrames.collectAsStateWithLifecycle()
            PerformanceScreen(s, gpu, frames, open) { nav.navigate(Routes.SHIZUKU) }
        }
        composable(Routes.THERMAL) {
            val vm = viewModel { MonitorViewModel(c) }
            val s by vm.state.collectAsStateWithLifecycle()
            val sensors by vm.sensors.collectAsStateWithLifecycle()
            val history by vm.thermalHistory.collectAsStateWithLifecycle()
            ThermalScreen(s, sensors, history, back)
        }
        composable(Routes.MEMORY) {
            val vm = viewModel { MonitorViewModel(c) }
            val s by vm.state.collectAsStateWithLifecycle()
            val apps by vm.appMemory.collectAsStateWithLifecycle()
            MemoryScreen(s, apps, back, { nav.navigate(Routes.TARGETS) }, { nav.navigate(Routes.SHIZUKU) }, icon)
        }
        composable(Routes.NETWORK) {
            val vm = viewModel { NetworkViewModel(c) }
            val status by vm.status.collectAsStateWithLifecycle()
            val host by vm.host.collectAsStateWithLifecycle()
            val progress by vm.progress.collectAsStateWithLifecycle()
            val result by vm.result.collectAsStateWithLifecycle()
            NetworkScreen(status, host, progress, result, vm::test, vm::cancel, back)
        }
        composable(Routes.OPTIMIZE) {
            val vm = viewModel { OptimizeViewModel(c) }
            LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.recheck() }
            val shizuku by c.shizuku.status.collectAsStateWithLifecycle()
            LaunchedEffect(shizuku.ready) { vm.recheck() }
            val plan by vm.plan.collectAsStateWithLifecycle()
            val reports by vm.reports.collectAsStateWithLifecycle()
            val busy by vm.busy.collectAsStateWithLifecycle()
            val outstanding by vm.outstanding.collectAsStateWithLifecycle()
            val restored by vm.restored.collectAsStateWithLifecycle()
            val usage by vm.usage.collectAsStateWithLifecycle()
            val chosen by vm.chosen.collectAsStateWithLifecycle()
            val session by vm.session.collectAsStateWithLifecycle()
            val vitals by vm.vitals.collectAsStateWithLifecycle()
            OptimizeScreen(
                OptimizeState(plan, reports, busy, outstanding, restored, usage, chosen.size, session != null, vitals),
                remember(vm) {
                    OptimizeActions(
                        vm::apply, vm::restoreAll, grant, { nav.navigate(Routes.TARGETS) }, { nav.navigate(Routes.HISTORY) },
                        { context.openSettings(Settings.ACTION_USAGE_ACCESS_SETTINGS, forThisApp = true) }, icon,
                    )
                },
            )
        }
        composable(Routes.TARGETS) {
            val vm = viewModel { OptimizeViewModel(c) }
            LaunchedEffect(vm) { vm.loadTargets() }
            val apps by vm.targets.collectAsStateWithLifecycle()
            val chosen by vm.chosen.collectAsStateWithLifecycle()
            ChooseAppsScreen(apps, chosen, vm::toggleTarget, back, icon)
        }
        composable(Routes.SHIZUKU) {
            val vm = viewModel { ShizukuViewModel(c) }
            LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refresh() }
            val status by vm.status.collectAsStateWithLifecycle()
            ShizukuScreen(status, vm::request, vm::reconnect, vm::refresh, {
                context.packageManager.getLaunchIntentForPackage(ShizukuBridge.PACKAGE)?.let(context::startActivity)
            }, back)
        }
        composable(Routes.HISTORY) {
            val vm = viewModel { HistoryViewModel(c) }
            val sessions by vm.sessions.collectAsStateWithLifecycle()
            val changes by vm.changes.collectAsStateWithLifecycle()
            HistoryScreen(sessions, changes, vm::clear, back)
        }
        composable(Routes.SETTINGS) {
            val vm = viewModel { SettingsViewModel(c) }
            val s by vm.settings.collectAsStateWithLifecycle()
            val shizuku by c.shizuku.status.collectAsStateWithLifecycle()
            SettingsScreen(s, shizuku, remember(vm) {
                SettingsActions(
                    vm::edit, { nav.navigate(Routes.permissions(false)) }, { nav.navigate(Routes.SHIZUKU) },
                    { nav.navigate(Routes.HISTORY) }, { nav.navigate(Routes.ABOUT) }, { nav.navigate(Routes.LOG) }, back,
                )
            })
        }
        composable(Routes.LOG) {
            val vm = viewModel { SettingsViewModel(c) }
            LaunchedEffect(vm) { vm.loadLog() }
            val log by vm.log.collectAsStateWithLifecycle()
            ErrorLogScreen(log, vm::clearLog, back)
        }
        composable(Routes.ABOUT) { AboutScreen(back) }
    }
}

@Composable
private fun permissionItems(c: AppContainer, grant: (Access) -> Unit): List<PermissionItem> {
    val context = LocalContext.current
    // Grants happen outside SPARK, so everything is read again on return.
    var version by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { version++; c.shizuku.refresh() }
    val shizuku by c.shizuku.status.collectAsStateWithLifecycle()
    val nm = context.getSystemService(android.app.NotificationManager::class.java)
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        version++
        val activity = context as? Activity
        // After two refusals Android stops showing the dialog, so go to the settings page instead.
        if (!granted && Build.VERSION.SDK_INT >= 33 && activity?.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS) == false) {
            context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
        }
    }
    return remember(version, shizuku) {
        listOf(
            PermissionItem(R.drawable.ic_activity, "Notifications", "Shows the running session, heat warnings and an End button while you play.", nm.areNotificationsEnabled(), "Allow notifications") {
                if (Build.VERSION.SDK_INT >= 33) ask.launch(Manifest.permission.POST_NOTIFICATIONS)
                else context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
            },
            PermissionItem(R.drawable.ic_bell_off, "Do Not Disturb", "Lets a profile silence interruptions during a session.", nm.isNotificationPolicyAccessGranted, "Open settings") { grant(Access.NOTIFICATION_POLICY) },
            PermissionItem(R.drawable.ic_sliders_horizontal, "Modify system settings", "Used only for adaptive brightness and screen timeout.", Settings.System.canWrite(context), "Open settings") { grant(Access.WRITE_SETTINGS) },
            PermissionItem(R.drawable.ic_timer, "Usage access", "Shows screen time per app, and tells SPARK when a game has left the screen.", c.usage.hasAccess(), "Open settings") {
                context.openSettings(Settings.ACTION_USAGE_ACCESS_SETTINGS, forThisApp = true)
            },
            PermissionItem(R.drawable.ic_shield_check, "Shizuku", "Unlocks CPU load, game frame rate and advanced operations. Works without root.", shizuku.ready, "Set up Shizuku") { grant(Access.SHIZUKU) },
        )
    }
}
