package com.spark.optimizer.util

import android.content.Context
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/** A small error log kept only on this device. SPARK never sends it anywhere. */
object ErrorLog {
    private const val MAX_BYTES = 96 * 1024
    private val writer = Executors.newSingleThreadExecutor()
    @Volatile private var file: File? = null

    fun install(context: Context) {
        file = File(context.filesDir, "errors.log")
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            write("Crash on ${t.name}", e)
            previous?.uncaughtException(t, e)
        }
    }

    fun add(area: String, error: Throwable) {
        Log.w("SPARK", area, error)
        writer.execute { write(area, error) }
    }

    @Synchronized
    private fun write(area: String, error: Throwable) {
        val f = file ?: return
        runCatching {
            if (f.length() > MAX_BYTES) f.writeText(f.readText().takeLast(MAX_BYTES / 2))
            val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
            f.appendText("$time  $area\n${error.stackTraceToString().lineSequence().take(14).joinToString("\n")}\n\n")
        }
    }

    fun read(): String = file?.takeIf { it.exists() }?.readText().orEmpty()
    fun clear() { file?.delete() }
}
