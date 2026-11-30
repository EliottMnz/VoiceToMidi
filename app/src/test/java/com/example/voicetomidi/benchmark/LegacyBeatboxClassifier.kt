package com.example.voicetomidi.benchmark

import com.example.voicetomidi.drums.beatbox.*



import com.example.voicetomidi.drums.DrumInstrument

import kotlin.math.*







/** Référence figée du 30 novembre : permet de mesurer les régressions du nouveau classement sur le même corpus. */

class LegacyBeatboxClassifier(private val personal: List<BeatboxExample> = emptyList(),

                        defaults: List<BeatboxExample> = defaultExamples) {

    private val complete = DrumInstrument.entries.all { instrument -> personal.count { it.instrument == instrument } >= 2 }

    private val examples = if (complete) personal else defaults + personal

    private val scale = DoubleArray(BeatboxFeatures.SIZE) { feature ->

        val values = examples.map { it.features[feature] }

        val mean = values.average().takeIf { it.isFinite() } ?: 0.0

        sqrt(values.sumOf { (it - mean).pow(2) } / values.size.coerceAtLeast(1)).coerceAtLeast(0.08)

    }



    fun classify(features: DoubleArray): BeatboxClassification {

        require(features.size == BeatboxFeatures.SIZE && features.all { it.isFinite() })

        val nearest = examples.map { example ->

            val distance = features.indices.sumOf { ((features[it] - example.features[it]) / scale[it]).pow(2) } / features.size

            example to distance * if (!complete && personal.any { it === example }) 0.55 else 1.0

        }.sortedBy { it.second }.take(if (complete) 3 else 5)

        if (nearest.isEmpty()) return heuristic(features)

        val votes = nearest.groupBy { it.first.instrument }.mapValues { (_, entries) -> entries.sumOf { 1 / (it.second + 0.03) } }

        val winner = votes.maxBy { it.value }

        val confidence = (winner.value / votes.values.sum() * exp(-nearest.first().second * 0.12)).coerceIn(0.0, 1.0)

        // Le corpus générique n'annote pas de crash vocale : seule une hypothèse prudente est proposée.

        val fallback = heuristic(features)

        if (!complete && personal.none { it.instrument == DrumInstrument.CRASH } && fallback.instrument == DrumInstrument.CRASH && winner.key != DrumInstrument.KICK) return fallback

        return BeatboxClassification(winner.key, confidence)

    }



    private fun heuristic(f: DoubleArray): BeatboxClassification {

        val durationMs = (exp(f[26] * 4) - 1) * 50

        val low = f[29]; val high = f[30]

        val kind = when {

            low > 0.68 -> DrumInstrument.KICK

            durationMs > 300 && high in 0.12..0.65 && low > 0.04 -> DrumInstrument.CRASH

            high > 0.40 -> if (durationMs > 160) DrumInstrument.OPEN_HAT else DrumInstrument.CLOSED_HAT

            else -> DrumInstrument.SNARE

        }

        return BeatboxClassification(kind, 0.4)

    }



    companion object {

        val defaultExamples: List<BeatboxExample> by lazy {

            LegacyBeatboxClassifier::class.java.getResourceAsStream("/beatbox/default_model.csv")?.bufferedReader()?.useLines { lines ->

                lines.filter { it.isNotBlank() && !it.startsWith("#") }.map { line ->

                    val columns = line.split(',')

                    BeatboxExample(DrumInstrument.valueOf(columns.first()), columns.drop(1).map(String::toDouble).toDoubleArray())

                }.filter { it.features.size == BeatboxFeatures.SIZE && it.features.all(Double::isFinite) }.toList()

            } ?: emptyList()

        }

    }

}

