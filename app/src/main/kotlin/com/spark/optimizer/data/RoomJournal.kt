package com.spark.optimizer.data

import com.spark.core.tweak.ChangeJournal
import com.spark.core.tweak.JournalEntry
import com.spark.core.tweak.JournalState
import com.spark.core.tweak.TweakId

class RoomJournal(private val dao: ChangeDao) : ChangeJournal {
    override suspend fun insert(entry: JournalEntry): Long {
        val now = System.currentTimeMillis()
        return dao.insert(
            ChangeRow(
                sessionId = entry.sessionId, tweak = entry.tweak.name, target = entry.target,
                previous = entry.previous, desired = entry.desired, state = entry.state.name,
                note = entry.note, createdAt = now, updatedAt = now,
            ),
        )
    }

    override suspend fun update(id: Long, state: JournalState, note: String) =
        dao.update(id, state.name, note, System.currentTimeMillis())

    override suspend fun outstanding(sessionId: Long?): List<JournalEntry> =
        dao.outstanding(sessionId).mapNotNull { r ->
            val tweak = TweakId.entries.firstOrNull { it.name == r.tweak } ?: return@mapNotNull null
            JournalEntry(
                r.id, r.sessionId, tweak, r.target, r.previous, r.desired, JournalState.valueOf(r.state), r.note,
            )
        }
}
