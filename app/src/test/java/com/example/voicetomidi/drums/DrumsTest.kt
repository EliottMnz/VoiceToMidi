package com.example.voicetomidi.drums

import com.example.voicetomidi.audio.TempoRenderer
import com.example.voicetomidi.midi.MidiFileWriter
import com.example.voicetomidi.notes.NoteEvent
import com.example.voicetomidi.project.ProjectTrack
import com.example.voicetomidi.project.TrackKind
import java.io.ByteArrayInputStream
import javax.sound.midi.MidiSystem
import javax.sound.midi.ShortMessage
import org.junit.Assert.*
import org.junit.Test

class DrumsTest {
    @Test fun `le calage garde les frappes simultanees et les queues de cymbales`() {
        val notes = listOf(NoteEvent(36, 139, 379, 105), NoteEvent(49, 141, 1341, 90), NoteEvent(38, 633, 853, 100))
        val output = quantizeDrums(notes, 120)
        assertEquals(listOf(125L, 125L, 625L), output.map { it.startTimeMs })
        assertEquals(notes.map { it.durationMs }, output.map { it.durationMs })
        assertEquals(output, ProjectTrack(1, "Drums", TrackKind.DRUMS, notes).alignedToGrid().notes)
    }

    @Test fun `les frappes en avance ou en retard retrouvent les doubles croches dans le MIDI`() {
        for (bpm in listOf(40, 93, 120, 173, 300)) {
            val grid = 60000.0 / bpm / 4
            val steps = listOf(0, 2, 4, 7, 8)
            val jitter = listOf(0.0, -0.24, 0.31, -0.18, 0.29)
            val raw = DrumInstrument.entries.mapIndexed { i, instrument ->
                val start = Math.round((steps[i] + jitter[i]) * grid)
                NoteEvent(instrument.midiNote, start, start + instrument.durationMs, 90 + i)
            }
            val aligned = quantizeDrums(raw, bpm)
            assertEquals(steps.map { Math.round(it * grid) }, aligned.map { it.startTimeMs })
            assertEquals(raw.map { it.durationMs }, aligned.map { it.durationMs })
            assertEquals(raw.map { it.velocity }, aligned.map { it.velocity })
            val midi = MidiSystem.getSequence(ByteArrayInputStream(MidiFileWriter(beatsPerMinute = bpm).writeDrums(aligned)))
            val track = midi.tracks.single()
            val ticks = (0 until track.size()).filter {
                val message = track.get(it).message as? ShortMessage
                message?.command == ShortMessage.NOTE_ON && message.data2 > 0
            }.map { track.get(it).tick }
            assertEquals(steps.size, ticks.size)
            // Les dates sont stockées en ms entières : l'export à 480 ticks peut arrondir d'un tick.
            ticks.zip(steps).forEach { (tick, step) -> assertEquals(step * 120.0, tick.toDouble(), 1.0) }
        }
    }

    @Test fun `le MIDI de batterie utilise exclusivement le canal dix`() {
        val sequence = MidiSystem.getSequence(ByteArrayInputStream(MidiFileWriter(beatsPerMinute = 90)
            .writeDrums(DrumInstrument.entries.map { NoteEvent(it.midiNote, 0, 100, 100) })))
        val track = sequence.tracks.single()
        val messages = (0 until track.size()).mapNotNull { track.get(it).message as? ShortMessage }
        assertTrue(messages.isNotEmpty())
        assertTrue(messages.all { it.channel == 9 })
        assertEquals(listOf(36, 38, 42, 46, 49), messages.filter { it.command == ShortMessage.NOTE_ON }.map { it.data1 })
    }

    @Test fun `les sons sont distincts et les WAV ont une duree et un format valides`() {
        val hashes = DrumInstrument.entries.map { instrument ->
            val pcm = DrumSampleBank.samples(instrument)
            assertTrue(pcm.any { it.toInt() != 0 })
            assertEquals(instrument.durationMs.toDouble(), pcm.size * 1000.0 / DrumSampleBank.SAMPLE_RATE, 1.0)
            val wav = DrumSampleBank.wav(instrument)
            assertEquals("RIFF", String(wav, 0, 4))
            assertArrayEquals(pcm, DrumSampleBank.decode(wav))
            assertTrue(wav.size >= pcm.size * 2 + 44)
            pcm.contentHashCode()
        }
        assertEquals(5, hashes.toSet().size)
        assertTrue(DrumSampleBank.samples(DrumInstrument.OPEN_HAT).size > DrumSampleBank.samples(DrumInstrument.CLOSED_HAT).size * 4)
    }

    @Test fun `une ouverture remplace la frappe fermee sans changer sa date`() {
        val hit = DrumHit(1, DrumInstrument.CLOSED_HAT, 500)
        val open = hit.copy(instrument = DrumInstrument.OPEN_HAT)
        assertEquals(hit.id, open.id)
        assertEquals(hit.timeMs, open.note().startTimeMs)
        assertEquals(46, open.note().midiNote)
        assertEquals(1, DrumInstrument.CLOSED_HAT.lane)
        assertEquals(1, DrumInstrument.OPEN_HAT.lane)
    }

    @Test fun `la crash complete est conservee au changement de tempo meme pour les anciens projets`() {
        val oldTrack = ProjectTrack(1, "Drums", TrackKind.DRUMS, listOf(NoteEvent(49, 1000, 2200, 100)))
        val fast = oldTrack.notesAtTempo(240).single()
        assertEquals(500L, fast.startTimeMs)
        assertEquals(DrumInstrument.CRASH.durationMs, fast.durationMs)
        assertEquals(fast.endTimeMs, oldTrack.durationAtTempo(240))
        assertTrue(DrumInstrument.CRASH.durationMs > 8000)
    }

    @Test fun `la lecture mixe piano et batterie et finit apres les sons`() {
        val renderer = TempoRenderer(listOf(NoteEvent(69, 0, 500, 100)), drumNotes =
            listOf(NoteEvent(36, 0, 240, 110), NoteEvent(49, 0, 1200, 100)))
        val buffer = ShortArray((DrumInstrument.CRASH.durationMs.toInt() + 1000) * 44100 / 1000)
        renderer.render(buffer)
        assertTrue(buffer.any { it.toInt() != 0 })
        assertTrue(renderer.finished)
    }
}
