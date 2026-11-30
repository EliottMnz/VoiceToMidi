package com.example.voicetomidi.audio

import kotlin.math.*

/** Réjection continue du clic : les instants des temps restent disponibles pour les vraies percussions. */
class BeatboxClickFilter(sampleRate: Int) {
    private class Notch(frequency: Double, sampleRate: Int) {
        private val angle = 2 * PI * frequency / sampleRate
        private val alpha = sin(angle) / (2 * 8.0)
        private val b0 = 1 / (1 + alpha)
        private val b1 = -2 * cos(angle) / (1 + alpha)
        private val b2 = b0
        private val a1 = b1
        private val a2 = (1 - alpha) / (1 + alpha)
        private var x1 = 0.0; private var x2 = 0.0
        private var y1 = 0.0; private var y2 = 0.0
        fun process(x: Double): Double {
            val y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
            x2 = x1; x1 = x; y2 = y1; y1 = y
            return y
        }
    }
    private val frequency = beatboxClickFrequency(sampleRate)
    private val notches = buildList {
        // Trois étages gardent le clic sous le seuil même avec un micro d'écouteurs plus sensible.
        repeat(3) { add(Notch(frequency, sampleRate)) }
        // Les harmoniques éventuelles du haut-parleur reçoivent aussi une réjection étroite.
        for (harmonic in 2..3) if (frequency * harmonic < sampleRate * 0.48) add(Notch(frequency * harmonic, sampleRate))
    }

    /** L'état se conserve entre blocs pour ne pas créer une attaque artificielle à chaque lecture micro. */
    fun process(samples: ShortArray): ShortArray = ShortArray(samples.size) { i ->
        var value = samples[i].toDouble()
        notches.forEach { value = it.process(value) }
        value.roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
    }
}
