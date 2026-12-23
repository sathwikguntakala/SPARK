package com.spark.core

import com.spark.core.shell.*
import org.junit.Assert.*
import org.junit.Test

class ShellCommandsTest {
    private fun build(op: ShellOp, vararg a: String) = ShellCommands.build(ShellRequest(op, a.toList()))
    private fun rejects(op: ShellOp, vararg a: String) {
        assertThrows(IllegalArgumentException::class.java) { build(op, *a) }
    }

    @Test fun `allowed settings build exact arguments`() {
        assertEquals(
            listOf("settings", "put", "global", "window_animation_scale", "0.5"),
            build(ShellOp.SETTING_PUT, "global", "window_animation_scale", "0.5"),
        )
        assertEquals(
            listOf("settings", "delete", "system", "min_refresh_rate"),
            build(ShellOp.SETTING_DELETE, "system", "min_refresh_rate"),
        )
    }

    @Test fun `settings off the allowlist are refused`() {
        rejects(ShellOp.SETTING_PUT, "global", "adb_enabled", "1")
        rejects(ShellOp.SETTING_PUT, "secure", "window_animation_scale", "1")
        rejects(ShellOp.SETTING_GET, "secure", "android_id")
    }

    @Test fun `values out of range are refused`() {
        rejects(ShellOp.SETTING_PUT, "global", "window_animation_scale", "99")
        rejects(ShellOp.SETTING_PUT, "global", "window_animation_scale", "1; reboot")
        rejects(ShellOp.SETTING_PUT, "system", "peak_refresh_rate", "NaN")
        rejects(ShellOp.SETTING_PUT, "global", "heads_up_notifications_enabled", "2")
    }

    @Test fun `package names cannot carry anything else`() {
        listOf("com.a; id", "com.a b", "--user", "single", "../etc", "", "com.a\nid").forEach {
            rejects(ShellOp.PROCESS_ID, it)
            rejects(ShellOp.KILL_BACKGROUND, it)
        }
    }

    @Test fun `protected packages are never targets`() {
        listOf("com.android.systemui", "com.google.android.gms", "moe.shizuku.privileged.api", "com.spark.optimizer").forEach {
            rejects(ShellOp.KILL_BACKGROUND, it)
            rejects(ShellOp.BUCKET_SET, it, "rare")
        }
    }

    @Test fun `argument count is enforced for every operation`() {
        ShellOp.entries.forEach { rejects(it, "a", "b", "c", "d") }
    }

    @Test fun `no operation can reach thermal controls or force stop`() {
        val built = listOf(
            build(ShellOp.THERMAL_DUMP), build(ShellOp.KILL_BACKGROUND, "com.a.b"), build(ShellOp.POWER_SAVER_SET, "1"),
        ).flatten()
        assertFalse(built.any { it in setOf("override-status", "force-stop", "sh", "-c") })
    }
}
