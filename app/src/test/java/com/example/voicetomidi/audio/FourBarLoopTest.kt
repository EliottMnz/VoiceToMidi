package com.example.voicetomidi.audio

import com.example.voicetomidi.notes.NoteEvent
import com.example.voicetomidi.notes.PitchBendEvent
import com.example.voicetomidi.pitch.YinPitchDetector
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class FourBarLoopTest {
    private val kick = NoteEvent(36, 0, 100, 110)

    @Test fun quatreMesuresFontToujoursSeizeTemps() {
        assertEquals(24000L, fourBarDurationMs(40))
        assertEquals(8000L, fourBarDurationMs(120))
        assertEquals(3200L, fourBarDurationMs(300))
        assertEquals(10323L, fourBarDurationMs(93))
        assertEquals(25.0, fourBarPositionMs(16025.0), .00001)
    }

    @Test fun unePriseCourteAttendLaFinDesQuatreMesuresAvantDeRepartir() {
        val renderer = TempoRenderer(emptyList(), drumNotes = listOf(kick), loopEnabled = true)
        renderer.render(ShortArray(44100))
        val silence = ShortArray(44100 * 6)
        renderer.render(silence)
        assertTrue(silence.all { it.toInt() == 0 })
        assertFalse(renderer.finished)
        val boundary = ShortArray(44100 * 2)
        renderer.render(boundary)
        assertTrue(boundary.take(40000).all { it.toInt() == 0 })
        assertTrue(boundary.drop(44110).any { abs(it.toInt()) > 100 })
        assertEquals(9000.0, renderer.positionMs, .001)
    }

    @Test fun lesNotesApresLaQuatriemeMesureNeSontPasLuesDansLaBoucle() {
        val a = TempoRenderer(emptyList(), drumNotes = listOf(kick), loopEnabled = true)
        val b = TempoRenderer(emptyList(), drumNotes = listOf(kick, kick.copy(startTimeMs = 8500, endTimeMs = 8600)), loopEnabled = true)
        val expected = ShortArray(44100 * 10)
        val actual = ShortArray(expected.size)
        a.render(expected); b.render(actual)
        assertArrayEquals(expected, actual)
    }

    @Test fun lesQueuesDeCymbalesNeSontPasCoupeesALaFrontiere() {
        val crash = NoteEvent(49, 7900, 15900, 100)
        val looping = TempoRenderer(emptyList(), drumNotes = listOf(crash), loopEnabled = true)
        val normal = TempoRenderer(emptyList(), drumNotes = listOf(crash))
        val expected = ShortArray(44100 * 10)
        val actual = ShortArray(expected.size)
        normal.render(expected); looping.render(actual)
        assertArrayEquals(expected, actual)
    }

    @Test fun lePitchBendRevientAuDebutEtLeTempoNeChangePasLaLongueurMusicale() {
        val renderer = TempoRenderer(listOf(NoteEvent(69, 0, 7900, 110)),
            bends = listOf(PitchBendEvent(1000, 16383)), loopEnabled = true)
        renderer.render(ShortArray(44100 * 4))
        renderer.bpm = 240
        renderer.render(ShortArray(44100 * 2 + 4410))
        assertEquals(8200.0, renderer.positionMs, .001)
        val pcm = ShortArray(4096)
        renderer.render(pcm)
        val pitch = YinPitchDetector(44100).detectPitch(FloatArray(pcm.size) { pcm[it] / 32768f })
        assertNotNull(pitch.frequencyHz)
        assertEquals(440.0, pitch.frequencyHz!!.toDouble(), 3.0)
        assertFalse(renderer.finished)
    }

    @Test fun laBoucleEstSauvegardeeEtLesAnciensProjetsRestentLisibles() {
        val project = com.example.voicetomidi.project.Project(1, "Boucle", loopEnabled = true)
        assertEquals(project, com.example.voicetomidi.project.ProjectJson.decode(
            com.example.voicetomidi.project.ProjectJson.encode(listOf(project))).single())
        val legacy = """{"projects":[{"id":1,"name":"Ancien","tracks":[]}]}"""
        assertFalse(com.example.voicetomidi.project.ProjectJson.decode(legacy).single().loopEnabled)
    }
}
