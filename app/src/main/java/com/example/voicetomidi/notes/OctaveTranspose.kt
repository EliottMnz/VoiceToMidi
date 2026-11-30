package com.example.voicetomidi.notes

/** Refuse une transposition entière si une note sortirait du MIDI, sans écraser ses intervalles. */
fun canTransposeOctaves(notes: List<NoteEvent>, octaves: Int): Boolean =
    notes.isNotEmpty() && notes.all { it.midiNote + 12L * octaves in 0L..127L }

/** Une octave vaut douze demi-tons ; les dates et la vélocité restent intactes. */
fun transposeOctaves(notes: List<NoteEvent>, octaves: Int): List<NoteEvent> =
    if (!canTransposeOctaves(notes, octaves)) notes
    else notes.map { it.copy(midiNote = it.midiNote + 12 * octaves) }
