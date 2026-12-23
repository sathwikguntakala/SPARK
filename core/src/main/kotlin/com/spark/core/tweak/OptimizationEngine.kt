package com.spark.core.tweak

import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.abs
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

enum class JournalState { PENDING, APPLIED, FAILED, RESTORED, LEFT_ALONE, RESTORE_FAILED }

data class JournalEntry(
    val id: Long = 0,
    val sessionId: Long?,
    val tweak: TweakId,
    val target: String,
    val previous: String?,
    val desired: String,
    val state: JournalState,
    val note: String = "",
)

/** Durable record of changes. Entries are written before the device is touched. */
interface ChangeJournal {
    suspend fun insert(entry: JournalEntry): Long
    suspend fun update(id: Long, state: JournalState, note: String)
    /** Entries that may still be in effect on the device, oldest first. */
    suspend fun outstanding(sessionId: Long? = null): List<JournalEntry>
}

data class RestoreReport(val restored: Int, val leftAlone: Int, val failed: Int) {
    val total get() = restored + leftAlone + failed
}

/**
 * Applies and restores operations. For every value: check, record the previous value,
 * write, read back, then report. A write that cannot be confirmed is never called a success.
 */
class OptimizationEngine(
    handlers: List<TweakHandler>,
    actions: List<ActionHandler>,
    private val journal: ChangeJournal,
) {
    private val handlers = handlers.associateBy { it.id }
    private val actions = actions.associateBy { it.id }
    private val lock = Mutex()

    suspend fun readiness(id: TweakId, ctx: TweakContext): Readiness = guarded(
        { Readiness.NotSupported(it) },
    ) {
        handlers[id]?.readiness(ctx) ?: actions[id]?.readiness(ctx)
            ?: Readiness.NotSupported("Not available in this version")
    }

    suspend fun apply(id: TweakId, ctx: TweakContext, sessionId: Long?): TweakReport = lock.withLock {
        // Once a change has started it must be verified and journaled, even if the caller goes away.
        withContext(NonCancellable) { applyLocked(id, ctx, sessionId) }
    }

    private suspend fun applyLocked(id: TweakId, ctx: TweakContext, sessionId: Long?): TweakReport {
        when (val r = readiness(id, ctx)) {
            is Readiness.NeedsAccess -> return TweakReport(id, Outcome.SKIPPED, "Needs ${r.access.label}")
            is Readiness.NotSupported -> return TweakReport(id, Outcome.SKIPPED, r.reason)
            Readiness.Ready -> Unit
        }
        actions[id]?.let { action ->
            return guarded({ TweakReport(id, Outcome.FAILED, it) }) {
                val r = action.perform(ctx)
                TweakReport(id, if (r.done) Outcome.APPLIED else Outcome.FAILED, r.detail)
            }
        }
        val handler = handlers.getValue(id)
        val plan = guarded({ return TweakReport(id, Outcome.FAILED, it) }) { handler.plan(ctx) }
        if (plan.isEmpty()) return TweakReport(id, Outcome.SKIPPED, "Nothing to change")

        val held = journal.outstanding().filter { it.tweak == id }.map { it.target }.toSet()
        var applied = 0
        var same = 0
        val problems = mutableListOf<String>()
        for (change in plan) {
            if (sameValue(change.previous, change.desired)) { same++; continue }
            // A second record would store SPARK's own value as the "previous" one.
            if (change.target in held) { problems += "An earlier change has not been restored yet"; continue }
            val entry = JournalEntry(
                sessionId = sessionId, tweak = id, target = change.target,
                previous = change.previous, desired = change.desired, state = JournalState.PENDING,
            )
            val rowId = journal.insert(entry)
            val error = guarded<String?>({ it }) { handler.write(change.target, change.desired); null }
            val now = guarded<String?>({ null }) { handler.read(change.target) }
            if (error == null && sameValue(now, change.desired)) {
                journal.update(rowId, JournalState.APPLIED, "Verified")
                applied++
            } else {
                val reason = error ?: "Android did not keep the new value"
                // Undo a partial write so a failed operation leaves nothing behind.
                if (!sameValue(now, change.previous)) guarded<Unit>({}) { handler.write(change.target, change.previous) }
                val back = guarded<String?>({ null }) { handler.read(change.target) }
                val clean = sameValue(back, change.previous)
                journal.update(
                    rowId, if (clean) JournalState.FAILED else JournalState.RESTORE_FAILED, reason,
                )
                problems += reason
            }
        }
        val detail = problems.distinct().joinToString(". ")
        return when {
            applied == 0 && problems.isEmpty() -> TweakReport(id, Outcome.ALREADY_SET, "Already set")
            applied == 0 -> TweakReport(id, Outcome.FAILED, detail)
            problems.isEmpty() -> TweakReport(id, Outcome.APPLIED, "Applied and verified")
            else -> TweakReport(id, Outcome.APPLIED, "$applied of ${plan.size - same} applied. $detail")
        }
    }

    /**
     * Puts previous values back, newest first. If a value is no longer the one SPARK set,
     * someone changed it since, so it is left alone.
     */
    suspend fun restore(sessionId: Long? = null): RestoreReport = lock.withLock {
        withContext(NonCancellable) {
            var restored = 0; var left = 0; var failed = 0
            for (entry in journal.outstanding(sessionId).asReversed()) {
                val handler = handlers[entry.tweak]
                if (handler == null) {
                    journal.update(entry.id, JournalState.LEFT_ALONE, "Operation no longer exists"); left++; continue
                }
                var readError: String? = null
                val now = guarded<String?>({ readError = it; null }) { handler.read(entry.target) }
                when {
                    readError != null -> {
                        journal.update(entry.id, JournalState.RESTORE_FAILED, readError!!); failed++
                    }
                    sameValue(now, entry.previous) -> {
                        journal.update(entry.id, JournalState.RESTORED, "Already back to the previous value"); restored++
                    }
                    !sameValue(now, entry.desired) -> {
                        journal.update(entry.id, JournalState.LEFT_ALONE, "Changed since, so SPARK left it alone"); left++
                    }
                    else -> {
                        val error = guarded<String?>({ it }) { handler.write(entry.target, entry.previous); null }
                        val after = guarded<String?>({ null }) { handler.read(entry.target) }
                        if (error == null && sameValue(after, entry.previous)) {
                            journal.update(entry.id, JournalState.RESTORED, "Verified"); restored++
                        } else {
                            journal.update(
                                entry.id, JournalState.RESTORE_FAILED, error ?: "Android did not keep the restored value",
                            )
                            failed++
                        }
                    }
                }
            }
            RestoreReport(restored, left, failed)
        }
    }

    private inline fun <T> guarded(onError: (String) -> T, block: () -> T): T = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        onError(e.message ?: e.javaClass.simpleName)
    }

    companion object {
        /** Settings report numbers as "1", "1.0" or "1.00" depending on who wrote them. */
        fun sameValue(a: String?, b: String?): Boolean {
            if (a == b) return true
            val x = a?.toFloatOrNull() ?: return false
            val y = b?.toFloatOrNull() ?: return false
            return x == y || abs(x - y) < 0.001f
        }
    }
}
