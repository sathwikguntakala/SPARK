package com.spark.optimizer

import android.app.Application
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.spark.core.session.ThermalLevel
import com.spark.core.shell.PrivilegedShell
import com.spark.core.shell.ShellRequest
import com.spark.core.shell.ShellResult
import com.spark.core.tweak.Access
import com.spark.core.tweak.GamingMode
import com.spark.core.tweak.JournalEntry
import com.spark.core.tweak.JournalState
import com.spark.core.tweak.OptimizationEngine
import com.spark.core.tweak.Outcome
import com.spark.core.tweak.Readiness
import com.spark.core.tweak.TweakContext
import com.spark.core.tweak.TweakId
import com.spark.optimizer.data.RoomJournal
import com.spark.optimizer.data.SparkDatabase
import com.spark.optimizer.games.AppCatalog
import com.spark.optimizer.games.AppPolicy
import com.spark.optimizer.games.GameLibrary
import com.spark.optimizer.games.InstalledApp
import com.spark.optimizer.monitor.DeviceMonitor
import com.spark.optimizer.tweaks.buildHandlers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Answers like a shell with a settings store, and records what it was asked. */
private class FakeShell(override var isReady: Boolean = true) : PrivilegedShell {
    val settings = mutableMapOf<String, String>()
    val calls = mutableListOf<String>()
    override suspend fun run(request: ShellRequest): ShellResult? {
        if (!isReady) return null
        // The real service builds the command the same way, so a refused request fails here too.
        val argv = com.spark.core.shell.ShellCommands.build(request)
        calls += argv.joinToString(" ")
        val out = when {
            argv.take(2) == listOf("settings", "get") -> settings[argv[3]] ?: "null"
            argv.take(2) == listOf("settings", "put") -> { settings[argv[3]] = argv[4]; "" }
            argv.take(2) == listOf("settings", "delete") -> { settings.remove(argv[3]); "" }
            else -> ""
        }
        return ShellResult(0, out, "")
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class DataTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private lateinit var db: SparkDatabase
    private val shell = FakeShell()

    @Before fun open() { db = Room.inMemoryDatabaseBuilder(app, SparkDatabase::class.java).allowMainThreadQueries().build() }
    @After fun close() = db.close()

    private fun install(pkg: String, game: Boolean, system: Boolean = false) {
        val pm = shadowOf(app.packageManager)
        val info = ApplicationInfo().apply {
            packageName = pkg; name = pkg; nonLocalizedLabel = pkg
            category = if (game) ApplicationInfo.CATEGORY_GAME else ApplicationInfo.CATEGORY_UNDEFINED
            flags = ApplicationInfo.FLAG_INSTALLED or if (system) ApplicationInfo.FLAG_SYSTEM else 0
        }
        pm.installPackage(android.content.pm.PackageInfo().apply { packageName = pkg; applicationInfo = info })
        val component = android.content.ComponentName(pkg, "$pkg.Main")
        pm.addActivityIfNotPresent(component)
        pm.addIntentFilterForActivity(component, IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) })
    }

    private fun engine(catalog: AppCatalog): OptimizationEngine {
        val (h, a) = buildHandlers(app, shell, DeviceMonitor(app, shell), catalog, AppPolicy(app))
        return OptimizationEngine(h, a, RoomJournal(db.changes()))
    }

    @Test fun `only declared games are detected and other apps can be added`() = runTest {
        install("com.example.game", true); install("com.example.notes", false)
        val catalog = AppCatalog(app)
        val library = GameLibrary(catalog, db.profiles())
        catalog.refresh()
        assertEquals(listOf("com.example.game"), library.games.first()!!.map { it.app.packageName })
        library.add("com.example.notes")
        assertEquals(2, library.games.first()!!.size)
        library.remove("com.example.game")
        assertEquals(listOf("com.example.notes"), library.games.first()!!.map { it.app.packageName })
    }

    @Test fun `profiles are separate and recent games come first`() = runTest {
        install("com.example.a", true); install("com.example.b", true)
        val catalog = AppCatalog(app)
        val library = GameLibrary(catalog, db.profiles())
        catalog.refresh()
        library.setMode("com.example.b", GamingMode.EXTREME)
        library.setTweak("com.example.b", TweakId.HEADS_UP, false)
        library.markPlayed("com.example.b")
        val games = library.games.first()!!
        assertEquals("com.example.b", games[0].app.packageName)
        assertEquals(GamingMode.EXTREME, games[0].mode)
        assertFalse(TweakId.HEADS_UP in games[0].tweaks)
        assertEquals(GamingMode.BALANCED, games[1].mode)
    }

    @Test fun `system apps, the launcher and spark can never be targets`() {
        val policy = AppPolicy(app)
        val guarded = policy.protectedPackages()
        assertTrue(app.packageName in guarded)
        assertFalse(policy.canTarget(InstalledApp("com.vendor.core", "Core", false, isSystem = true), guarded))
        assertFalse(policy.canTarget(InstalledApp("moe.shizuku.privileged.api", "Shizuku", false, false), guarded))
        assertTrue(policy.canTarget(InstalledApp("com.example.chat", "Chat", false, false), guarded))
    }

    @Test fun `animation scales are applied through the shell and restored exactly`() = runTest {
        val e = engine(AppCatalog(app))
        shell.settings["window_animation_scale"] = "1.0"
        val ctx = TweakContext(GamingMode.EXTREME, null)
        assertEquals(Outcome.APPLIED, e.apply(TweakId.ANIMATION_SCALE, ctx, 5).outcome)
        assertEquals("0.5", shell.settings["transition_animation_scale"])
        assertEquals(3, db.changes().outstanding(5).size)
        assertEquals(3, e.restore(5).restored)
        assertEquals("1.0", shell.settings["window_animation_scale"])
        assertFalse("transition_animation_scale" in shell.settings)
        assertTrue(db.changes().outstanding(null).isEmpty())
    }

    @Test fun `without shizuku its operations ask for it and nothing runs`() = runTest {
        shell.isReady = false
        val r = engine(AppCatalog(app)).readiness(TweakId.HEADS_UP, TweakContext(GamingMode.EXTREME, null))
        assertEquals(Readiness.NeedsAccess(Access.SHIZUKU), r)
        assertTrue(shell.calls.isEmpty())
    }

    @Test fun `losing shizuku mid session keeps the change on the restore list`() = runTest {
        val e = engine(AppCatalog(app))
        e.apply(TweakId.HEADS_UP, TweakContext(GamingMode.EXTREME, null), 9)
        shell.isReady = false
        assertEquals(1, e.restore(9).failed)
        shell.isReady = true
        assertEquals(1, e.restore().restored)
    }

    @Test @Config(sdk = [28]) fun `older android reports thermal status as unavailable`() {
        assertNull(DeviceMonitor(app, shell).thermal().valueOrNull())
    }

    @Test fun `thermal status is read from android`() {
        shadowOf(app.getSystemService(android.os.PowerManager::class.java)).setCurrentThermalStatus(3)
        assertEquals(ThermalLevel.SEVERE, DeviceMonitor(app, shell).thermal().valueOrNull())
    }

    @Test fun `the journal survives with its session`() = runTest {
        val j = RoomJournal(db.changes())
        val id = j.insert(JournalEntry(0, 1, TweakId.HEADS_UP, "HEADS_UP", null, "0", JournalState.PENDING))
        assertEquals(id, j.outstanding(1).single().id)
        assertTrue(j.outstanding(2).isEmpty())
        j.update(id, JournalState.RESTORED, "")
        assertTrue(j.outstanding().isEmpty())
    }
}
