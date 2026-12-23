package com.example.kbell.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException
import java.util.UUID

/** A file of its own in DataStore, apart from the settings: nothing in it belongs to the database, so it needs no migration. */
private val Context.programsStore: DataStore<Preferences> by preferencesDataStore(name = "programs")

/** How saving a program ended. */
sealed interface Saving {
    /** The program is saved under its name. */
    data class Saved(val program: Program) : Saving

    /** Another program already goes by this name; nothing is written. */
    data object NameTaken : Saving
}

/** How deleting a program ended. */
sealed interface Deleting {
    /** The program is deleted. */
    data object Deleted : Deleting
}

/** Nothing was written: the saved programs cannot be read and are never written over. [problem] says why. */
data class Refused(val problem: ProgramCodec.Problem) : Saving, Deleting

/**
 * The programs saved on this phone. All calls are safe from any thread. The programs are one
 * text that is always written whole, so the file holds either every program or none.
 *
 * A text that cannot be read is never taken for an empty storage: the store says so in
 * [problem], and [save] and [delete] refuse to write over it.
 */
class ProgramStore(
    private val store: DataStore<Preferences>,
    private val clock: () -> Long = System::currentTimeMillis,
    private val newId: () -> String = { UUID.randomUUID().toString() },
) {
    /** The programs in the file of their own that belongs to the app. */
    constructor(context: Context) : this(context.applicationContext.programsStore)

    private val key = stringPreferencesKey("programs")

    /** Every program by its name. Empty while there are none — and while the saved ones cannot be read, which [problem] says. */
    val programs: Flow<List<Program>> = stored().map { (it as? StoredPrograms.Read)?.programs ?: emptyList() }

    /** Why the saved programs cannot be read; null when they can, and also when none are saved yet. */
    val problem: Flow<ProgramCodec.Problem?> = stored().map { (it as? StoredPrograms.Unreadable)?.problem }

    private fun stored(): Flow<StoredPrograms> = store.data
        .map { ProgramCodec.read(it[key]) }
        .catch { e ->
            if (e !is IOException) throw e
            emit(StoredPrograms.Unreadable(ProgramCodec.Problem.READ_ERROR))
        }

    /**
     * Adds a program. [Refused] when the saved programs cannot be read: they are never written
     * over. Looking at them and writing goes in one step, so that no other change slips in between.
     */
    suspend fun save(name: String, exercises: List<ProgramExercise>): Saving {
        val wanted = name.trim()
        require(wanted.isNotEmpty()) { "a program has a name" }
        require(exercises.isNotEmpty()) { "a program has at least one exercise" }
        var result: Saving? = null
        store.edit { prefs ->
            result = when (val stored = ProgramCodec.read(prefs[key])) {
                is StoredPrograms.Unreadable -> Refused(stored.problem)
                is StoredPrograms.Read -> {
                    val current = stored.programs
                    if (current.any { Program.sameName(it.name, wanted) }) {
                        Saving.NameTaken
                    } else {
                        val program = Program(id = newId(), name = wanted, exercises = exercises, savedAtMs = clock())
                        write(prefs, current + program)
                        Saving.Saved(program)
                    }
                }
            }
        }
        return checkNotNull(result)
    }

    /** Deletes the program. [Refused] when the saved programs cannot be read: they are never written over. */
    suspend fun delete(id: String): Deleting {
        var result: Deleting? = null
        store.edit { prefs ->
            result = when (val stored = ProgramCodec.read(prefs[key])) {
                is StoredPrograms.Unreadable -> Refused(stored.problem)
                is StoredPrograms.Read -> {
                    write(prefs, stored.programs.filterNot { it.id == id })
                    Deleting.Deleted
                }
            }
        }
        return checkNotNull(result)
    }

    /** Writes the programs whole, by their name. */
    private fun write(prefs: MutablePreferences, programs: List<Program>) {
        prefs[key] = ProgramCodec.encode(programs.sortedBy { it.name.lowercase() })
    }
}
