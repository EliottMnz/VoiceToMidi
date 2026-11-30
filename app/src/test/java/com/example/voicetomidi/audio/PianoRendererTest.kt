package com.example.voicetomidi.audio

import com.example.voicetomidi.notes.NoteEvent
import com.example.voicetomidi.notes.PitchBendEvent
import com.example.voicetomidi.pitch.YinPitchDetector
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*
import org.junit.Assert.*
import org.junit.Test

class PianoRendererTest {
    @Test fun lesSamplesCouvrentLeClavierEtFinissentSansClic() {
        PianoSampleBank.preload()
        for (midi in 0..127) {
            val source = PianoSampleBank.sample(midi)
            if (midi in 21..108) assertTrue(abs(source.rootMidi - midi) <= 1)
            assertTrue(source.pcm.size > 44100)
            assertEquals(0, source.pcm.first().toInt())
            assertEquals(0, source.pcm.last().toInt())
        }
        assertNotNull(javaClass.getResource("/piano/LICENSE.txt"))
        assertNotNull(javaClass.getResource("/piano/NOTICE.txt"))
    }

    @Test fun lesSixNotesDUnAccordSontAudiblesSansEcretage() {
        val pitches = listOf(48, 52, 55, 59, 62, 65)
        val renderer = TempoRenderer(pitches.map { NoteEvent(it, 0, 1000, 127) })
        val pcm = ShortArray(44100)
        renderer.render(pcm)
        val rms = sqrt(pcm.sumOf { (it / 32768.0).pow(2) } / pcm.size)
        assertTrue("RMS=$rms", rms > .015)
        assertTrue(pcm.maxOf { abs(it.toInt()) } < 30000)
        val window = pcm.copyOfRange(4410, 22050)
        fun power(frequency: Double): Double {
            val coefficient = 2 * cos(2 * PI * frequency / 44100)
            var a = 0.0; var b = 0.0
            for (i in window.indices) {
                val value = window[i] * (.5 - .5 * cos(2 * PI * i / window.size)) + coefficient * a - b
                b = a; a = value
            }
            return a * a + b * b - coefficient * a * b
        }
        for (midi in pitches) {
            val hz = 440 * 2.0.pow((midi - 69) / 12.0)
            val fundamental = (-3..3).maxOf { power(hz * 2.0.pow(it / 1200.0 * 5)) }
            assertTrue("Fondamentale absente : $midi", fundamental > 1e9)
        }
        renderer.render(ShortArray(44100))
        assertTrue(renderer.finished)
    }

    @Test fun lePitchBendEtLeTempoNeCoupentPasUneNote() {
        val renderer = TempoRenderer(listOf(NoteEvent(69, 0, 3000, 100)),
            bends = listOf(PitchBendEvent(200, 16383)))
        renderer.render(ShortArray(22050))
        renderer.bpm = 240
        val pcm = ShortArray(4096)
        renderer.render(pcm)
        val pitch = YinPitchDetector(44100).detectPitch(FloatArray(pcm.size) { pcm[it] / 32768f })
        assertNotNull(pitch.frequencyHz)
        assertEquals(493.88, pitch.frequencyHz!!.toDouble(), 4.0)
        assertFalse(renderer.finished)
    }

    @Test fun genereUnApercuDAccordsAvecLeMemeMoteurQueLApplication() {
        val chords = listOf(listOf(48, 60, 64, 67), listOf(45, 57, 60, 64),
            listOf(41, 53, 57, 60), listOf(43, 55, 59, 62))
        val notes = chords.flatMapIndexed { index, pitches ->
            pitches.map { NoteEvent(it, index * 1800L, index * 1800L + 1500, 110) }
        }
        val pcm = ShortArray(44100 * 8)
        TempoRenderer(notes).render(pcm)
        val data = ByteBuffer.allocate(44 + pcm.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        data.put("RIFF".toByteArray()).putInt(36 + pcm.size * 2).put("WAVEfmt ".toByteArray())
        data.putInt(16).putShort(1).putShort(1).putInt(44100).putInt(88200)
        data.putShort(2).putShort(16).put("data".toByteArray()).putInt(pcm.size * 2)
        pcm.forEach { data.putShort(it) }
        File("build/reports/audio/piano-doux-accords.wav").apply { parentFile?.mkdirs(); writeBytes(data.array()) }
        assertTrue(pcm.any { it.toInt() != 0 })
    }
}
