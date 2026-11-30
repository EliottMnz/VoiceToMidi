package com.example.voicetomidi.drums.beatbox

import com.example.voicetomidi.pitch.YinPitchDetector
import com.example.voicetomidi.pipeline.VoiceToMidiPipeline
import kotlin.math.*

/** MFCC et enveloppe : YIN décrit le voisement mais ne décide pas seul du type de percussion. */
class BeatboxFeatures(val sampleRate: Int = 44100) {
    private val n = VoiceToMidiPipeline.WINDOW_SIZE
    private val hop = VoiceToMidiPipeline.HOP_SIZE
    private val hann = DoubleArray(n) { 0.5 - 0.5 * cos(2 * PI * it / (n - 1)) }
    private val real = DoubleArray(n)
    private val imaginary = DoubleArray(n)
    private val yin = YinPitchDetector(sampleRate)
    private val filters: Array<DoubleArray>

    init {
        fun mel(hz: Double) = 2595 * log10(1 + hz / 700)
        fun hz(mel: Double) = 700 * (10.0.pow(mel / 2595) - 1)
        val edges = DoubleArray(28) { hz(mel(40.0) + (mel(min(18000.0, sampleRate / 2.0)) - mel(40.0)) * it / 27) }
        filters = Array(26) { band -> DoubleArray(n / 2 + 1) { bin ->
            val f = bin.toDouble() * sampleRate / n
            max(0.0, min((f - edges[band]) / (edges[band + 1] - edges[band]),
                (edges[band + 2] - f) / (edges[band + 2] - edges[band + 1])))
        } }
    }

    /** Spectre de puissance, partagé par la détection d'attaques et les descripteurs. */
    fun spectrum(samples: ShortArray, offset: Int): DoubleArray {
        for (i in 0 until n) { real[i] = samples.getOrElse(offset + i) { 0 } / 32768.0 * hann[i]; imaginary[i] = 0.0 }
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j xor bit
            if (i < j) { val value = real[i]; real[i] = real[j]; real[j] = value }
        }
        var length = 2
        while (length <= n) {
            val angle = -2 * PI / length
            val wr = cos(angle); val wi = sin(angle)
            for (start in 0 until n step length) {
                var ur = 1.0; var ui = 0.0
                for (k in 0 until length / 2) {
                    val a = start + k; val b = a + length / 2
                    val vr = real[b] * ur - imaginary[b] * ui
                    val vi = real[b] * ui + imaginary[b] * ur
                    real[b] = real[a] - vr; imaginary[b] = imaginary[a] - vi
                    real[a] += vr; imaginary[a] += vi
                    val next = ur * wr - ui * wi
                    ui = ur * wi + ui * wr; ur = next
                }
            }
            length *= 2
        }
        return DoubleArray(n / 2 + 1) { real[it] * real[it] + imaginary[it] * imaginary[it] }
    }

    /** Deux empreintes (attaque et ensemble du son), indépendantes du volume absolu. */
    fun extract(samples: ShortArray): DoubleArray {
        require(samples.isNotEmpty())
        val spectra = mutableListOf<DoubleArray>()
        for (offset in 0 until samples.size step hop) spectra += spectrum(samples, offset)
        val mean = DoubleArray(n / 2 + 1)
        val attack = DoubleArray(mean.size)
        val first = min(spectra.size, 7)
        spectra.forEachIndexed { index, power ->
            for (i in mean.indices) { mean[i] += power[i] / spectra.size; if (index < first) attack[i] += power[i] / first }
        }
        fun mfcc(power: DoubleArray): DoubleArray {
            val bands = filters.map { weights -> weights.indices.sumOf { power[it] * weights[it] } }
            val total = bands.sum().coerceAtLeast(1e-12)
            val log = bands.map { ln((it / total).coerceAtLeast(1e-8)) }
            return DoubleArray(13) { coefficient -> log.indices.sumOf { log[it] * cos(PI * (coefficient + 1) * (it + 0.5) / log.size) } / log.size }
        }
        val total = mean.sum().coerceAtLeast(1e-12)
        val centroid = mean.indices.sumOf { it.toDouble() * sampleRate / n * mean[it] } / total
        val low = mean.indices.filter { it * sampleRate / n < 900 }.sumOf { mean[it] } / total
        val high = mean.indices.filter { it * sampleRate / n > 4000 }.sumOf { mean[it] } / total
        val flatness = exp(mean.drop(1).sumOf { ln(it.coerceAtLeast(1e-12)) } / (mean.size - 1)) / (total / mean.size)
        val zeroCrossings = samples.indices.drop(1).count { (samples[it] >= 0) != (samples[it - 1] >= 0) }.toDouble() / samples.size
        val energies = samples.asList().chunked(hop).map { frame -> frame.sumOf { it.toDouble() * it } / frame.size }
        val tail = energies.takeLast(min(4, energies.size)).average() / energies.max().coerceAtLeast(1.0)
        val pitch = yin.detectPitch(FloatArray(n) { samples.getOrElse(it) { 0 } / 32768f })
        return mfcc(mean) + mfcc(attack) + doubleArrayOf(
            ln(1 + samples.size * 1000.0 / sampleRate / 50) / 4,
            centroid / 10000, flatness.coerceIn(0.0, 1.0), low, high, zeroCrossings, tail.coerceIn(0.0, 1.0),
            if (pitch.frequencyHz in 50f..500f) pitch.confidence.toDouble() else 0.0)
    }

    companion object { const val SIZE = 34 }
}
