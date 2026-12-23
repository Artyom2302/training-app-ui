package com.example.kbell.core.progress

import org.junit.Assert.assertEquals
import org.junit.Test

class ProgressChartDatesTest {
    /** Five points 60 apart on a chart 264 wide, the first and the last 12 from its edges. */
    private val centres = listOf(12f, 72f, 132f, 192f, 252f)
    private val canvas = 264f

    @Test
    fun `every date is drawn while they do not touch`() {
        // Short dates, "23 дек": 32 wide, 60 apart.
        assertEquals(listOf(0, 1, 2, 3, 4), ChartDates.fitting(listOf(32f, 32f, 32f, 32f, 32f), centres, canvas, gap = 4f))
    }

    @Test
    fun `long dates leave out what does not fit and keep the ends`() {
        // "23 дек 2025" is 60 wide, as far apart as the points: one in the middle still fits.
        val long = listOf(60f, 60f, 60f, 60f, 60f)
        assertEquals(listOf(0, 2, 4), ChartDates.fitting(long, centres, canvas, gap = 4f))
    }

    @Test
    fun `on a narrow screen only the first and the last stay`() {
        // The same dates on a chart 140 wide, the points 29 apart.
        val narrow = listOf(12f, 41f, 70f, 99f, 128f)
        assertEquals(listOf(0, 4), ChartDates.fitting(listOf(60f, 60f, 60f, 60f, 60f), narrow, 140f, gap = 4f))
    }

    @Test
    fun `the ends stay even where they do not both fit`() {
        // A chart 100 wide: nothing is to be done, and the first and the last are not dropped.
        assertEquals(listOf(0, 4), ChartDates.fitting(listOf(60f, 60f, 60f, 60f, 60f), listOf(10f, 30f, 50f, 70f, 90f), 100f, gap = 4f))
    }

    @Test
    fun `a date moved in from the edge is measured where it is drawn`() {
        // The first date is wider than the room to the left of its point, so it is moved in: the second no longer fits next to it.
        assertEquals(listOf(0, 2, 4), ChartDates.fitting(listOf(60f, 32f, 32f, 32f, 32f), centres, canvas, gap = 4f))
    }

    @Test
    fun `ten points take every other date or so`() {
        // Ten points 32 apart on a chart 312 wide; a date is 32 wide, so neighbours cannot both be drawn.
        val ten = (0 until 10).map { 12f + 32f * it }
        val wide = List(10) { 32f }
        assertEquals(listOf(0, 2, 5, 7, 9), ChartDates.fitting(wide, ten, 312f, gap = 4f))
    }

    @Test
    fun `one date is drawn and none makes none`() {
        assertEquals(listOf(0), ChartDates.fitting(listOf(40f), listOf(100f), canvas, gap = 4f))
        assertEquals(emptyList<Int>(), ChartDates.fitting(emptyList(), emptyList(), canvas, gap = 4f))
    }

    @Test
    fun `a date wider than the chart does not break the choice`() {
        assertEquals(listOf(0, 2), ChartDates.fitting(listOf(300f, 40f, 40f), listOf(12f, 132f, 252f), canvas, gap = 4f))
    }
}
