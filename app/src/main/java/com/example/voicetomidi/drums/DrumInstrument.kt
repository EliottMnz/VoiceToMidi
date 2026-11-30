package com.example.voicetomidi.drums

import com.example.voicetomidi.notes.NoteEvent
import kotlin.math.roundToLong

/** Quatre éléments de batterie ; le hi-hat possède deux articulations sur la même ligne. */
enum class DrumInstrument(val label: String, val midiNote: Int, val lane: Int) {
    KICK("Kick", 36, 3),
    SNARE("Snare", 38, 2),
    CLOSED_HAT("Hi-hat", 42, 1),
    OPEN_HAT("Hi-hat ouvert", 46, 1),
    CRASH("Crash", 49, 0);

    /** Noms demandés pour la convention GM C1=36 ; le fichier MIDI stocke ces numéros sans ambiguïté d'octave. */
    val midiName: String get() = when (this) {
        KICK -> "C1"; SNARE -> "D1"; CLOSED_HAT -> "F#1"; OPEN_HAT -> "A#1"; CRASH -> "C#2"
    }

    /** La durée suit le vrai fichier audio, notamment pour laisser résonner toute la crash. */
    val durationMs: Long get() = DrumSampleBank.durationMs(this)

    companion object {
        fun fromMidi(note: Int): DrumInstrument? = entries.firstOrNull { it.midiNote == note }
    }
}

/** Une frappe garde son identité : un maintien convertit le hi-hat fermé sans créer deux notes. */
data class DrumHit(val id: Long, val instrument: DrumInstrument, val timeMs: Long, val velocity: Int = 105) {
    fun note(): NoteEvent = NoteEvent(instrument.midiNote, timeMs, timeMs + instrument.durationMs, velocity)
}

/** Calage polyphonique : deux frappes simultanées restent simultanées, sans couper les cymbales. */
fun quantizeDrums(notes: List<NoteEvent>, bpm: Int): List<NoteEvent> {
    require(bpm in 40..300)
    val grid = 60000.0 / bpm / 4
    return notes.map { note ->
        val start = (note.startTimeMs / grid).roundToLong().let { (it * grid).roundToLong() }.coerceAtLeast(0)
        note.copy(startTimeMs = start, endTimeMs = start + note.durationMs.coerceAtLeast(1))
    }.sortedBy { it.startTimeMs }
}
