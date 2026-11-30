package com.example.voicetomidi.drums

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.ceil

/** Les cinq WAV fournis sont embarqués, pour le jeu direct comme pour les projets. */
object DrumSampleBank {
    const val SAMPLE_RATE = 44100
    private data class Sample(val wav: ByteArray, val pcm: ShortArray)
    private val sounds: Map<DrumInstrument, Sample> by lazy {
        DrumInstrument.entries.associateWith { instrument ->
            val name = when (instrument) {
                DrumInstrument.KICK -> "kick"
                DrumInstrument.SNARE -> "snare"
                DrumInstrument.CLOSED_HAT -> "closed_hat"
                DrumInstrument.OPEN_HAT -> "open_hat"
                DrumInstrument.CRASH -> "crash"
            }
            val wav = requireNotNull(javaClass.getResourceAsStream("/drums/$name.wav")) {
                "Son de batterie introuvable : $name"
            }.use { it.readBytes() }
            Sample(wav, decode(wav))
        }
    }

    fun samples(instrument: DrumInstrument): ShortArray = sounds.getValue(instrument).pcm
    fun wav(instrument: DrumInstrument): ByteArray = sounds.getValue(instrument).wav
    fun durationMs(instrument: DrumInstrument): Long = ceil(samples(instrument).size * 1000.0 / SAMPLE_RATE).toLong()

    /** Lit les chunks WAV au lieu de supposer que les données démarrent toujours à l'octet 44. */
    internal fun decode(wav: ByteArray): ShortArray {
        require(wav.size >= 44 && String(wav, 0, 4, Charsets.US_ASCII) == "RIFF" &&
            String(wav, 8, 4, Charsets.US_ASCII) == "WAVE") { "WAV de batterie invalide" }
        val buffer = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN)
        var offset = 12
        var validFormat = false
        var data: ShortArray? = null
        while (offset <= wav.size - 8) {
            val size = buffer.getInt(offset + 4)
            require(size >= 0 && size <= wav.size - offset - 8) { "Chunk WAV incomplet" }
            when (String(wav, offset, 4, Charsets.US_ASCII)) {
                "fmt " -> {
                    require(size >= 16 && buffer.getShort(offset + 8).toInt() == 1 &&
                        buffer.getShort(offset + 10).toInt() == 1 && buffer.getInt(offset + 12) == SAMPLE_RATE &&
                        buffer.getShort(offset + 22).toInt() == 16) { "Le WAV doit être PCM 16 bits, mono, 44,1 kHz" }
                    validFormat = true
                }
                "data" -> {
                    require(size > 0 && size % 2 == 0) { "Données PCM invalides" }
                    data = ShortArray(size / 2) { buffer.getShort(offset + 8 + it * 2) }
                }
            }
            offset += 8 + size + size % 2
        }
        require(validFormat) { "Format WAV manquant" }
        return requireNotNull(data) { "Échantillons WAV manquants" }
    }
}
