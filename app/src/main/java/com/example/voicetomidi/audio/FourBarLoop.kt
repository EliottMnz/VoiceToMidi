package com.example.voicetomidi.audio

/** Quatre mesures en 4/4 : seize temps, exprimés comme le moteur au tempo de référence 120 BPM. */
const val FOUR_BAR_LOOP_MS = 8000.0

fun fourBarDurationMs(bpm: Int): Long {
    require(bpm > 0)
    return kotlin.math.round(16 * 60000.0 / bpm).toLong()
}

/** L'horloge audio reste continue ; seul le curseur visible revient au début de la boucle. */
fun fourBarPositionMs(positionMs: Double): Double = positionMs.coerceAtLeast(0.0) % FOUR_BAR_LOOP_MS
