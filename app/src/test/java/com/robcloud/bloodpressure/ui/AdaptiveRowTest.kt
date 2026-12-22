package com.robcloud.bloodpressure.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AdaptiveRowTest {
    @Test
    fun `splits by weight alone when everything fits`() =
        assertEquals(listOf(listOf(200, 100)), adaptiveLines(listOf(80, 80), listOf(2f, 1f), gap = 10, max = 310))

    @Test
    fun `stays on one line when only the split is the problem`() {
        val lines = adaptiveLines(listOf(80, 120), listOf(2f, 1f), gap = 10, max = 300)
        assertEquals(1, lines.size)
        assertTrue(lines[0][0] >= 80 && lines[0][1] >= 120)
        assertTrue(lines[0].sum() + 10 <= 300)
    }

    @Test
    fun `moves what doesn't fit to the next line, which it fills`() =
        assertEquals(listOf(listOf(200, 90), listOf(300)), adaptiveLines(listOf(200, 90, 50), listOf(1f, 1f, 1f), 10, 300))

    @Test
    fun `never asks for more than the width there is`() =
        assertEquals(listOf(listOf(300), listOf(300)), adaptiveLines(listOf(500, 50), listOf(1f, 1f), 10, 300))
}
