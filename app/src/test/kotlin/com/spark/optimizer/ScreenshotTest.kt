package com.spark.optimizer

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import com.spark.core.metric.Metric
import com.spark.core.parse.FrameSample
import com.spark.core.parse.ThermalSensor
import com.spark.core.session.PreflightIssue
import com.spark.core.tweak.Access
import com.spark.core.tweak.Readiness
import com.spark.core.tweak.TweakId
import com.spark.optimizer.data.SessionRow
import com.spark.optimizer.data.SparkSettings
import com.spark.optimizer.data.ThermalSample
import com.spark.optimizer.games.InstalledApp
import com.spark.optimizer.network.NetworkStatus
import com.spark.optimizer.shizuku.ShizukuPhase
import com.spark.optimizer.shizuku.ShizukuStatus
import com.spark.optimizer.ui.MonitorState
import com.spark.optimizer.ui.PlanItem
import com.spark.optimizer.ui.design.Spark
import com.spark.optimizer.ui.design.SparkTheme
import com.spark.optimizer.ui.screens.*
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Renders every screen with real Android graphics and writes the pictures to build/screens. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xhdpi", application = android.app.Application::class)
class ScreenshotTest {
    @get:Rule val rule = createComposeRule()
    private val icon: suspend (String) -> androidx.compose.ui.graphics.ImageBitmap? = { Samples.icon(it) }

    private fun shoot(name: String, content: @Composable () -> Unit) {
        rule.setContent { SparkTheme(reducedMotion = true) { Box(Modifier.fillMaxSize().background(Spark.Black)) { content() } } }
        rule.waitForIdle()
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        val f = File("build/screens/$name.png").apply { parentFile!!.mkdirs() }
        f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue(f.length() > 5_000)
    }

    private val plan = TweakId.entries.map {
        PlanItem(it, if (it == TweakId.HEADS_UP) Readiness.NeedsAccess(Access.SHIZUKU) else if (it == TweakId.GAME_MODE) Readiness.NotSupported("This game does not offer Android's performance mode") else Readiness.Ready)
    }
    private val monitor = MonitorState(Samples.vitals, List(50) { 30f + 20f * kotlin.math.sin(it / 5f) }, List(50) { 60f + it / 10f })

    @Test fun cockpit() = shoot("cockpit") { CockpitScreen(CockpitState(Samples.vitals, games = Samples.games), CockpitActions(loadIcon = icon)) }
    @Test fun cockpitBare() = shoot("cockpit_bare") { CockpitScreen(CockpitState(Samples.bareVitals, games = emptyList(), leftovers = 2, needShizuku = 1), CockpitActions(loadIcon = icon)) }
    @Test fun cockpitSession() = shoot("cockpit_session") { CockpitScreen(CockpitState(Samples.vitals, Samples.session, games = Samples.games), CockpitActions(loadIcon = icon)) }
    @Test @Config(qualifiers = "w891dp-h411dp-land-xhdpi") fun cockpitLandscape() = shoot("cockpit_land") { CockpitScreen(CockpitState(Samples.vitals, games = Samples.games), CockpitActions(loadIcon = icon)) }
    @Test @Config(qualifiers = "w320dp-h640dp-xhdpi", fontScale = 1.3f) fun cockpitSmall() = shoot("cockpit_small") { CockpitScreen(CockpitState(Samples.vitals, games = Samples.games), CockpitActions(loadIcon = icon)) }
    @Test fun splash() = shoot("splash") { SplashScreen {} }
    @Test fun onboarding() = shoot("onboarding") { OnboardingScreen {} }
    @Test fun permissions() = shoot("permissions") {
        PermissionScreen(listOf(PermissionItem(R.drawable.ic_activity, "Notifications", "Shows the running session, heat warnings and an End button while you play.", true, "") {}, PermissionItem(R.drawable.ic_bell_off, "Do Not Disturb", "Lets a profile silence interruptions during a session.", false, "Open settings") {}), null) {}
    }
    @Test fun library() = shoot("library") { LibraryScreen(Samples.games, {}, {}, icon) }
    @Test fun libraryEmpty() = shoot("library_empty") { LibraryScreen(emptyList(), {}, {}, icon) }
    @Test fun addApp() = shoot("add") { AddAppScreen(Samples.games.map { it.app }, {}, {}, icon) }
    @Test fun details() = shoot("details") { GameDetailsScreen(Samples.games[0], plan, listOf(SessionRow(1, "a.a", "Alto", "PERFORMANCE", 0, 1_900_000, averageFps = 58f, lowestFps = 41f, batteryStart = 80, batteryEnd = 71)), null, GameActions(loadIcon = icon)) }
    @Test fun mode() = shoot("mode") { GamingModeScreen(Samples.games[0], plan, listOf(PreflightIssue(false, "Battery is at 14%.")), null, GameActions(loadIcon = icon)) }
    @Test fun session() = shoot("session") { GamingModeScreen(Samples.games[0], plan, emptyList(), Samples.session, GameActions(loadIcon = icon)) }
    @Test fun performance() = shoot("performance") { PerformanceScreen(monitor, Metric.Unavailable("This GPU does not publish its load."), Metric.Available(FrameSample(58f, 20f, 58), ""), {}, {}) }
    @Test fun performanceBare() = shoot("performance_bare") { PerformanceScreen(MonitorState(Samples.bareVitals), Metric.Unavailable("Android hides this from apps. Connect Shizuku to read it."), Metric.Unavailable("Start a gaming session to measure a game's frame rate."), {}, {}) }
    @Test fun thermal() = shoot("thermal") { ThermalScreen(monitor, Metric.Available(listOf(ThermalSensor("skin-therm", 3, 34f, 0), ThermalSensor("cpu0", 0, 51f, 1)), ""), List(80) { ThermalSample(it * 15000L, 30f + it / 20f, 0) }) {} }
    @Test fun memory() = shoot("memory") { MemoryScreen(monitor, Metric.Available(Samples.games.map { it.app to 420_000_000L }, ""), {}, {}, {}, icon) }
    @Test fun network() = shoot("network") { NetworkScreen(NetworkStatus(true, "Wi-Fi", true, false, false, Metric.Available(240f, ""), Metric.Available(-52, "")), "one.one.one.one", null, com.spark.optimizer.network.ProbeResult.Done("one.one.one.one", com.spark.optimizer.network.ProbeMethod.ICMP, com.spark.core.parse.PingSummary(10, 9, 8f, 14f, 31f)), {}, {}, {}) }
    @Test fun optimize() = shoot("optimize") { OptimizeScreen(OptimizeState(plan, vitals = Samples.vitals, usage = emptyList()), OptimizeActions(loadIcon = icon)) }
    @Test fun targets() = shoot("targets") { ChooseAppsScreen(Samples.games.map { it.app }, setOf("a.a"), { _, _ -> }, {}, icon) }
    @Test fun shizuku() = shoot("shizuku") { ShizukuScreen(ShizukuStatus(ShizukuPhase.READY, 2000, 13), {}, {}, {}, {}, {}) }
    @Test fun history() = shoot("history") { HistoryScreen(listOf(SessionRow(1, "a.a", "Alto's Odyssey", "EXTREME", 0, 1_900_000, endReason = "PROCESS_GONE")), emptyList(), {}, {}) }
    @Test fun settings() = shoot("settings") { SettingsScreen(SparkSettings(), ShizukuStatus(ShizukuPhase.NOT_RUNNING), SettingsActions()) }
    @Test fun about() = shoot("about") { AboutScreen {} }
}
