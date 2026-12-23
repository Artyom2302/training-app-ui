package com.example.kbell.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogSearchTest {
    private fun byId(id: Long) = BuiltInExercises.byId(id)!!
    private val swingOne = byId(BuiltInExercises.SWING_ONE_HAND)
    private val plank = byId(BuiltInExercises.FOREARM_PLANK)

    @Test
    fun `a name is found however it is typed`() {
        assertTrue(CatalogSearch.matches(swingOne, "махи одной рукой"))
        assertTrue(CatalogSearch.matches(swingOne, "  МАХИ   Одной  "))
        assertTrue(CatalogSearch.matches(swingOne, "одной рукой махи"))
        assertTrue(CatalogSearch.matches(byId(BuiltInExercises.ROW), "тяга в наклоне"))
        // Every word has to be there.
        assertFalse(CatalogSearch.matches(swingOne, "махи двумя"))
        assertFalse(CatalogSearch.matches(swingOne, "жим"))
    }

    @Test
    fun `a synonym finds the exercise as well as the name`() {
        assertTrue(CatalogSearch.matches(swingOne, "свинг одной"))
        assertTrue(CatalogSearch.matches(byId(BuiltInExercises.SNATCH), "снэтч"))
        assertTrue(CatalogSearch.matches(byId(BuiltInExercises.GET_UP), "турецкий"))
        assertTrue(CatalogSearch.matches(byId(BuiltInExercises.CARRY), "прогулка фермера"))
        assertTrue(CatalogSearch.matches(byId(BuiltInExercises.PRESS), "толчок"))
        assertFalse(CatalogSearch.matches(byId(BuiltInExercises.PRESS), "турецкий"))
    }

    @Test
    fun `letters that are typed either way and punctuation do not matter`() {
        assertEquals("речка", CatalogSearch.plain("  Речка, "))
        assertEquals("жим над головой", CatalogSearch.plain("«Жим Над Головой»!"))
        assertTrue(CatalogSearch.matches(byId(BuiltInExercises.GET_UP), "турецкий подъем"))
        assertTrue(CatalogSearch.matches(byId(BuiltInExercises.GET_UP), "подъём"))
        // An empty search shows everything.
        assertTrue(CatalogSearch.matches(plank, ""))
        assertTrue(CatalogSearch.matches(plank, "   "))
    }

    @Test
    fun `new exercises are found by common names and equipment`() {
        val queries = mapOf(
            "классическая становая" to BuiltInExercises.DEADLIFT,
            "RDL" to BuiltInExercises.ROMANIAN_DEADLIFT,
            "на бицепс" to BuiltInExercises.BICEPS_CURL,
            "жим лежа" to BuiltInExercises.FLOOR_PRESS,
            "воздушный присед" to BuiltInExercises.AIR_SQUAT,
            "приседания без гири" to BuiltInExercises.AIR_SQUAT,
            "wall sit" to BuiltInExercises.WALL_SIT,
        )
        for ((query, id) in queries) {
            val matches = CatalogSearch.filter(BuiltInExercises.all, query, null, Equipment.ANY)
            assertEquals(query, listOf(id), matches.map { it.id })
        }
    }

    @Test
    fun `the list keeps its order under a search and the filters`() {
        val all = BuiltInExercises.all
        assertEquals(all, CatalogSearch.filter(all, "", null, Equipment.ANY))

        val planks = CatalogSearch.filter(all, "планка", null, Equipment.ANY)
        assertEquals(listOf(BuiltInExercises.FOREARM_PLANK, BuiltInExercises.SIDE_PLANK), planks.map { it.id })

        val withoutBell = CatalogSearch.filter(all, "", null, Equipment.WITHOUT_BELL)
        assertEquals(planks + listOf(byId(BuiltInExercises.AIR_SQUAT), byId(BuiltInExercises.WALL_SIT)), withoutBell)
        assertEquals(all.size - 4, CatalogSearch.filter(all, "", null, Equipment.WITH_BELL).size)

        // The core is trained by many exercises; only the ones without a bell are left with the filter on.
        val coreWithoutBell = CatalogSearch.filter(all, "", Muscle.CORE, Equipment.WITHOUT_BELL)
        assertEquals(planks + byId(BuiltInExercises.AIR_SQUAT), coreWithoutBell)
        assertEquals(emptyList<Exercise>(), CatalogSearch.filter(all, "", Muscle.CHEST, Equipment.WITHOUT_BELL))
        assertEquals(listOf(byId(BuiltInExercises.FLOOR_PRESS)), CatalogSearch.filter(all, "", Muscle.CHEST, Equipment.WITH_BELL))
    }

    @Test
    fun `every built-in exercise has other names to be found by`() {
        for (exercise in BuiltInExercises.all) {
            assertTrue(exercise.name, exercise.synonyms.isNotEmpty())
            // A synonym is something else than the name itself, and unique to one exercise.
            for (synonym in exercise.synonyms) {
                assertTrue("$synonym of ${exercise.name}", CatalogSearch.plain(synonym) != CatalogSearch.plain(exercise.name))
                val owners = BuiltInExercises.all.filter { CatalogSearch.plain(it.name).contains(CatalogSearch.plain(synonym)) }
                assertTrue("$synonym also names $owners", owners.all { it.id == exercise.id })
            }
        }
    }
}
