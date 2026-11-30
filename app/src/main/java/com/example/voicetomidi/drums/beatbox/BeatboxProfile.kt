package com.example.voicetomidi.drums.beatbox

import com.example.voicetomidi.drums.DrumInstrument
import org.json.JSONArray
import org.json.JSONObject

/** Les exemples vocaux sont mémorisés sous forme de descripteurs, pas d'enregistrements personnels. */
object BeatboxProfile {
    fun encode(examples: List<BeatboxExample>): String = JSONObject().put("version", 1)
        .put("examples", JSONArray(examples.map { example -> JSONObject()
            .put("instrument", example.instrument.name).put("features", JSONArray(example.features.toList())) })).toString()

    fun decode(text: String): List<BeatboxExample> {
        val root = JSONObject(text)
        if (root.optInt("version") != 1) return emptyList()
        val array = root.optJSONArray("examples") ?: return emptyList()
        return (0 until array.length()).mapNotNull { index ->
            val entry = array.getJSONObject(index)
            val instrument = DrumInstrument.entries.firstOrNull { it.name == entry.optString("instrument") } ?: return@mapNotNull null
            val values = entry.optJSONArray("features") ?: return@mapNotNull null
            if (values.length() != BeatboxFeatures.SIZE) return@mapNotNull null
            val features = DoubleArray(values.length()) { values.getDouble(it) }
            if (features.any { !it.isFinite() }) return@mapNotNull null
            BeatboxExample(instrument, features)
        }.groupBy { it.instrument }.values.flatMap { it.takeLast(24) }
    }
}
