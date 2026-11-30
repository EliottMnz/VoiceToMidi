package com.example.voicetomidi.notes

import com.example.voicetomidi.drums.quantizeDrums
import org.junit.Assert.*
import org.junit.Test

class RhythmSnapTest {
    @Test fun lesTempsPrincipauxDepartagentLesPositionsAmbigues() {
        assertEquals(500L, snapToBeatGrid(438, 120))
        assertEquals(500L, snapToBeatGrid(562, 120))
        assertEquals(375L, snapToBeatGrid(420, 120))
        assertEquals(625L, snapToBeatGrid(580, 120))
        // Une syncope jouée sur la grille reste une syncope.
        for (t in 0L..4000L step 125L) assertEquals(t, snapToBeatGrid(t, 120))
    }

    @Test fun lesGrillesSuiventLeTempoEtLeDecompteSansDerive() {
        for (bpm in listOf(40, 93, 120, 300)) {
            val origin = 2137L
            for (i in 0..400) {
                val expected = origin + Math.round(i * 60000.0 / bpm / 4)
                val snapped = snapToBeatGrid(expected + 7, bpm, origin)
                assertEquals(expected, snapped)
                assertEquals(snapped, snapToBeatGrid(snapped, bpm, origin))
            }
        }
    }

    @Test fun laMelodieGardeSesNotesEtDesFinsSurLaGrille() {
        val notes = listOf(NoteEvent(60, 438, 782, 91), NoteEvent(64, 790, 799, 103),
            NoteEvent(67, 802, 1100, 77))
        val result = snapMelodyToBeatGrid(notes, 120)
        assertEquals(notes.map { it.midiNote }, result.map { it.midiNote })
        assertEquals(notes.map { it.velocity }, result.map { it.velocity })
        assertEquals(500L, result[0].startTimeMs)
        assertEquals(750L, result[1].startTimeMs)
        assertEquals(750L, result[2].startTimeMs)
        result.forEach {
            assertEquals(0L, it.startTimeMs % 125)
            assertEquals(0L, it.endTimeMs % 125)
            assertTrue(it.durationMs > 0)
        }
        assertEquals(result, snapMelodyToBeatGrid(result, 120))
    }

    @Test fun laBatterieGardeLaPolyphonieEtLaResonance() {
        val notes = listOf(NoteEvent(36, 438, 738, 104), NoteEvent(49, 562, 8562, 96))
        val result = quantizeDrums(notes, 120)
        assertEquals(listOf(500L, 500L), result.map { it.startTimeMs })
        assertEquals(notes.map { it.durationMs }, result.map { it.durationMs })
        assertEquals(notes.map { it.midiNote }, result.map { it.midiNote })
        assertEquals(result, quantizeDrums(result, 120))
    }
}
