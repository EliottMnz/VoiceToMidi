package com.example.voicetomidi.audio

import com.example.voicetomidi.drums.DrumInstrument
import com.example.voicetomidi.drums.DrumSampleBank
import com.example.voicetomidi.notes.NoteEvent
import com.example.voicetomidi.notes.PitchBendEvent
import com.example.voicetomidi.project.DEFAULT_PROJECT_BPM
import com.example.voicetomidi.project.MIN_PROJECT_BPM
import com.example.voicetomidi.project.MAX_PROJECT_BPM
import kotlin.math.pow
import kotlin.math.tanh
import kotlin.math.sqrt

/**
 * Piano échantillonné polyphonique : l'horloge musicale suit le BPM, la lecture
 * des samples suit l'horloge audio. Accélérer ne transpose donc jamais les notes.
 * Les notes reçues sont exprimées au tempo de référence de 120 BPM.
 */
class TempoRenderer(notes: List<NoteEvent>, fromMs: Double = 0.0, bends: List<PitchBendEvent> = emptyList(), drumNotes: List<NoteEvent> = emptyList(), private val loopEnabled: Boolean = false) {
    private val notes = notes.filter { !loopEnabled || it.startTimeMs < FOUR_BAR_LOOP_MS }.sortedBy { it.startTimeMs }
    private val drums = drumNotes.filter { !loopEnabled || it.startTimeMs < FOUR_BAR_LOOP_MS }.sortedBy { it.startTimeMs }
    private var nextDrum = 0
    private val percussion = mutableListOf<DrumVoice>()
    private val bends = bends.sortedBy { it.timestampMs }
    private var nextBend = 0
    private var bend = 1.0
    private var nextNote = 0
    private val voices = mutableListOf<Voice>()
    private var pianoGain = 1.0
    private var targetPianoGain = 1.0
    private var gainVoiceCount = -1
    private var cycleStartMs = if (loopEnabled) kotlin.math.floor(fromMs / FOUR_BAR_LOOP_MS) * FOUR_BAR_LOOP_MS else 0.0
    var positionMs: Double = fromMs
        private set
    val durationMs: Double = maxOf(notes.maxOfOrNull { it.endTimeMs } ?: 0L, drumNotes.maxOfOrNull { it.endTimeMs } ?: 0L).toDouble()
    @Volatile var bpm: Int = DEFAULT_PROJECT_BPM
    val finished: Boolean get() = !loopEnabled && nextNote == notes.size && voices.isEmpty() && nextDrum == drums.size && percussion.isEmpty()

    init {
        val phase = positionMs - cycleStartMs
        while (nextDrum < drums.size && drums[nextDrum].startTimeMs < phase) nextDrum++
        // Un seek au milieu d'une note la rejoue, sans rejouer toutes les attaques précédentes.
        while (nextNote < this.notes.size && this.notes[nextNote].startTimeMs < phase) {
            val note = this.notes[nextNote++]
            if (note.endTimeMs > phase) voices += voice(note)
        }
    }

    private fun voice(note: NoteEvent): Voice = Voice(note, cycleStartMs +
        if (loopEnabled) minOf(note.endTimeMs.toDouble(), FOUR_BAR_LOOP_MS) else note.endTimeMs.toDouble())

    /** Produit un bloc PCM mono. Le tempo est lu une fois par bloc (256 échantillons). */
    fun render(output: ShortArray) {
        val step = 1000.0 / SAMPLE_RATE * bpm.coerceIn(MIN_PROJECT_BPM, MAX_PROJECT_BPM) / DEFAULT_PROJECT_BPM
        for (i in output.indices) {
            if (loopEnabled && positionMs - cycleStartMs >= FOUR_BAR_LOOP_MS) {
                // Aucun arrêt d'AudioTrack : on conserve le dépassement fractionnaire et les résonances.
                cycleStartMs += FOUR_BAR_LOOP_MS
                nextNote = 0; nextDrum = 0; nextBend = 0; bend = 1.0
            }
            val phase = positionMs - cycleStartMs
            while (nextNote < notes.size && notes[nextNote].startTimeMs <= phase) {
                voices += voice(notes[nextNote++])
            }
            while (nextBend < bends.size && bends[nextBend].timestampMs <= phase) {
                bend = 2.0.pow(((bends[nextBend++].value - 8192) / 8192.0 * 2) / 12)
            }
            while (nextDrum < drums.size && drums[nextDrum].startTimeMs <= phase) {
                val note = drums[nextDrum++]
                val instrument = DrumInstrument.fromMidi(note.midiNote)
                if (instrument != null) {
                    if (instrument.lane == 1) percussion.removeAll { it.instrument.lane == 1 }
                    percussion += DrumVoice(instrument, note.velocity)
                }
            }
            var sample = 0.0
            var index = 0
            // Pas d'itérateur alloué à chaque échantillon : les accords ne doivent pas déclencher le GC.
            while (index < percussion.size) {
                val voice = percussion[index]
                sample += voice.sample()
                if (voice.done) percussion.removeAt(index) else index++
            }
            if (voices.size != gainVoiceCount) {
                gainVoiceCount = voices.size
                targetPianoGain = 1.0 / sqrt(maxOf(1, gainVoiceCount).toDouble())
            }
            pianoGain += (targetPianoGain - pianoGain) * 0.0015
            var piano = 0.0
            index = 0
            while (index < voices.size) {
                val voice = voices[index]
                piano += voice.sample(positionMs, bend)
                if (voice.done) voices.removeAt(index) else index++
            }
            output[i] = (tanh((sample + piano * pianoGain) * 0.22) * Short.MAX_VALUE).toInt().toShort()
            positionMs += step
        }
    }

    private class DrumVoice(val instrument: DrumInstrument, private val velocity: Int) {
        private val samples = DrumSampleBank.samples(instrument)
        private var index = 0
        val done: Boolean get() = index >= samples.size
        fun sample(): Double = samples[index++].toDouble() / Short.MAX_VALUE * 2.8 * velocity / 127.0
    }

    private class Voice(private val note: NoteEvent, private val endPositionMs: Double) {
        private val source = PianoSampleBank.sample(note.midiNote)
        private val pcm = source.pcm
        private val increment = 2.0.pow((note.midiNote - source.rootMidi) / 12.0)
        private val gain = 5.0 * note.velocity.coerceIn(0, 127) / 127.0
        private var position = 0.0
        private var release = -1
        val done: Boolean get() = release >= RELEASE_SAMPLES

        fun sample(positionMs: Double, bend: Double): Double {
            if (positionMs >= endPositionMs && release < 0) release = 0
            val envelope = if (release >= 0) {
                val remaining = (1.0 - release++.toDouble() / RELEASE_SAMPLES).coerceAtLeast(0.0)
                remaining * remaining
            } else 1.0
            val index = position.toInt()
            val sample = if (index < pcm.size - 1) {
                val fraction = position - index
                (pcm[index] + (pcm[index + 1] - pcm[index]) * fraction) / Short.MAX_VALUE
            } else 0.0
            position += increment * bend
            return sample * gain * envelope
        }
    }

    companion object {
        const val SAMPLE_RATE = 44100
        private const val RELEASE_SAMPLES = 7056 // 160 ms de sortie douce, indépendante du BPM.
    }
}
