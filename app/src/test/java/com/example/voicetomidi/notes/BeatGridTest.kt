package com.example.voicetomidi.notes

import org.junit.Assert.*
import org.junit.Test

class BeatGridTest {
    @Test fun `les doubles croches les temps et les mesures suivent le BPM`() {
        val ticks = beatGridTicks(0.0, 2000.0, 120)
        assertEquals((0..16).map { it * 125.0 }, ticks.map { it.timeMs })
        assertEquals(BeatGridLevel.MEASURE, ticks[0].level)
        assertEquals(BeatGridLevel.SUBDIVISION, ticks[1].level)
        assertEquals(BeatGridLevel.BEAT, ticks[4].level)
        assertEquals("1.1", ticks[0].label)
        assertEquals("1.2", ticks[4].label)
        assertEquals("2.1", ticks[16].label)
        assertEquals(ticks.map { it.timeMs * 2 }, beatGridTicks(0.0, 4000.0, 60).map { it.timeMs })
    }

    @Test fun `le decompte et le defilement ne recentrent pas les numeros sur le bord visible`() {
        val ticks = beatGridTicks(0.0, 3000.0, 120, originMs = 2000)
        assertNull(ticks.first().label)
        assertEquals("1.1", ticks.single { it.timeMs == 2000.0 }.label)
        val scrolled = beatGridTicks(625.0, 2375.0, 120)
        assertEquals("1.3", scrolled.single { it.timeMs == 1000.0 }.label)
        assertEquals("2.1", scrolled.single { it.timeMs == 2000.0 }.label)
    }

    @Test fun `un tempo non entier en millisecondes reste cale apres plusieurs minutes`() {
        val ticks = beatGridTicks(170000.0, 180000.0, 93, originMs = 137)
        assertTrue(ticks.isNotEmpty())
        ticks.forEach { assertEquals(137 + it.subdivision * 60000.0 / 93 / 4, it.timeMs, 1e-8) }
        assertTrue(beatGridTicks(0.0, 0.0, 120).isEmpty())
    }
}
