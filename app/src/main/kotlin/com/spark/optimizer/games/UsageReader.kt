package com.spark.optimizer.games

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Process

data class AppUsage(val packageName: String, val foregroundMs: Long, val lastUsedAt: Long)

/** Screen time per app, only when the user granted usage access. */
class UsageReader(private val context: Context) {
    private val manager = context.getSystemService(UsageStatsManager::class.java)
    private var foreground: String? = null
    private var readUntil = 0L

    @Suppress("DEPRECATION")
    fun hasAccess(): Boolean = context.getSystemService(AppOpsManager::class.java)
        .checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName) == AppOpsManager.MODE_ALLOWED

    fun lastDay(): List<AppUsage> {
        if (!hasAccess()) return emptyList()
        val now = System.currentTimeMillis()
        return manager.queryAndAggregateUsageStats(now - DAY_MS, now).values
            .filter { it.totalTimeInForeground > 0 }
            .map { AppUsage(it.packageName, it.totalTimeInForeground, it.lastTimeUsed) }
            .sortedByDescending { it.foregroundMs }
    }

    /** Package now in front, or null when unknown. Remembers the last event because events are sparse. */
    @Suppress("DEPRECATION")
    fun foregroundPackage(): String? {
        if (!hasAccess()) return null
        val now = System.currentTimeMillis()
        val events = manager.queryEvents(if (readUntil == 0L) now - 60_000 else readUntil, now) ?: return foreground
        val e = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            if (e.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND) foreground = e.packageName
        }
        readUntil = now
        return foreground
    }

    private companion object { const val DAY_MS = 24 * 60 * 60 * 1000L }
}
