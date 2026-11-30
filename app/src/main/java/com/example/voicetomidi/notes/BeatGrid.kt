package com.example.voicetomidi.notes

import kotlin.math.ceil
import kotlin.math.floor

enum class BeatGridLevel { MEASURE, BEAT, SUBDIVISION }

data class BeatGridTick(val subdivision: Long, val timeMs: Double, val level: BeatGridLevel) {
    /** Repère mesure.temps ; le décompte avant l'origine musicale reste sans numéro. */
    val label: String? get() = if (subdivision < 0 || level == BeatGridLevel.SUBDIVISION) null else {
        val beat = subdivision / 4
        "${beat / 4 + 1}.${beat % 4 + 1}"
    }
}

/** Grille 4/4 à doubles-croches, calculée depuis l'origine sans accumuler les arrondis. */
fun beatGridTicks(startMs: Double, endMs: Double, bpm: Int, originMs: Long = 0): List<BeatGridTick> {
    require(bpm > 0)
    if (!startMs.isFinite() || !endMs.isFinite() || endMs <= startMs) return emptyList()
    val step = 60000.0 / bpm / 4
    val first = ceil((startMs - originMs) / step).toLong()
    val last = floor((endMs - originMs) / step).toLong()
    if (last < first || last - first > 20000) return emptyList()
    return (first..last).map { index ->
        BeatGridTick(index, originMs + index * step, when {
            index % 16 == 0L -> BeatGridLevel.MEASURE
            index % 4 == 0L -> BeatGridLevel.BEAT
            else -> BeatGridLevel.SUBDIVISION
        })
    }
}
