package com.spark.core

import com.spark.core.parse.*
import org.junit.Assert.*
import org.junit.Test

class ParsersTest {
    @Test fun `cpu load is the busy share between two snapshots`() {
        val a = ProcStatParser.parse("cpu  100 0 100 800 0 0 0 0 0 0\ncpu0 50 0 50 400 0 0 0 0 0 0\nintr 5")
        val b = ProcStatParser.parse("cpu  150 0 150 900 0 0 0 0 0 0\ncpu0 50 0 50 500 0 0 0 0 0 0\nintr 6")
        assertEquals(50f, ProcStatParser.loadPercent(a[-1], b[-1])!!, 0.01f)
        assertEquals(0f, ProcStatParser.loadPercent(a[0], b[0])!!, 0.01f)
    }

    @Test fun `cpu load is unknown without elapsed time`() {
        val a = ProcStatParser.parse("cpu  1 2 3 4 5 6 7 8 0 0")
        assertNull(ProcStatParser.loadPercent(a[-1], a[-1]))
        assertNull(ProcStatParser.loadPercent(null, a[-1]))
    }

    @Test fun `meminfo is read in bytes`() {
        val m = MemInfoParser.parse("MemTotal:        2048 kB\nActive(anon):     10 kB\nHugePages_Total:       0\n")
        assertEquals(2048L * 1024, m["MemTotal"])
        assertEquals(10L * 1024, m["Active(anon)"])
        assertFalse("HugePages_Total" in m)
    }

    @Test fun `ps sums all processes of a package`() {
        val list = PsParser.parse("  PID    RSS NAME\n 12  1000 com.foo\n 13   500 com.foo:remote\n 14 7 kworker/0:1\nbad")
        assertEquals(1500L * 1024, PsParser.byPackage(list)["com.foo"])
    }

    @Test fun `thermal service prefers live values and drops volts and amps`() {
        val text = """
            Cached temperatures:
            	Temperature{mValue=20.0, mType=0, mName=cpu-0, mStatus=0}
            Current temperatures from HAL:
            	Temperature{mValue=55.5, mType=0, mName=cpu-0, mStatus=1}
            	Temperature{mValue=36.1, mType=3, mName=skin, mStatus=0}
            	Temperature{mValue=4.1, mType=7, mName=vbat, mStatus=0}
            Current cooling devices from HAL:
            	CoolingDevice{mValue=0, mType=2, mName=cpu}
        """.trimIndent()
        val s = ThermalServiceParser.parse(text)
        assertEquals(listOf("cpu-0", "skin"), s.map { it.name })
        assertEquals(55.5f, s[0].celsius, 0.01f)
        assertEquals("CPU", s[0].typeLabel)
    }

    @Test fun `thermal service falls back to cached values`() {
        val s = ThermalServiceParser.parse("Cached temperatures:\nTemperature{mValue=30.0, mType=3, mName=skin, mStatus=0}")
        assertEquals(30f, s.single().celsius, 0.01f)
    }

    @Test fun `game layer is chosen in both listing formats`() {
        val old = "Background for SurfaceView[com.g/com.g.A]#1\ncom.g/com.g.A#2\nSurfaceView[com.g/com.g.A](BLAST)#3\ncom.other/x#4"
        assertEquals("SurfaceView[com.g/com.g.A](BLAST)#3", SurfaceFlingerParser.candidateLayers(old, "com.g").first())
        val new = "RequestedLayerState{SurfaceView[com.g/com.g.A](BLAST)#77 parentId=5 relativeParentId=9}"
        assertEquals(listOf("SurfaceView[com.g/com.g.A](BLAST)#77"), SurfaceFlingerParser.candidateLayers(new, "com.g"))
    }

    @Test fun `a longer package with the same ending is not the game`() {
        assertTrue(SurfaceFlingerParser.candidateLayers("com.gx/com.gx.A#2", "com.g").isEmpty())
    }

    private fun latency(times: List<Long>) = "16666666\n" + times.joinToString("\n") { "${it - 5}\t$it\t${it - 2}" }

    @Test fun `fps comes from frame presentation times`() {
        val t = List(120) { 1_000_000_000L + it * 16_666_667L }
        val s = SurfaceFlingerParser.measure(latency(t), t.last() + 1000)!!
        assertEquals(60f, s.fps, 0.2f)
        assertEquals(16.67f, s.slowestFrameMs, 0.05f)
    }

    @Test fun `no frames, unfinished frames and old frames give no fps`() {
        assertNull(SurfaceFlingerParser.measure("16666666\n", 5))
        assertNull(SurfaceFlingerParser.measure("16666666\n0 0 0\n1 ${Long.MAX_VALUE} 1", 5))
        val t = List(60) { 1_000_000_000L + it * 16_666_667L }
        assertNull(SurfaceFlingerParser.measure(latency(t), t.last() + 10_000_000_000L))
    }

    @Test fun `game modes`() {
        val g = GameModeParser.parse("com.g current mode: standard, available game modes: [standard,performance]")
        assertEquals("standard", g.current)
        assertEquals(setOf("standard", "performance"), g.available)
        assertTrue(GameModeParser.parse("error").available.isEmpty())
    }

    @Test fun `ping summary`() {
        val p = PingParser.parse("10 packets transmitted, 9 received, 10% packet loss, time 1810ms\nrtt min/avg/max/mdev = 9.1/12.5/20.0/3.1 ms")!!
        assertEquals(10f, p.lossPercent, 0.01f)
        assertEquals(12.5f, p.avgMs!!, 0.01f)
        val lost = PingParser.parse("10 packets transmitted, 0 received, 100% packet loss, time 9000ms")!!
        assertNull(lost.avgMs)
        assertNull(PingParser.parse("ping: unknown host x"))
    }

    @Test fun `host names are validated`() {
        assertEquals("example.com", HostValidator.clean(" example.com "))
        assertEquals("1.1.1.1", HostValidator.clean("1.1.1.1"))
        listOf("-c 5", "a b", "a;ls", "http://x", "", "x..y", "\$(id)").forEach { assertNull(it, HostValidator.clean(it)) }
    }
}
