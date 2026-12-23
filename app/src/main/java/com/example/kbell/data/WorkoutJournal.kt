package com.example.kbell.data

import com.example.kbell.workout.ExerciseGroup
import com.example.kbell.workout.WorkoutDraft
import com.example.kbell.workout.WorkoutSessionManager
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Where the workout in progress meets the storage: the journal entry, and the draft that
 * outlives the process. The session is the only place that knows what was done; this is the only
 * place that writes it down.
 */
class WorkoutJournal(
    private val repository: WorkoutRepository,
    private val session: WorkoutSessionManager,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    /**
     * Every change of the workout takes its turn. The screen writes the draft right after it
     * commits an exercise and then finishes the workout; without the order kept, the draft could
     * land in the database after the save deleted it and outlive its workout.
     */
    private val lock = Mutex()

    /**
     * Saves the workout in progress [sessionId] and clears it. Returns the id of the workout in
     * the journal, or null when there was nothing to save.
     *
     * [sessionId] is read when the wish to finish arises, not when the save runs. A second finish
     * of the same workout — the button and the screen moving on by itself — returns the id of the
     * entry the first one wrote. A finish that arrives after its workout was discarded saves
     * nothing, whatever is in progress by then.
     */
    suspend fun finish(sessionId: String = session.id): Long? = lock.withLock {
        if (sessionId != session.id) {
            return@withLock session.saved?.takeIf { it.sessionId == sessionId }?.workoutId
        }
        val groups = session.groups.value
        if (groups.isEmpty()) return@withLock null
        val workoutId = repository.saveWorkout(groups, session.startedAtMs, clock(), sessionId)
        session.markSaved(workoutId)
        workoutId
    }

    /** Throws the workout in progress away without saving it, its draft included. */
    suspend fun discard() = lock.withLock {
        val sessionId = session.id
        session.reset()
        if (sessionId.isNotEmpty()) repository.deleteDraft(sessionId)
    }

    /**
     * Brings the draft of the workout in step with what is done. [pending] is the exercise being
     * done with its closed sets: they are not part of the workout until the exercise is over.
     * Nothing is written before the workout has begun — or once it is over, as with a draft
     * asked for just as the workout was being finished.
     */
    suspend fun writeDraft(pending: ExerciseGroup?) = lock.withLock {
        val sessionId = session.id
        if (sessionId.isEmpty()) return@withLock
        repository.writeDraft(
            WorkoutDraft.of(
                sessionId = sessionId,
                startedAtMs = session.startedAtMs,
                done = session.groups.value,
                pending = pending,
                current = session.selection,
                queue = session.queue.value,
                setTotal = session.setTotal,
            ),
            clock(),
        )
    }

    /** The workout of a draft goes on: back into the workout in progress under its own identity. */
    suspend fun resume(draft: WorkoutDraft) = lock.withLock {
        val library = repository.exercises().associateBy { it.id }
        session.restore(draft.restore(library::get))
        // The workout lives in the session again; its next draft is written under the same identity.
        repository.deleteDraft(draft.sessionId)
    }

    /** Writes the done part of a draft into the journal and drops the draft. Returns the id of the workout, or null. */
    suspend fun saveDraft(sessionId: String): Long? = repository.saveDraft(sessionId, clock())

    suspend fun deleteDraft(sessionId: String) = repository.deleteDraft(sessionId)
}
