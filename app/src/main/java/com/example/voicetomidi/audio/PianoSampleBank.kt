package com.example.voicetomidi.audio

import com.example.voicetomidi.drums.DrumSampleBank

/** Sélection douce de Salamander Grand Piano V3 (Alexander Holm, CC BY 3.0). */
object PianoSampleBank {
    data class Sample(val rootMidi: Int, val pcm: ShortArray)
    private val roots = (21..108 step 3).toList()
    private val sounds: Map<Int, Sample> by lazy {
        roots.associateWith { root ->
            val bytes = requireNotNull(javaClass.getResourceAsStream("/piano/$root.wav")) {
                "Échantillon de piano introuvable : $root"
            }.use { it.readBytes() }
            Sample(root, DrumSampleBank.decode(bytes))
        }
    }

    /** À appeler avant de démarrer la sortie audio : aucune lecture de fichier pendant un accord. */
    fun preload() { sounds.size }

    fun sample(midiNote: Int): Sample {
        val root = roots.minBy { kotlin.math.abs(it - midiNote.coerceIn(0, 127)) }
        return sounds.getValue(root)
    }
}
