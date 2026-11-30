package com.example.voicetomidi.ui

import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import com.example.voicetomidi.audio.PianoSampleBank
import com.example.voicetomidi.audio.TempoPlayer
import com.example.voicetomidi.audio.TempoRenderer
import com.example.voicetomidi.notes.NoteEvent
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class PianoPlaybackTest {
    @Test fun lesAccordsSeJouentEnFluxAvecUnTempoVariable() {
        val chords = listOf(48, 60, 64, 67, 71, 74).map { NoteEvent(it, 0, 2000, 110) }
        val player = TempoPlayer(chords, 0.0, 120)
        try {
            player.start()
            val deadline = SystemClock.uptimeMillis() + 5000
            while (player.positionMs() < 200 && player.failure == null) {
                check(SystemClock.uptimeMillis() < deadline) { "Le piano ne démarre pas" }
                Thread.sleep(10)
            }
            assertNull(player.failure)
            player.setTempo(240)
            val before = player.positionMs()
            Thread.sleep(100)
            assertTrue(player.positionMs() > before)
            assertNull(player.failure)
        } finally { player.stop() }

        // Budget CPU du mélangeur, préchargement exclu ; pas une mesure de la tablette réelle.
        PianoSampleBank.preload()
        val renderer = TempoRenderer(chords)
        val buffer = ShortArray(256)
        val started = SystemClock.elapsedRealtimeNanos()
        repeat(256) { renderer.render(buffer) }
        val millis = (SystemClock.elapsedRealtimeNanos() - started) / 1e6
        val duration = 256 * 256 * 1000.0 / 44100
        assertTrue("Rendu trop lent : $millis ms pour $duration ms audio", millis < duration)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        File(context.cacheDir, "piano-performance.txt").writeText("6 voix : $millis ms CPU pour $duration ms audio")
    }
}
