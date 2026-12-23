package com.spark.optimizer.shizuku

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import com.spark.core.shell.PrivilegedShell
import com.spark.core.shell.ShellRequest
import com.spark.core.shell.ShellResult
import com.spark.optimizer.BuildConfig
import com.spark.optimizer.util.ErrorLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku

enum class ShizukuPhase(val title: String) {
    NOT_INSTALLED("Not installed"),
    NOT_RUNNING("Installed, not running"),
    OUTDATED("Update required"),
    NEEDS_PERMISSION("Waiting for your permission"),
    DENIED("Permission denied"),
    CONNECTING("Connecting"),
    CONNECTION_FAILED("Could not connect"),
    READY("Connected"),
}

/** [uid] is 2000 when Shizuku was started through ADB and 0 when it was started with root. */
data class ShizukuStatus(val phase: ShizukuPhase, val uid: Int? = null, val version: Int? = null) {
    val ready get() = phase == ShizukuPhase.READY
}

class ShizukuBridge(private val context: Context, private val scope: CoroutineScope) : PrivilegedShell {
    private val _status = MutableStateFlow(ShizukuStatus(ShizukuPhase.NOT_INSTALLED))
    val status: StateFlow<ShizukuStatus> = _status.asStateFlow()

    @Volatile private var service: ISparkShell? = null
    @Volatile private var binding = false

    override val isReady get() = service != null && _status.value.ready

    private val userService = Shizuku.UserServiceArgs(ComponentName(context.packageName, SparkShellService::class.java.name))
        .daemon(false)
        .processNameSuffix("shell")
        .debuggable(BuildConfig.DEBUG)
        .version(BuildConfig.VERSION_CODE)

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder?) {
            binding = false
            if (binder != null && binder.pingBinder()) service = ISparkShell.Stub.asInterface(binder)
            refresh()
        }

        override fun onServiceDisconnected(name: ComponentName) {
            binding = false
            service = null
            refresh()
        }
    }

    fun start() {
        Shizuku.addBinderReceivedListenerSticky { refresh() }
        Shizuku.addBinderDeadListener {
            service = null
            binding = false
            refresh()
        }
        Shizuku.addRequestPermissionResultListener { _, _ -> refresh() }
        refresh()
    }

    /** Re-reads the real state. Safe to call at any time, for example when the app resumes. */
    fun refresh() {
        _status.value = try {
            evaluate()
        } catch (e: Throwable) {
            // The binder can die between any two calls.
            ErrorLog.add("Shizuku", e)
            service = null
            ShizukuStatus(if (isInstalled()) ShizukuPhase.NOT_RUNNING else ShizukuPhase.NOT_INSTALLED)
        }
    }

    private fun evaluate(): ShizukuStatus {
        if (!Shizuku.pingBinder()) {
            service = null
            return ShizukuStatus(if (isInstalled()) ShizukuPhase.NOT_RUNNING else ShizukuPhase.NOT_INSTALLED)
        }
        if (Shizuku.isPreV11() || Shizuku.getVersion() < 11) return ShizukuStatus(ShizukuPhase.OUTDATED)
        val version = Shizuku.getVersion()
        if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
            service = null
            val denied = Shizuku.shouldShowRequestPermissionRationale()
            return ShizukuStatus(if (denied) ShizukuPhase.DENIED else ShizukuPhase.NEEDS_PERMISSION, version = version)
        }
        val uid = Shizuku.getUid()
        if (service?.asBinder()?.pingBinder() == true) return ShizukuStatus(ShizukuPhase.READY, uid, version)
        service = null
        bind()
        return ShizukuStatus(ShizukuPhase.CONNECTING, uid, version)
    }

    private fun bind() {
        if (binding) return
        binding = true
        Shizuku.bindUserService(userService, connection)
        scope.launch {
            delay(CONNECT_TIMEOUT_MS)
            if (binding && service == null) {
                binding = false
                _status.value = _status.value.copy(phase = ShizukuPhase.CONNECTION_FAILED)
            }
        }
    }

    fun requestPermission() {
        try {
            if (Shizuku.pingBinder() && !Shizuku.isPreV11()) Shizuku.requestPermission(REQUEST_CODE)
        } catch (e: Throwable) {
            ErrorLog.add("Shizuku", e)
        }
        refresh()
    }

    fun reconnect() {
        try {
            if (Shizuku.pingBinder()) Shizuku.unbindUserService(userService, connection, true)
        } catch (e: Throwable) {
            ErrorLog.add("Shizuku", e)
        }
        service = null
        binding = false
        refresh()
    }

    override suspend fun run(request: ShellRequest): ShellResult? = withContext(Dispatchers.IO) {
        val s = service ?: return@withContext null
        try {
            val r = s.run(request.op.name, request.args.toTypedArray())
            ShellResult(r[0].toInt(), r[1], r[2])
        } catch (e: Exception) {
            ErrorLog.add("Shizuku", e)
            service = null
            refresh()
            null
        }
    }

    private fun isInstalled() = try {
        context.packageManager.getPackageInfo(PACKAGE, 0)
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    companion object {
        const val PACKAGE = "moe.shizuku.privileged.api"
        private const val REQUEST_CODE = 41
        private const val CONNECT_TIMEOUT_MS = 12_000L
    }
}
