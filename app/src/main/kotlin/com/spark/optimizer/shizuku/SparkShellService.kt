package com.spark.optimizer.shizuku

import androidx.annotation.Keep
import com.spark.core.shell.ShellCommands
import com.spark.core.shell.ShellOp
import com.spark.core.shell.ShellRequest
import java.io.File
import java.io.InputStream
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.system.exitProcess

/**
 * Runs in a separate process started by Shizuku, with the rights of ADB (or root).
 * It accepts operation names, not commands: [ShellCommands.build] decides what is executed.
 */
@Keep
class SparkShellService : ISparkShell.Stub() {

    override fun destroy() {
        exitProcess(0)
    }

    override fun run(op: String, args: Array<String>): Array<String> = try {
        val argv = ShellCommands.build(ShellRequest(ShellOp.valueOf(op), args.toList()))
        if (argv[0] == "cat") arrayOf("0", File(argv[1]).readText(), "") else execute(argv)
    } catch (e: Exception) {
        arrayOf("-1", "", e.message ?: e.javaClass.simpleName)
    }

    private fun execute(argv: List<String>): Array<String> {
        val process = ProcessBuilder(argv).start()
        process.outputStream.close()
        var out = ""
        var err = ""
        val readOut = thread { out = process.inputStream.readCapped() }
        val readErr = thread { err = process.errorStream.readCapped() }
        if (!process.waitFor(TIMEOUT_S, TimeUnit.SECONDS)) {
            process.destroyForcibly()
            return arrayOf("-1", "", "Timed out")
        }
        readOut.join(1000)
        readErr.join(1000)
        return arrayOf(process.exitValue().toString(), out, err)
    }

    /** Binder transactions are limited to about 1 MB, so long output is cut. The pipe is still drained. */
    private fun InputStream.readCapped(): String = bufferedReader().use { r ->
        val sb = StringBuilder()
        val buf = CharArray(8192)
        while (true) {
            val n = r.read(buf)
            if (n < 0) break
            if (sb.length < MAX_CHARS) sb.append(buf, 0, minOf(n, MAX_CHARS - sb.length))
        }
        sb.toString()
    }

    private companion object {
        const val TIMEOUT_S = 8L
        const val MAX_CHARS = 200_000
    }
}
