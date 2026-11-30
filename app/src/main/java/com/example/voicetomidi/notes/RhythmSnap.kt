package com.example.voicetomidi.notes

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToLong

/** Calage à la double-croche : la proximité domine, les temps forts départagent les hésitations. */
fun snapToBeatGrid(timeMs: Long, bpm: Int, originMs: Long = 0): Long {
    require(bpm > 0)
    val step = 60000.0 / bpm / 4
    val position = (timeMs - originMs) / step
    val lower = floor(position).toLong()
    fun score(index: Long): Double {
        val penalty = when {
            index % 4 == 0L -> 0.0
            index % 2 == 0L -> 0.04
            else -> 0.08
        }
        return abs(position - index) + penalty
    }
    val index = if (score(lower) <= score(lower + 1)) lower else lower + 1
    return originMs + (index * step).roundToLong()
}

/** Conserve l'ordre et les identités ; deux attaques ramenées au même temps ne sont jamais supprimées. */
fun snapMelodyToBeatGrid(notes: List<NoteEvent>, bpm: Int, originMs: Long = 0): List<NoteEvent> {
    val step = 60000.0 / bpm / 4
    val snapped = notes.map { note ->
        val start = snapToBeatGrid(note.startTimeMs, bpm, originMs).coerceAtLeast(originMs)
        val minimumEnd = snapToBeatGrid(start + step.roundToLong(), bpm, originMs)
        note.copy(startTimeMs = start,
            endTimeMs = snapToBeatGrid(note.endTimeMs, bpm, originMs).coerceAtLeast(minimumEnd))
    }
    // Une fin ne déborde pas sur l'attaque suivante ; les vrais unissons restent possibles.
    val nextStart = snapped.map { it.startTimeMs }.distinct().sorted()
        .zipWithNext().toMap()
    return snapped.map { note ->
        val next = nextStart[note.startTimeMs]
        if (next != null && note.endTimeMs > next) note.copy(endTimeMs = next) else note
    }
}
