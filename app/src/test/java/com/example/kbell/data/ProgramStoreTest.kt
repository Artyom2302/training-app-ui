package com.example.kbell.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.example.kbell.core.model.BuiltInExercises
import com.example.kbell.workout.ExerciseSelection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files

/**
 * The store over a real DataStore file, as the app has one — only made without an Android
 * context. The file is put to the test directly where a damaged or a foreign text is needed.
 */
class ProgramStoreTest {
    private val key = stringPreferencesKey("programs")
    private val swings = ProgramExercise.of(ExerciseSelection(BuiltInExercises.byId(BuiltInExercises.SWING_TWO_HANDS)!!, 16, targetReps = 10))

    private lateinit var dir: File
    private lateinit var scope: CoroutineScope
    private lateinit var data: DataStore<Preferences>
    private lateinit var store: ProgramStore
    private var nextId = 0

    @Before
    fun setUp() {
        dir = Files.createTempDirectory("programs").toFile()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        data = PreferenceDataStoreFactory.create(scope = scope) { File(dir, "programs.preferences_pb") }
        store = ProgramStore(data, clock = { 1_000 }, newId = { "id-${nextId++}" })
    }

    @After
    fun tearDown() {
        scope.cancel()
        dir.deleteRecursively()
    }

    private fun program(id: String, name: String) = Program(id = id, name = name, exercises = listOf(swings), savedAtMs = 1_000)

    /** The text in the file, read past the store. */
    private fun storedText(): String? = runBlocking { data.data.first()[key] }

    /** The whole file as it lies on the disk. */
    private fun storedBytes(): ByteArray = File(dir, "programs.preferences_pb").readBytes()

    /** A text gets into the file the way a damaged or a foreign one does: past the store. */
    private fun seed(text: String) = runBlocking { data.edit { it[key] = text } }

    private fun names(): List<String> = runBlocking { store.programs.first().map { it.name } }

    @Test
    fun `a read failure is distinct from an empty store`() {
        val unavailable = object : DataStore<Preferences> by data {
            override val data = flow<Preferences> { throw IOException("read failed") }
        }
        assertEquals(ProgramCodec.Problem.READ_ERROR, runBlocking { ProgramStore(unavailable).problem.first() })
    }

    @Test
    fun `an empty storage has no problem and takes the first program`() {
        runBlocking {
            assertNull(store.problem.first())
            assertEquals(emptyList<Program>(), store.programs.first())
        }

        val result = runBlocking { store.save(" Утро ", listOf(swings)) }

        assertEquals(Saving.Saved(program("id-0", "Утро")), result)
        assertEquals(listOf(program("id-0", "Утро")), runBlocking { store.programs.first() })
        assertNull(runBlocking { store.problem.first() })
    }

    @Test
    fun `a damaged text is reported, and neither saving nor deleting writes over it`() {
        seed("{not json")
        val before = storedBytes()

        assertEquals(ProgramCodec.Problem.DAMAGED, runBlocking { store.problem.first() })
        assertEquals(emptyList<Program>(), names())
        assertEquals(Refused(ProgramCodec.Problem.DAMAGED), runBlocking { store.save("Утро", listOf(swings)) })
        assertEquals(Refused(ProgramCodec.Problem.DAMAGED), runBlocking { store.delete("id-0") })

        assertEquals("{not json", storedText())
        assertArrayEquals(before, storedBytes())
    }

    @Test
    fun `a text of another format is reported, and neither saving nor deleting writes over it`() {
        val other = ProgramCodec.encode(listOf(program("id-0", "Утро"))).replace("\"version\":1", "\"version\":2")
        seed(other)
        val before = storedBytes()

        assertEquals(ProgramCodec.Problem.UNKNOWN_FORMAT, runBlocking { store.problem.first() })
        assertEquals(Refused(ProgramCodec.Problem.UNKNOWN_FORMAT), runBlocking { store.save("Утро", listOf(swings)) })
        assertEquals(Refused(ProgramCodec.Problem.UNKNOWN_FORMAT), runBlocking { store.delete("id-0") })

        assertEquals(other, storedText())
        assertArrayEquals(before, storedBytes())
    }

    @Test
    fun `a name another program goes by is refused and nothing is written`() {
        runBlocking { store.save("Утро", listOf(swings)) }
        val before = storedText()

        assertEquals(Saving.NameTaken, runBlocking { store.save("  утро ", listOf(swings)) })

        assertEquals(before, storedText())
        assertEquals(listOf("Утро"), names())
    }

    @Test
    fun `deleting takes out that program alone`() {
        runBlocking { store.save("Утро", listOf(swings)) }
        runBlocking { store.save("Вечер", listOf(swings)) }

        assertEquals(Deleting.Deleted, runBlocking { store.delete("id-0") })

        assertEquals(listOf("Вечер"), names())
        // One that is not there any more is not an error: there is nothing left to delete.
        assertEquals(Deleting.Deleted, runBlocking { store.delete("id-gone") })
        assertEquals(listOf("Вечер"), names())
    }

    @Test
    fun `programs come out by their name`() {
        runBlocking { store.save("Утро", listOf(swings)) }
        runBlocking { store.save("Азбука", listOf(swings)) }

        assertEquals(listOf("Азбука", "Утро"), names())
    }
}
