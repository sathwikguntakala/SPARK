package com.spark.core.shell

/** A privileged operation SPARK may ask Shizuku to run, with its already separated arguments. */
data class ShellRequest(val op: ShellOp, val args: List<String> = emptyList())

data class ShellResult(val exitCode: Int, val stdout: String, val stderr: String) {
    val ok get() = exitCode == 0
}

enum class ShellOp {
    READ_PROC_STAT, READ_GPU_BUSY, LIST_PROCESSES, PROCESS_ID,
    LIST_LAYERS, LAYER_LATENCY, THERMAL_DUMP,
    SETTING_GET, SETTING_PUT, SETTING_DELETE,
    GAME_MODE_LIST, GAME_MODE_SET,
    BUCKET_GET, BUCKET_SET,
    KILL_BACKGROUND, POWER_SAVER_SET,
}

/** The only secure/global/system keys SPARK is able to write, each with its own value rule. */
enum class AllowedSetting(val namespace: String, val key: String, private val rule: (String) -> Boolean) {
    WINDOW_ANIMATION("global", "window_animation_scale", ::isAnimationScale),
    TRANSITION_ANIMATION("global", "transition_animation_scale", ::isAnimationScale),
    ANIMATOR_DURATION("global", "animator_duration_scale", ::isAnimationScale),
    HEADS_UP("global", "heads_up_notifications_enabled", { it == "0" || it == "1" }),
    PEAK_REFRESH("system", "peak_refresh_rate", ::isRefreshRate),
    MIN_REFRESH("system", "min_refresh_rate", ::isRefreshRate);

    fun accepts(value: String) = rule(value)

    companion object {
        fun find(namespace: String, key: String) =
            entries.firstOrNull { it.namespace == namespace && it.key == key }
    }
}

private fun plainNumber(v: String) =
    v.takeIf { it.length <= 12 && it.matches(Regex("[0-9]+(\\.[0-9]+)?")) }?.toFloatOrNull()

private fun isAnimationScale(v: String) = plainNumber(v)?.let { it in 0f..10f } == true
private fun isRefreshRate(v: String) = v == "Infinity" || plainNumber(v)?.let { it in 0f..500f } == true

/**
 * Turns an operation into the exact argument list to execute. This is the security boundary:
 * the privileged process calls it too, so a request that is not described here cannot run.
 * Arguments are never joined into a shell string.
 */
object ShellCommands {
    val GAME_MODES = setOf("standard", "performance", "battery")
    val BUCKETS = mapOf(10 to "active", 20 to "working_set", 30 to "frequent", 40 to "rare", 45 to "restricted")

    private val PACKAGE = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")
    private val NEVER_TARGET = setOf(
        "com.android.systemui", "com.android.shell", "com.android.phone", "com.android.settings",
        "com.google.android.gms", "com.google.android.gsf", "com.android.vending",
        "moe.shizuku.privileged.api",
    )

    fun isPackageName(value: String) = value.length <= 223 && PACKAGE.matches(value)

    /** Packages that may never be closed or restricted, whatever the caller asks for. */
    fun isNeverTarget(pkg: String) = pkg in NEVER_TARGET || pkg.startsWith("com.spark.optimizer")

    fun build(request: ShellRequest): List<String> {
        val a = request.args
        fun arity(n: Int) = require(a.size == n) { "${request.op} takes $n argument(s), got ${a.size}" }
        fun pkg(i: Int) = a[i].also { require(isPackageName(it)) { "Not a package name" } }
        fun target(i: Int) = pkg(i).also { require(!isNeverTarget(it)) { "Protected package" } }
        fun setting() = requireNotNull(AllowedSetting.find(a[0], a[1])) { "Setting is not on the allowlist" }

        return when (request.op) {
            ShellOp.READ_PROC_STAT -> { arity(0); listOf("cat", "/proc/stat") }
            ShellOp.READ_GPU_BUSY -> { arity(0); listOf("cat", "/sys/class/kgsl/kgsl-3d0/gpu_busy_percentage") }
            ShellOp.LIST_PROCESSES -> { arity(0); listOf("ps", "-A", "-o", "PID,RSS,NAME") }
            ShellOp.PROCESS_ID -> { arity(1); listOf("pidof", pkg(0)) }
            ShellOp.LIST_LAYERS -> { arity(0); listOf("dumpsys", "SurfaceFlinger", "--list") }
            ShellOp.LAYER_LATENCY -> {
                arity(1)
                require(a[0].length in 1..512 && a[0].none { it.isISOControl() }) { "Invalid layer name" }
                listOf("dumpsys", "SurfaceFlinger", "--latency", a[0])
            }
            ShellOp.THERMAL_DUMP -> { arity(0); listOf("dumpsys", "thermalservice") }
            ShellOp.SETTING_GET -> {
                arity(2); val s = setting()
                listOf("settings", "get", s.namespace, s.key)
            }
            ShellOp.SETTING_PUT -> {
                arity(3); val s = setting()
                require(s.accepts(a[2])) { "Value is out of range for ${s.key}" }
                listOf("settings", "put", s.namespace, s.key, a[2])
            }
            ShellOp.SETTING_DELETE -> {
                arity(2); val s = setting()
                listOf("settings", "delete", s.namespace, s.key)
            }
            ShellOp.GAME_MODE_LIST -> { arity(1); listOf("cmd", "game", "list-modes", pkg(0)) }
            ShellOp.GAME_MODE_SET -> {
                arity(2)
                require(a[1] in GAME_MODES) { "Unknown game mode" }
                listOf("cmd", "game", "mode", a[1], pkg(0))
            }
            ShellOp.BUCKET_GET -> { arity(1); listOf("am", "get-standby-bucket", pkg(0)) }
            ShellOp.BUCKET_SET -> {
                arity(2)
                require(a[1] in BUCKETS.values) { "Unknown standby bucket" }
                listOf("am", "set-standby-bucket", target(0), a[1])
            }
            ShellOp.KILL_BACKGROUND -> { arity(1); listOf("am", "kill", target(0)) }
            ShellOp.POWER_SAVER_SET -> {
                arity(1)
                require(a[0] == "0" || a[0] == "1") { "Expected 0 or 1" }
                listOf("cmd", "power", "set-mode", a[0])
            }
        }
    }
}

/** Runs allowlisted operations with elevated rights. Implemented by the Shizuku bridge. */
interface PrivilegedShell {
    val isReady: Boolean
    /** Returns null when the privileged process is not connected. */
    suspend fun run(request: ShellRequest): ShellResult?
}

suspend fun PrivilegedShell.run(op: ShellOp, vararg args: String) = run(ShellRequest(op, args.toList()))
