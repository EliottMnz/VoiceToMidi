package com.example.voicetomidi.drums.beatbox

import com.example.voicetomidi.drums.DrumInstrument
import kotlin.math.*

/** Apprend les variations de la voix : les caractéristiques corrélées ne comptent pas plusieurs fois. */
internal class PersonalBeatboxMetric(examples: List<BeatboxExample>) {
    private val size = BeatboxFeatures.SIZE
    private val groups = examples.groupBy { it.instrument }
    private val scale = DoubleArray(size) { feature ->
        val mean = examples.map { it.features[feature] }.average().takeIf { it.isFinite() } ?: 0.0
        sqrt(examples.sumOf { (it.features[feature] - mean).pow(2) } / examples.size.coerceAtLeast(1)).coerceAtLeast(0.08)
    }
    private val cholesky: Array<DoubleArray>

    init {
        val enough = groups.size >= 2 && groups.values.all { it.size >= 8 }
        val covariance = Array(size) { DoubleArray(size) }
        groups.values.forEach { group ->
            val center = center(group)
            group.forEach { example ->
                val residual = DoubleArray(size) { (example.features[it] - center[it]) / scale[it] }
                for (i in 0 until size) for (j in 0..i) covariance[i][j] += residual[i] * residual[j] / examples.size
            }
        }
        // Le repli diagonal évite d'apprendre une covariance instable sur un ancien petit profil.
        for (i in 0 until size) for (j in 0..i) {
            val value = if (enough) 0.8 * covariance[i][j] + if (i == j) 0.2 else 0.0
                else if (i == j) 0.5 + 0.5 * covariance[i][i] else 0.0
            covariance[i][j] = value; covariance[j][i] = value
        }
        cholesky = Array(size) { DoubleArray(size) }
        for (i in 0 until size) for (j in 0..i) {
            val residual = covariance[i][j] - (0 until j).sumOf { cholesky[i][it] * cholesky[j][it] }
            cholesky[i][j] = if (i == j) sqrt(residual.coerceAtLeast(1e-9)) else residual / cholesky[j][j]
        }
    }

    fun center(group: List<BeatboxExample>): DoubleArray = DoubleArray(size) { feature -> group.map { it.features[feature] }.average() }

    fun distance(first: DoubleArray, second: DoubleArray): Double {
        val whitened = DoubleArray(size)
        for (i in 0 until size) {
            val residual = (first[i] - second[i]) / scale[i] - (0 until i).sumOf { cholesky[i][it] * whitened[it] }
            whitened[i] = residual / cholesky[i][i]
        }
        return whitened.sumOf { it * it } / size
    }

    fun radius(group: List<BeatboxExample>): Double {
        val center = center(group)
        return group.map { distance(it.features, center) }.sorted().let { it[it.size / 2] }.coerceAtLeast(0.05)
    }

    /** Cherche les confusions répétées en retirant à chaque fois l'exemple évalué de sa classe. */
    val confusingPairs: List<Pair<DrumInstrument, DrumInstrument>> by lazy {
        val learned = groups.filterValues { it.size >= 3 }
        val errors = mutableMapOf<Pair<DrumInstrument, DrumInstrument>, Int>()
        learned.forEach { (expected, group) -> group.forEach { example ->
            val best = learned.minByOrNull { (_, candidates) ->
                val remaining = candidates.filterNot { it === example }
                (remaining.minOf { distance(example.features, it.features) } + distance(example.features, center(remaining))) / 2
            }?.key
            if (best != null && best != expected) {
                val pair = if (expected.ordinal < best.ordinal) expected to best else best to expected
                errors[pair] = (errors[pair] ?: 0) + 1
            }
        } }
        errors.filter { (pair, count) -> count >= max(2, min(learned.getValue(pair.first).size, learned.getValue(pair.second).size) / 5) }
            .entries.sortedByDescending { it.value }.map { it.key }
    }
}
