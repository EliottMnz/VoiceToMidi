package com.example.voicetomidi.notes

import org.junit.Assert.*
import org.junit.Test

class OctaveTransposeTest {
    @Test fun monterPuisDescendreConserveLeRythmeLaVelociteEtLesIntervalles() {
        val notes = listOf(NoteEvent(60, 125, 500, 94), NoteEvent(67, 750, 1500, 112))
        val higher = transposeOctaves(notes, 1)
        assertEquals(listOf(72, 79), higher.map { it.midiNote })
        assertEquals(notes, transposeOctaves(higher, -1))
        assertEquals(notes.map { it.startTimeMs }, higher.map { it.startTimeMs })
        assertEquals(notes.map { it.endTimeMs }, higher.map { it.endTimeMs })
        assertEquals(notes.map { it.velocity }, higher.map { it.velocity })
    }

    @Test fun lesLimitesMidiBloquentTouteLaTranspositionSansDeformerLaMelodie() {
        val low = listOf(NoteEvent(11, 0, 500, 100), NoteEvent(60, 500, 1000, 100))
        val high = listOf(NoteEvent(60, 0, 500, 100), NoteEvent(116, 500, 1000, 100))
        assertFalse(canTransposeOctaves(low, -1))
        assertFalse(canTransposeOctaves(high, 1))
        assertEquals(low, transposeOctaves(low, -1))
        assertEquals(high, transposeOctaves(high, 1))
        assertTrue(canTransposeOctaves(listOf(low[0].copy(midiNote = 12)), -1))
        assertTrue(canTransposeOctaves(listOf(high[1].copy(midiNote = 115)), 1))
        assertFalse(canTransposeOctaves(emptyList(), 1))
    }
}
