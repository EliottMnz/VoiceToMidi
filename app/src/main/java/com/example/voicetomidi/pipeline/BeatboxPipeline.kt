package com.example.voicetomidi.pipeline

import com.example.voicetomidi.audio.BeatboxClickFilter
import com.example.voicetomidi.audio.AudioSource
import com.example.voicetomidi.audio.toAnalysisWindows
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.map
import kotlin.math.sqrt

/** Capture et fenêtrage identiques à Mélodie ; l'analyse des percussions se fait ensuite sur la prise complète. */
class BeatboxPipeline(private val source: AudioSource) {
    private val clickFilter = BeatboxClickFilter(source.sampleRate)
    private val chunks = mutableListOf<ShortArray>()
    private var count = 0
    @Volatile private var stopped = false
    data class Level(val timeMs: Long, val rms: Float)

    fun run(): Flow<Level> = flow {
        if (stopped) return@flow
        var frame = 0L
        source.captureAudio().map { clickFilter.process(it) }.onEach { chunk ->
            if (stopped) source.stop()
            val remaining = source.sampleRate * MAX_SECONDS - count
            if (remaining > 0) { val kept = chunk.copyOf(minOf(chunk.size, remaining)); chunks += kept; count += kept.size }
            if (count >= source.sampleRate * MAX_SECONDS) source.stop()
        }.toAnalysisWindows(VoiceToMidiPipeline.WINDOW_SIZE, VoiceToMidiPipeline.HOP_SIZE).collect { window ->
            val rms = sqrt(window.sumOf { it.toDouble() * it } / window.size).toFloat()
            emit(Level(frame++ * VoiceToMidiPipeline.HOP_SIZE * 1000 / source.sampleRate, rms))
        }
    }.flowOn(Dispatchers.IO)

    fun samples(): ShortArray {
        val samples = ShortArray(count)
        var offset = 0
        chunks.forEach { it.copyInto(samples, offset); offset += it.size }
        return samples
    }
    fun stop() { stopped = true; source.stop() }
    companion object { const val MAX_SECONDS = 180 }
}
