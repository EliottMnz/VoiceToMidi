package com.example.voicetomidi.drums.beatbox

import com.example.voicetomidi.drums.DrumInstrument
import kotlin.math.*

data class BeatboxExample(val instrument: DrumInstrument, val features: DoubleArray)
data class BeatboxClassification(val instrument: DrumInstrument, val confidence: Double)

/** Modèle personnel à distances apprises ; repli générique quand aucun son n’a encore été appris. */
class BeatboxClassifier(personal: List<BeatboxExample> = emptyList(),
                        defaults: List<BeatboxExample> = defaultExamples) {
    // Les anciens profils restent lisibles, mais leurs exemples de crash n'entrent plus dans le modèle.
    private val personal = personal.filter { it.instrument in detectableInstruments }
    private val examples = defaults.filter { it.instrument in detectableInstruments }
    private val personalGroups = this.personal.groupBy { it.instrument }
    private val personalMetric = PersonalBeatboxMetric(this.personal)
    private val genericGroups = examples.groupBy { it.instrument }
    val confusingPairs: List<Pair<DrumInstrument, DrumInstrument>> get() = personalMetric.confusingPairs
    private val scale = DoubleArray(BeatboxFeatures.SIZE) { feature ->
        val values = examples.map { it.features[feature] }
        val mean = values.average().takeIf { it.isFinite() } ?: 0.0
        sqrt(values.sumOf { (it - mean).pow(2) } / values.size.coerceAtLeast(1)).coerceAtLeast(0.08)
    }

    fun classify(features: DoubleArray): BeatboxClassification {
        require(features.size == BeatboxFeatures.SIZE && features.all { it.isFinite() })
        if (personal.isNotEmpty()) return classifyPersonal(features)
        val ranked = examples.map { example ->
            val distance = features.indices.sumOf { ((features[it] - example.features[it]) / scale[it]).pow(2) } / features.size
            example to distance
        }.sortedBy { it.second }
        val nearest = ranked.take(5)
        if (nearest.isEmpty()) return heuristic(features)
        val votes = nearest.groupBy { it.first.instrument }.mapValues { (_, entries) -> entries.sumOf { 1 / (it.second + 0.03) } }
        val winner = votes.maxBy { it.value }
        val winnerDistance = ranked.first { it.first.instrument == winner.key }.second
        val otherDistance = ranked.firstOrNull { it.first.instrument != winner.key }?.second ?: winnerDistance
        val margin = ((otherDistance - winnerDistance) / (otherDistance + 0.03)).coerceIn(0.0, 1.0)
        val confidence = min(winner.value / votes.values.sum() * exp(-nearest.first().second * 0.12),
            0.5 + 0.5 * margin).coerceIn(0.0, 1.0)
        return BeatboxClassification(winner.key, confidence)
    }

    /** Un score par percussion : mille voix génériques ne peuvent pas voter contre dix exemples personnels. */
    private fun classifyPersonal(features: DoubleArray): BeatboxClassification {
        val scores = detectableInstruments.mapNotNull { instrument ->
            val learned = personalGroups[instrument]
            val group = learned ?: genericGroups[instrument] ?: return@mapNotNull null
            val distances = group.map { personalMetric.distance(features, it.features) }.sorted()
            val score = if (learned != null) {
                val center = personalMetric.center(group)
                (distances.first() + personalMetric.distance(features, center)) / 2
            } else {
                // Une classe non apprise reste disponible, avec un vote équilibré par classe.
                distances.take(3).average()
            }
            Triple(instrument, score, learned)
        }.sortedBy { it.second }
        if (scores.isEmpty()) return heuristic(features)
        val best = scores.first()
        val second = scores.getOrNull(1)?.second ?: best.second
        // Comparer aussi le concurrent : trois voisins identiques ne suffisent plus à annoncer une certitude.
        val margin = ((second - best.second) / (second + 0.03)).coerceIn(0.0, 1.0)
        val radius = best.third?.let { personalMetric.radius(it) } ?: 1.0
        val fit = exp(-max(0.0, best.second / max(radius, 0.05) - 2.0) * 0.18)
        val confidence = ((0.5 + 0.5 * margin) * fit).coerceIn(0.0, 1.0)
        return BeatboxClassification(best.first, confidence)
    }

    /** Mode guidé : vérifie une famille de timbres plus large, puis conserve toujours la percussion choisie. */
    fun classifyForInstrument(features: DoubleArray, instrument: DrumInstrument): BeatboxClassification? {
        require(instrument in detectableInstruments)
        require(features.size == BeatboxFeatures.SIZE && features.all { it.isFinite() })
        val learned = personalGroups[instrument]
        val group = learned ?: genericGroups[instrument] ?: return null
        val distance = group.minOf { example ->
            if (learned != null) personalMetric.distance(features, example.features)
            else features.indices.sumOf { ((features[it] - example.features[it]) / scale[it]).pow(2) } / features.size
        }
        val tolerance = if (learned != null) max(12.0, personalMetric.radius(learned) * 16) else 12.0
        if (distance > tolerance) return null
        return BeatboxClassification(instrument, exp(-distance / tolerance).coerceIn(0.0, 1.0))
    }

    private fun heuristic(f: DoubleArray): BeatboxClassification {
        val durationMs = (exp(f[26] * 4) - 1) * 50
        val low = f[29]; val high = f[30]
        val kind = when {
            low > 0.68 -> DrumInstrument.KICK
            high > 0.40 -> if (durationMs > 160) DrumInstrument.OPEN_HAT else DrumInstrument.CLOSED_HAT
            else -> DrumInstrument.SNARE
        }
        return BeatboxClassification(kind, 0.4)
    }

    companion object {
        /** La crash reste jouable au pad, mais ne participe ni à l'apprentissage ni à la détection vocale. */
        val detectableInstruments = DrumInstrument.entries.filterNot { it == DrumInstrument.CRASH }

        val defaultExamples: List<BeatboxExample> by lazy {
            BeatboxClassifier::class.java.getResourceAsStream("/beatbox/default_model.csv")?.bufferedReader()?.useLines { lines ->
                lines.filter { it.isNotBlank() && !it.startsWith("#") }.map { line ->
                    val columns = line.split(',')
                    BeatboxExample(DrumInstrument.valueOf(columns.first()), columns.drop(1).map(String::toDouble).toDoubleArray())
                }.filter { it.features.size == BeatboxFeatures.SIZE && it.features.all(Double::isFinite) }.toList()
            } ?: emptyList()
        }
    }
}
