package com.example.voicetomidi.audio

import android.media.AudioAttributes
import android.media.SoundPool
import com.example.voicetomidi.drums.DrumInstrument
import com.example.voicetomidi.drums.DrumSampleBank
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** SoundPool garde les frappes en mémoire pour jouer plusieurs éléments sans préparer un lecteur à chaque tap. */
class DrumSoundPlayer {
    private val pool = SoundPool.Builder().setMaxStreams(16).setAudioAttributes(
        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build()
    private val ids = ConcurrentHashMap<DrumInstrument, Int>()
    private val loaded = ConcurrentHashMap.newKeySet<Int>()
    private val streams = mutableListOf<Int>()
    private var hatStream = 0
    private var released = false
    val ready: Boolean get() = loaded.size == DrumInstrument.entries.size
    @Volatile var failed = false
        private set

    init {
        pool.setOnLoadCompleteListener { _, id, status ->
            if (status == 0) loaded.add(id) else failed = true
        }
    }

    /** À appeler hors du fil de l'interface ; les WAV embarqués sont mis en cache. */
    fun load(directory: File) {
        directory.mkdirs()
        DrumInstrument.entries.forEach { instrument ->
            val wav = DrumSampleBank.wav(instrument)
            // Le hash empêche de réutiliser les anciens sons synthétiques après une mise à jour.
            val version = wav.contentHashCode().toUInt().toString(16)
            val file = File(directory, "drum_sample_${instrument.midiNote}_$version.wav")
            if (!file.exists() || file.length() != wav.size.toLong()) file.writeBytes(wav)
            ids[instrument] = pool.load(file.path, 1)
        }
    }

    fun play(instrument: DrumInstrument) {
        if (released) return
        val id = ids[instrument]?.takeIf { loaded.contains(it) } ?: return
        if (instrument == DrumInstrument.CLOSED_HAT || instrument == DrumInstrument.OPEN_HAT) pool.stop(hatStream)
        val stream = pool.play(id, 1f, 1f, 1, 0, 1f)
        if (instrument.lane == 1) hatStream = stream
        streams += stream
        if (streams.size > 32) streams.removeAt(0)
    }

    fun stop() {
        if (!released) streams.forEach { pool.stop(it) }
        streams.clear()
    }

    fun release() {
        stop()
        released = true
        pool.release()
    }
}
