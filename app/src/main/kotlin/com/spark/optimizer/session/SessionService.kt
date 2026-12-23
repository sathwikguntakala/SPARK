package com.spark.optimizer.session

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.spark.core.session.EndReason
import com.spark.optimizer.MainActivity
import com.spark.optimizer.R
import com.spark.optimizer.SparkApp
import com.spark.optimizer.util.ErrorLog
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Exists only while a gaming session is open. */
class SessionService : LifecycleService() {
    private val controller get() = (application as SparkApp).container.sessions
    private val nm by lazy { getSystemService(NotificationManager::class.java) }
    private var loop: Job? = null

    override fun onCreate() {
        super.onCreate()
        nm.createNotificationChannel(
            NotificationChannel(CH_SESSION, "Gaming session", NotificationManager.IMPORTANCE_LOW)
                .apply { description = "Shown while a session is open"; setShowBadge(false) },
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_ALERT, "Heat and session alerts", NotificationManager.IMPORTANCE_HIGH)
                .apply { description = "Overheating warnings and session questions" },
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        try {
            val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
            ServiceCompat.startForeground(this, ID_SESSION, sessionNotification(), type)
        } catch (e: Exception) {
            // Android may refuse a restart from the background. The home screen then offers to restore.
            ErrorLog.add("Session service", e)
            stopSelf()
            return START_NOT_STICKY
        }
        when (intent?.action) {
            ACTION_END -> controller.endAsync(EndReason.USER)
            ACTION_STILL_PLAYING -> { controller.confirmPlaying(); nm.cancel(ID_ASK) }
        }
        if (loop?.isActive != true) loop = lifecycleScope.launch { run() }
        return START_STICKY
    }

    private suspend fun run() {
        try {
            if (controller.active.value != null || controller.resumeAfterRestart()) {
                launchUpdates()
                controller.watchLoop { event ->
                    when (event) {
                        WatchEvent.Tick -> nm.notify(ID_SESSION, sessionNotification())
                        WatchEvent.AskStillPlaying -> nm.notify(ID_ASK, askNotification())
                        is WatchEvent.Hot -> nm.notify(
                            ID_HEAT,
                            alert().setContentTitle("Device heat: ${event.level.title}")
                                .setContentText(event.level.advice)
                                .setStyle(NotificationCompat.BigTextStyle().bigText(event.level.advice)).build(),
                        )
                    }
                }
                // Restoring finishes in the controller; stay in the foreground until it has.
                controller.active.first { it == null }
            }
        } finally {
            nm.cancel(ID_ASK)
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun launchUpdates() = lifecycleScope.launch {
        controller.active.first { it == null || it.phase == SessionPhase.PLAYING }
        if (controller.active.value != null) nm.notify(ID_SESSION, sessionNotification())
    }

    private fun sessionNotification(): Notification {
        val s = controller.active.value
        val fps = s?.frames?.valueOrNull()?.let { "${Math.round(it.fps)} FPS" }
        val heat = s?.batteryCelsius?.let { "Battery %.1f°C".format(it) }
        val text = listOfNotNull(s?.mode?.title, fps, heat).joinToString("  ·  ")
        return NotificationCompat.Builder(this, CH_SESSION)
            .setSmallIcon(R.drawable.ic_zap)
            .setColor(0xFF39FF75.toInt())
            .setContentTitle(s?.label ?: "Gaming session")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setUsesChronometer(s != null)
            .setWhen(s?.startedAt ?: System.currentTimeMillis())
            .setContentIntent(openApp())
            .addAction(0, "End session", action(ACTION_END))
            .build()
    }

    private fun askNotification() = alert()
        .setContentTitle("Still playing ${controller.active.value?.label ?: ""}?")
        .setContentText("The game has been out of view for a while.")
        .addAction(0, "Still playing", action(ACTION_STILL_PLAYING))
        .addAction(0, "End session", action(ACTION_END))
        .build()

    private fun alert() = NotificationCompat.Builder(this, CH_ALERT)
        .setSmallIcon(R.drawable.ic_zap)
        .setColor(0xFF39FF75.toInt())
        .setAutoCancel(true)
        .setContentIntent(openApp())

    private fun openApp() = PendingIntent.getActivity(
        this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun action(name: String) = PendingIntent.getService(
        this, name.hashCode(), Intent(this, SessionService::class.java).setAction(name),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    companion object {
        private const val CH_SESSION = "session"
        private const val CH_ALERT = "alerts"
        private const val ID_SESSION = 1
        private const val ID_ASK = 2
        private const val ID_HEAT = 3
        const val ACTION_END = "com.spark.optimizer.END_SESSION"
        const val ACTION_STILL_PLAYING = "com.spark.optimizer.STILL_PLAYING"

    }
}
