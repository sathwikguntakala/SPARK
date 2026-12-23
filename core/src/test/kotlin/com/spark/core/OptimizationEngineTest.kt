package com.spark.core

import com.spark.core.tweak.*
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

private class MemoryJournal : ChangeJournal {
    val rows = mutableListOf<JournalEntry>()
    override suspend fun insert(entry: JournalEntry): Long {
        val id = rows.size + 1L
        rows += entry.copy(id = id)
        return id
    }
    override suspend fun update(id: Long, state: JournalState, note: String) {
        val i = rows.indexOfFirst { it.id == id }
        rows[i] = rows[i].copy(state = state, note = note)
    }
    override suspend fun outstanding(sessionId: Long?) = rows.filter {
        it.state in setOf(JournalState.PENDING, JournalState.APPLIED, JournalState.RESTORE_FAILED) &&
            (sessionId == null || it.sessionId == sessionId)
    }
}

private class FakeHandler(
    val values: MutableMap<String, String?>,
    val desired: Map<String, String>,
    override val id: TweakId = TweakId.ANIMATION_SCALE,
) : TweakHandler {
    var ignoreWrites = false
    var failOn: String? = null
    var ready: Readiness = Readiness.Ready
    var onWrite: () -> Unit = {}
    override suspend fun readiness(ctx: TweakContext) = ready
    override suspend fun plan(ctx: TweakContext) = desired.map { (k, v) -> Change(k, values[k], v) }
    override suspend fun read(target: String) = values[target]
    override suspend fun write(target: String, value: String?) {
        onWrite()
        if (target == failOn) error("refused")
        if (!ignoreWrites) values[target] = value
    }
}

class OptimizationEngineTest {
    private val journal = MemoryJournal()
    private val ctx = TweakContext(GamingMode.EXTREME, "com.g.a")
    private fun engine(h: TweakHandler) = OptimizationEngine(listOf(h), emptyList(), journal)

    @Test fun `apply verifies and restore returns the previous values, missing keys included`() = runTest {
        val h = FakeHandler(mutableMapOf("a" to "1.0", "b" to null), mapOf("a" to "0.5", "b" to "0.5"))
        val e = engine(h)
        assertEquals(Outcome.APPLIED, e.apply(h.id, ctx, 7).outcome)
        assertEquals("0.5", h.values["a"])
        assertEquals(RestoreReport(2, 0, 0), e.restore(7))
        assertEquals("1.0", h.values["a"])
        assertNull(h.values["b"])
    }

    @Test fun `the journal is written before the device`() = runTest {
        val h = FakeHandler(mutableMapOf("a" to "1"), mapOf("a" to "0.5"))
        h.onWrite = { if (h.values["a"] == "1") assertEquals(JournalState.PENDING, journal.rows.single().state) }
        engine(h).apply(h.id, ctx, 1)
        assertEquals(1, journal.rows.size)
    }

    @Test fun `a write that does not stick is a failure`() = runTest {
        val h = FakeHandler(mutableMapOf("a" to "1"), mapOf("a" to "0.5")).apply { ignoreWrites = true }
        val r = engine(h).apply(h.id, ctx, 1)
        assertEquals(Outcome.FAILED, r.outcome)
        assertEquals(JournalState.FAILED, journal.rows.single().state)
    }

    @Test fun `a partial failure is reported as partial`() = runTest {
        val h = FakeHandler(mutableMapOf("a" to "1", "b" to "1"), mapOf("a" to "0.5", "b" to "0.5")).apply { failOn = "b" }
        val r = engine(h).apply(h.id, ctx, 1)
        assertEquals(Outcome.APPLIED, r.outcome)
        assertTrue(r.detail, r.detail.startsWith("1 of 2 applied"))
    }

    @Test fun `values already in place are not journaled`() = runTest {
        val h = FakeHandler(mutableMapOf("a" to "0.50"), mapOf("a" to "0.5"))
        assertEquals(Outcome.ALREADY_SET, engine(h).apply(h.id, ctx, 1).outcome)
        assertTrue(journal.rows.isEmpty())
    }

    @Test fun `a value changed by someone else is left alone`() = runTest {
        val h = FakeHandler(mutableMapOf("a" to "1"), mapOf("a" to "0.5"))
        val e = engine(h)
        e.apply(h.id, ctx, 1)
        h.values["a"] = "2"
        assertEquals(RestoreReport(0, 1, 0), e.restore(1))
        assertEquals("2", h.values["a"])
    }

    @Test fun `a change interrupted by process death is restored later`() = runTest {
        val h = FakeHandler(mutableMapOf("a" to "0.5"), mapOf("a" to "0.5"))
        journal.insert(JournalEntry(0, 3, h.id, "a", "1", "0.5", JournalState.PENDING))
        assertEquals(1, engine(h).restore().restored)
        assertEquals("1", h.values["a"])
    }

    @Test fun `a failed restore stays outstanding and can be retried`() = runTest {
        val h = FakeHandler(mutableMapOf("a" to "1"), mapOf("a" to "0.5"))
        val e = engine(h)
        e.apply(h.id, ctx, 1)
        h.failOn = "a"
        assertEquals(1, e.restore(1).failed)
        h.failOn = null
        assertEquals(1, e.restore(1).restored)
        assertEquals("1", h.values["a"])
    }

    @Test fun `applying twice keeps the original previous value`() = runTest {
        val h = FakeHandler(mutableMapOf("a" to "1"), mapOf("a" to "0.5"))
        val e = engine(h)
        e.apply(h.id, ctx, 1)
        h.values["a"] = "0.7"
        assertEquals(Outcome.FAILED, e.apply(h.id, ctx, 2).outcome)
        assertEquals("1", journal.rows.single().previous)
    }

    @Test fun `missing access is skipped without touching anything`() = runTest {
        val h = FakeHandler(mutableMapOf("a" to "1"), mapOf("a" to "0.5")).apply { ready = Readiness.NeedsAccess(Access.SHIZUKU) }
        assertEquals(Outcome.SKIPPED, engine(h).apply(h.id, ctx, 1).outcome)
        assertEquals("1", h.values["a"])
        assertTrue(journal.rows.isEmpty())
    }
}
