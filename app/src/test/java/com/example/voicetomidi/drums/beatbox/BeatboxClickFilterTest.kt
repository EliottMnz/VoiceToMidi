package com.example.voicetomidi.drums.beatbox

import com.example.voicetomidi.audio.BeatboxClickFilter
import com.example.voicetomidi.audio.beatboxMetronomeClick
import kotlin.math.*
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

/** Le clic est retiré par sa fréquence ; aucun trou temporel n'est créé sur les temps. */
class BeatboxClickFilterTest {
    private val rate = 44100
    private fun add(data: ShortArray, sound: FloatArray, offset: Int, gain: Double = 1.0) {
        sound.forEachIndexed { i, value ->
            if (offset + i in data.indices) data[offset + i] = (data[offset + i] + value * gain * 32767)
                .roundToInt().coerceIn(-32768, 32767).toShort()
        }
    }
    private fun clicks(): ShortArray = ShortArray(rate * 3).also { data ->
        repeat(5) { beat ->
            val at = rate / 4 + beat * rate / 2
            add(data, beatboxMetronomeClick(rate, 0.85f), at)
            add(data, beatboxMetronomeClick(rate, 0.85f), at + 1764, 0.35)
        }
    }
    @Test fun `les clics forts avec echo ne creent aucune percussion`() {
        val pcm = clicks()
        val analyzer = BeatboxAnalyzer(minimumRms = BeatboxAnalyzer.CLOSE_MIC_RMS)
        assertTrue(analyzer.segments(pcm).isNotEmpty())
        assertTrue(analyzer.segments(BeatboxClickFilter(rate).process(pcm)).isEmpty())
    }
    @Test fun `les vraies percussions jouees sur les clics restent presentes`() {
        val pcm = clicks()
        val random = Random(7)
        val times = listOf(250, 750, 1250, 1750)
        times.forEachIndexed { kind, ms ->
            val sound = FloatArray(5000) { i ->
                val envelope = exp(-i / 1100.0) * 0.55
                val value = when (kind) {
                    0 -> sin(2 * PI * 120 * i / rate)
                    1 -> random.nextDouble() * 2 - 1
                    2 -> sin(2 * PI * 5200 * i / rate)
                    else -> sin(2 * PI * 7500 * i / rate)
                }
                (value * envelope).toFloat()
            }
            add(pcm, sound, ms * rate / 1000)
        }
        val events = BeatboxAnalyzer(minimumRms = BeatboxAnalyzer.CLOSE_MIC_RMS).segments(BeatboxClickFilter(rate).process(pcm))
        assertEquals(4, events.size)
        events.zip(times).forEach { (event, ms) -> assertEquals(ms.toDouble(), event.startSample * 1000.0 / rate, 25.0) }
    }
    @Test fun `la rejection supporte un petit decalage de frequence du haut parleur`() {
        val data = ShortArray(rate)
        for (frequency in listOf(5960.0, 6040.0)) {
            val size = (rate * .030).toInt()
            val tone = FloatArray(size) { i ->
                (sin(2 * PI * frequency * i / rate) * sin(PI * i / (size - 1)).pow(2) * 0.8).toFloat()
            }
            add(data, tone, if (frequency < 6000) rate / 4 else rate / 2)
        }
        assertTrue(BeatboxAnalyzer(minimumRms = BeatboxAnalyzer.CLOSE_MIC_RMS)
            .segments(BeatboxClickFilter(rate).process(data)).isEmpty())
    }
    @Test fun `la rejection reste continue entre les blocs du micro`() {
        val pcm = clicks()
        val expected = BeatboxClickFilter(rate).process(pcm)
        val filter = BeatboxClickFilter(rate)
        val actual = ShortArray(pcm.size)
        for (offset in pcm.indices step 257) filter.process(pcm.copyOfRange(offset, min(offset + 257, pcm.size))).copyInto(actual, offset)
        assertArrayEquals(expected, actual)
    }
}
