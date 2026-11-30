package com.example.voicetomidi.drums.beatbox

import com.example.voicetomidi.drums.DrumInstrument
import com.example.voicetomidi.notes.MIN_VOICE_RMS
import com.example.voicetomidi.pipeline.VoiceToMidiPipeline
import kotlin.math.*

/** Une percussion détectée, avec sa date audio (pas la date de fin du calcul). */
data class BeatboxDetection(val instrument: DrumInstrument, val startMs: Long, val confidence: Double,
                            val velocity: Int, val features: DoubleArray)
data class BeatboxSegment(val startSample: Int, val endSample: Int, val features: DoubleArray, val peakRms: Double)

/** Deux passes, comme Mélodie : attaques/volume, puis timbre et durée sur chaque son complet. */
class BeatboxAnalyzer(private val sampleRate: Int = 44100, private val minimumRms: Double = MIN_VOICE_RMS.toDouble()) {
    init { require(minimumRms > 0.0 && minimumRms <= 1.0) }

    companion object {
        /** Seuil adapté aux micros d'écouteurs ; le bruit de fond peut toujours le relever automatiquement. */
        const val CLOSE_MIC_RMS = 0.008
    }
    private val dsp = BeatboxFeatures(sampleRate)
    private val hop = VoiceToMidiPipeline.HOP_SIZE

    fun segments(samples: ShortArray): List<BeatboxSegment> {
        if (samples.size < hop) return emptyList()
        val count = (samples.size + hop - 1) / hop
        val energy = DoubleArray(count) { frame ->
            val start = frame * hop; val end = min(start + hop, samples.size)
            sqrt((start until end).sumOf { val value = samples[it] / 32768.0; value * value } / (end - start))
        }
        val sorted = energy.sorted()
        val loud = sorted[(sorted.size * 0.9).toInt().coerceAtMost(sorted.lastIndex)]
        if (energy.max() < max(MIN_VOICE_RMS * 1.5, minimumRms * 1.25)) return emptyList()
        // Le percentile bas estime le bruit ; sa borne évite de traiter un son continu comme du bruit.
        val noise = sorted[(sorted.size * 0.15).toInt()]
        val gate = max(MIN_VOICE_RMS.toDouble(), if (noise > loud * 0.45) noise * 2.5 else min(noise * 3.0, loud * 0.22))
        // L'ouverture exige un niveau élevé, la fermeture reste plus basse pour garder la fin du son.
        val triggerGate = max(minimumRms, gate)
        val flux = DoubleArray(count)
        var previous = DoubleArray(1025)
        for (i in 0 until count) {
            val power = dsp.spectrum(samples, max(0, i * hop - 1536))
            val magnitude = DoubleArray(power.size) { sqrt(power[it]) }
            flux[i] = magnitude.indices.sumOf { max(0.0, magnitude[it] - previous[it]) }
            previous = magnitude
        }
        val positiveFlux = flux.filter { it > 0 }.sorted()
        val fluxFloor = positiveFlux.getOrElse(positiveFlux.size / 2) { 0.0 }
        val candidates = mutableListOf<Int>()
        var last = -1000
        var lastPeak = 0.0
        var valley = Double.POSITIVE_INFINITY
        var quietFrames = 0
        var hadSilence = false
        for (i in energy.indices) {
            if (last >= 0 && i > last + 2) {
                val level = energy[i - 1]
                valley = min(valley, level)
                quietFrames = if (level < gate) quietFrames + 1 else 0
                hadSilence = hadSilence || quietFrames >= 3
            }
            if (energy[i] < triggerGate) continue
            val before = energy.getOrElse(i - 1) { 0.0 }
            val rising = before < triggerGate || energy[i] > before * 1.65
            val peak = flux[i] >= flux.getOrElse(i - 1) { 0.0 } && flux[i] >= flux.getOrElse(i + 1) { 0.0 }
            val spectralAttack = peak && flux[i] > max(fluxFloor * 2.5, 0.12) && energy[i] > before * 1.12
            val gapMs = (i - last) * hop * 1000L / sampleRate
            if ((rising || spectralAttack) && gapMs >= 60) {
                val attackPeak = (i until min(i + 3, count)).maxOf { energy[it] }
                if (attackPeak < triggerGate * 1.25) continue
                if (last >= 0) {
                    // Un « psh » de snare peut remonter plusieurs fois : il faut une vraie séparation
                    // ou une nouvelle attaque nette, pas simplement une fluctuation de sa queue.
                    val freshAttack = attackPeak >= lastPeak * 0.55 && valley < min(lastPeak, attackPeak) * 0.4
                    if (!hadSilence && !freshAttack) continue
                }
                candidates += i; last = i; lastPeak = attackPeak
                valley = Double.POSITIVE_INFINITY; quietFrames = 0; hadSilence = false
            }
        }
        return candidates.mapIndexedNotNull { index, frame ->
            val next = candidates.getOrElse(index + 1) { count }
            val start = (frame * hop - (0.008 * sampleRate).toInt()).coerceAtLeast(0)
            val maxEnd = min(next * hop, min(samples.size, start + sampleRate))
            if (maxEnd - start < sampleRate / 100) return@mapIndexedNotNull null
            // Arrêt après 35 ms de silence : une cymbale ne crée pas une suite de faux taps.
            var quiet = 0; var end = maxEnd
            for (f in frame until min(next, count)) {
                if (f * hop >= maxEnd) break
                if (energy[f] < gate * 0.65) quiet++ else quiet = 0
                if (quiet >= 3) { end = ((f - quiet + 1) * hop).coerceAtLeast(start + sampleRate / 100); break }
            }
            if (end <= start) return@mapIndexedNotNull null
            val endFrame = ((end + hop - 1) / hop).coerceAtMost(count)
            val peakRms = energy.slice(frame until endFrame).maxOrNull() ?: 0.0
            if (peakRms < triggerGate * 1.25) return@mapIndexedNotNull null
            BeatboxSegment(start, end, dsp.extract(samples.copyOfRange(start, end)), peakRms)
        }
    }

    fun analyze(samples: ShortArray, classifier: BeatboxClassifier, instrument: DrumInstrument? = null): List<BeatboxDetection> {
        val segments = segments(samples)
        val peak = segments.maxOfOrNull { it.peakRms } ?: return emptyList()
        return segments.mapNotNull { segment ->
            val classification = if (instrument == null) classifier.classify(segment.features)
                else classifier.classifyForInstrument(segment.features, instrument) ?: return@mapNotNull null
            BeatboxDetection(classification.instrument, segment.startSample * 1000L / sampleRate,
                classification.confidence, (45 + 75 * sqrt(segment.peakRms / peak)).roundToInt().coerceIn(1, 127), segment.features)
        }
    }
}
