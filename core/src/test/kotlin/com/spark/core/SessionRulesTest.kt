package com.spark.core

import com.spark.core.session.*
import com.spark.core.tweak.GamingMode
import com.spark.core.tweak.TweakId
import org.junit.Assert.*
import org.junit.Test

class SessionRulesTest {
    private val ok = DeviceSnapshot(ThermalLevel.NONE, 80, 30f, false, lowMemory = false, powerSave = false)

    @Test fun `a hidden game with a live process never ends the session`() {
        val w = SessionWatch(askAfterMs = 60_000)
        for (t in 0..50) assertFalse(w.onSample(t * 1000L, true, false) is WatchDecision.End)
    }

    @Test fun `the session ends after the process is missing twice`() {
        val w = SessionWatch(60_000)
        w.onSample(0, true, true)
        assertEquals(WatchDecision.Continue, w.onSample(1000, false, null))
        assertEquals(WatchDecision.End(EndReason.PROCESS_GONE), w.onSample(2000, false, null))
    }

    @Test fun `one lost reading does not end the session`() {
        val w = SessionWatch(60_000)
        w.onSample(0, true, true); w.onSample(1000, false, null); w.onSample(2000, null, null)
        assertEquals(WatchDecision.Continue, w.onSample(3000, false, null))
    }

    @Test fun `a slow start is not an exit`() {
        val w = SessionWatch(60_000)
        assertEquals(WatchDecision.Continue, w.onSample(1000, false, null))
        assertEquals(WatchDecision.Continue, w.onSample(2000, false, null))
    }

    @Test fun `without process information the player is asked once`() {
        val w = SessionWatch(60_000)
        assertEquals(WatchDecision.Continue, w.onSample(0, null, false))
        assertEquals(WatchDecision.AskStillPlaying, w.onSample(60_000, null, false))
        assertEquals(WatchDecision.Continue, w.onSample(120_000, null, false))
        w.confirmPlaying(120_000)
        assertEquals(WatchDecision.AskStillPlaying, w.onSample(180_000, null, false))
    }

    @Test fun `heat blocks the modes that add load`() {
        val hot = ok.copy(thermal = ThermalLevel.SEVERE)
        assertTrue(SafetyRules.preflight(GamingMode.EXTREME, hot, true).any { it.blocking })
        assertTrue(SafetyRules.preflight(GamingMode.PERFORMANCE, hot, true).any { it.blocking })
        assertFalse(SafetyRules.preflight(GamingMode.BATTERY_SAVER, hot, true).any { it.blocking })
    }

    @Test fun `extreme needs shizuku`() {
        assertTrue(SafetyRules.preflight(GamingMode.EXTREME, ok, false).single().blocking)
        assertTrue(SafetyRules.preflight(GamingMode.EXTREME, ok, true).isEmpty())
    }

    @Test fun `readout reports the most important condition`() {
        assertEquals(Readout.READY, SafetyRules.readout(ok))
        assertEquals(Readout.LIMITED, SafetyRules.readout(ok.copy(thermal = ThermalLevel.CRITICAL, lowMemory = true)))
        assertEquals(Readout.LOW_MEMORY, SafetyRules.readout(ok.copy(lowMemory = true)))
    }

    @Test fun `averages exist only when measured`() {
        val s = SessionStats()
        assertNull(s.averageFps)
        s.addFps(60f); s.addFps(30f)
        assertEquals(45f, s.averageFps!!, 0.01f)
        assertEquals(30f, s.lowestFps!!, 0.01f)
    }

    @Test fun `only battery saver turns on system battery saver`() {
        assertTrue(GamingMode.entries.filter { TweakId.BATTERY_SAVER in it.defaults } == listOf(GamingMode.BATTERY_SAVER))
    }
}
