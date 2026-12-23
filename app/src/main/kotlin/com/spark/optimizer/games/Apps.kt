package com.spark.optimizer.games

import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.provider.Settings
import android.provider.Telephony
import android.telecom.TelecomManager
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import com.spark.core.shell.ShellCommands
import com.spark.core.tweak.GamingMode
import com.spark.core.tweak.TweakId
import com.spark.optimizer.data.GameProfile
import com.spark.optimizer.data.ProfileDao
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

data class InstalledApp(val packageName: String, val label: String, val isGame: Boolean, val isSystem: Boolean)

data class LibraryGame(val app: InstalledApp, val profile: GameProfile) {
    val mode get() = profile.gamingMode
    val tweaks get() = profile.enabledTweaks
}

val GameProfile.gamingMode get() = GamingMode.entries.firstOrNull { it.name == mode } ?: GamingMode.BALANCED

val GameProfile.enabledTweaks: Set<TweakId>
    get() = tweaks?.split(',')?.mapNotNull { n -> TweakId.entries.firstOrNull { it.name == n } }?.toSet()
        ?: gamingMode.defaults

/**
 * Apps with a launcher icon. The manifest declares that query, so SPARK does not need
 * the broad QUERY_ALL_PACKAGES permission.
 */
class AppCatalog(private val context: Context) {
    private val pm = context.packageManager
    private val _apps = MutableStateFlow<List<InstalledApp>?>(null)
    val apps: Flow<List<InstalledApp>?> = _apps

    private val icons = object : LruCache<String, ImageBitmap>(ICON_CACHE_KB) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4 / 1024
    }

    suspend fun refresh() = withContext(Dispatchers.IO) {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        _apps.value = pm.queryIntentActivities(intent, 0)
            .map { it.activityInfo.applicationInfo }
            .distinctBy { it.packageName }
            .filter { it.packageName != context.packageName }
            .map { InstalledApp(it.packageName, pm.getApplicationLabel(it).toString(), it.isGame(), it.isSystem()) }
            .sortedBy { it.label.lowercase() }
    }

    fun find(pkg: String): InstalledApp? = _apps.value?.firstOrNull { it.packageName == pkg } ?: try {
        val i = pm.getApplicationInfo(pkg, 0)
        InstalledApp(pkg, pm.getApplicationLabel(i).toString(), i.isGame(), i.isSystem())
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }

    fun cachedIcon(pkg: String): ImageBitmap? = icons.get(pkg)

    suspend fun icon(pkg: String): ImageBitmap? = cachedIcon(pkg) ?: withContext(Dispatchers.IO) {
        try {
            pm.getApplicationIcon(pkg).toBitmap(ICON_PX, ICON_PX).asImageBitmap().also { icons.put(pkg, it) }
        } catch (_: PackageManager.NameNotFoundException) {
            null
        }
    }

    /** What the developer declared. SPARK has no built-in list of games. */
    @Suppress("DEPRECATION")
    private fun ApplicationInfo.isGame() =
        category == ApplicationInfo.CATEGORY_GAME || flags and ApplicationInfo.FLAG_IS_GAME != 0

    private fun ApplicationInfo.isSystem() =
        flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0

    private companion object {
        const val ICON_PX = 144
        const val ICON_CACHE_KB = 6 * 1024
    }
}

class GameLibrary(private val catalog: AppCatalog, private val dao: ProfileDao) {
    /** Null while the installed apps are still being read. Most recently played first. */
    val games: Flow<List<LibraryGame>?> = combine(catalog.apps, dao.all()) { apps, profiles ->
        val byPkg = profiles.associateBy { it.packageName }
        apps?.mapNotNull { app ->
            val p = byPkg[app.packageName] ?: GameProfile(app.packageName)
            if (p.hidden || !(app.isGame || p.addedByUser)) null else LibraryGame(app, p)
        }?.sortedWith(compareByDescending<LibraryGame> { it.profile.lastPlayedAt ?: 0L }.thenBy { it.app.label.lowercase() })
    }.flowOn(Dispatchers.Default)

    fun game(pkg: String): Flow<LibraryGame?> = dao.all().map { all ->
        catalog.find(pkg)?.let { LibraryGame(it, all.firstOrNull { p -> p.packageName == pkg } ?: GameProfile(pkg)) }
    }.flowOn(Dispatchers.IO)

    suspend fun add(pkg: String) = edit(pkg) { it.copy(addedByUser = true, hidden = false) }
    suspend fun remove(pkg: String) = edit(pkg) { it.copy(addedByUser = false, hidden = true) }
    suspend fun setMode(pkg: String, mode: GamingMode) = edit(pkg) { it.copy(mode = mode.name, tweaks = null) }
    suspend fun markPlayed(pkg: String) = edit(pkg) { it.copy(lastPlayedAt = System.currentTimeMillis()) }

    suspend fun setTweak(pkg: String, id: TweakId, on: Boolean) = edit(pkg) { p ->
        val next = if (on) p.enabledTweaks + id else p.enabledTweaks - id
        p.copy(tweaks = if (next == p.gamingMode.defaults) null else next.joinToString(",") { it.name })
    }

    private suspend fun edit(pkg: String, change: (GameProfile) -> GameProfile) =
        dao.save(change(dao.find(pkg) ?: GameProfile(pkg)))
}

/** Decides which apps may be closed or restricted. Anything the system or the player relies on is excluded. */
class AppPolicy(private val context: Context) {
    fun protectedPackages(): Set<String> = buildSet {
        val pm = context.packageManager
        add(context.packageName)
        pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)
            .forEach { add(it.activityInfo.packageName) }
        context.getSystemService(TelecomManager::class.java)?.defaultDialerPackage?.let(::add)
        runCatching { Telephony.Sms.getDefaultSmsPackage(context) }.getOrNull()?.let(::add)
        context.getSystemService(DevicePolicyManager::class.java)?.activeAdmins?.forEach { add(it.packageName) }
        for (key in listOf(
            Settings.Secure.DEFAULT_INPUT_METHOD, Settings.Secure.ENABLED_INPUT_METHODS,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, "enabled_notification_listeners",
        )) {
            Settings.Secure.getString(context.contentResolver, key).orEmpty()
                .split(':').mapNotNull { it.substringBefore('/').ifBlank { null } }.forEach(::add)
        }
    }

    fun canTarget(app: InstalledApp, protectedPackages: Set<String>) =
        !app.isSystem && app.packageName !in protectedPackages && !ShellCommands.isNeverTarget(app.packageName)
}
