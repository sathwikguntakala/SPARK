package com.spark.optimizer.ui.screens

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.core.net.toUri
import com.spark.core.session.ThermalLevel
import com.spark.optimizer.ui.design.Spark
import com.spark.optimizer.util.ErrorLog
import java.text.DateFormat
import java.util.Date
import java.util.Locale

fun gigabytes(bytes: Long): String = String.format(Locale.getDefault(), "%.1f GB", bytes / 1_073_741_824.0)
fun megabytes(bytes: Long): String = if (bytes >= 1_073_741_824) gigabytes(bytes) else "${bytes / 1_048_576} MB"
fun celsius(v: Float): String = String.format(Locale.getDefault(), "%.1f°C", v)
fun percent(v: Float): String = "${Math.round(v)}%"

fun duration(ms: Long): String {
    val minutes = ms / 60_000
    return when {
        minutes < 1 -> "${(ms / 1000).coerceAtLeast(0)} s"
        minutes < 60 -> "$minutes min"
        else -> "${minutes / 60} h ${minutes % 60} min"
    }
}

fun dateTime(at: Long): String = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(at))

fun thermalColor(level: ThermalLevel?) = when {
    level == null -> Spark.Grey
    level >= ThermalLevel.SEVERE -> Spark.Red
    level >= ThermalLevel.MODERATE -> Spark.Amber
    else -> Spark.Neon
}

/** Opens a system settings page, with the general settings as the fallback when a device lacks it. */
fun Context.openSettings(action: String, forThisApp: Boolean = false) {
    val intent = Intent(action).apply { if (forThisApp) data = "package:$packageName".toUri() }
    if (!tryStart(intent) && !tryStart(Intent(action)) && !tryStart(Intent(Settings.ACTION_SETTINGS))) {
        Toast.makeText(this, "This device has no such settings page", Toast.LENGTH_SHORT).show()
    }
}

fun Context.openUrl(url: String) {
    if (!tryStart(Intent(Intent.ACTION_VIEW, url.toUri()))) {
        Toast.makeText(this, "No browser found", Toast.LENGTH_SHORT).show()
    }
}

private fun Context.tryStart(intent: Intent): Boolean = try {
    startActivity(intent)
    true
} catch (_: ActivityNotFoundException) {
    false
} catch (e: SecurityException) {
    ErrorLog.add("Open settings", e)
    false
}
