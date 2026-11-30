package com.example.voicetomidi.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.example.voicetomidi.audio.AudioSource
import com.example.voicetomidi.audio.DecodedAudio
import com.example.voicetomidi.drums.DrumInstrument
import com.example.voicetomidi.drums.beatbox.BeatboxProfile
import com.example.voicetomidi.drums.beatbox.BeatboxClassifier
import com.example.voicetomidi.ui.theme.VoiceToMidiTheme
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import java.io.File
import kotlin.math.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** Le PCM contrôlé vérifie le parcours complet ; il ne mesure pas la qualité sur une vraie voix. */
class BeatboxUiTest {
    @get:Rule val compose = createComposeRule()
    private fun sound(kind: DrumInstrument): ShortArray {
        val frequency = listOf(120, 1100, 5200, 7500, 2500)[kind.ordinal]
        val duration = listOf(0.13, 0.16, 0.065, 0.32, 0.48)[kind.ordinal]
        return ShortArray((duration * 44100).toInt()) { i ->
            val t = i / 44100.0
            (sin(2 * PI * frequency * t) * exp(-t * 8 / duration) * 22000).toInt().toShort()
        }
    }
    private fun sequence(kinds: List<DrumInstrument>): ShortArray =
        kinds.fold(ShortArray(11025)) { data, kind -> data + sound(kind) + ShortArray(11025) }
    private class Source(private val data: ShortArray) : AudioSource {
        override val sampleRate = 44100
        @Volatile private var running = true
        override fun captureAudio(): Flow<ShortArray> = flow {
            for (offset in data.indices step 1024) {
                if (!running) break
                emit(data.copyOfRange(offset, minOf(offset + 1024, data.size)))
            }
        }
        override fun stop() { running = false }
    }

    @Test fun apprendreQuatreSonsImporterEtExporterLeBeatbox() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val folder = File(context.cacheDir, "beatbox-test-${System.nanoTime()}").apply { mkdirs() }
        val projects = ProjectsViewModel().apply { attach(folder, folder) }
        val drums = DrumsViewModel().apply { attachProfile(folder) }
        compose.setContent { VoiceToMidiTheme { Surface(Modifier.fillMaxSize()) {
            DrumsScreen(projects, null, {}, {}, viewModel = drums)
        } } }
        compose.waitUntil(10000) { drums.uiState.value.ready }
        compose.onNodeWithText("Beatbox").performClick()
        compose.onNodeWithText("Mes sons").performClick()
        compose.onNode(hasText("Kick") and hasClickAction()).performClick()
        compose.onNodeWithText("Enregistrer dix sons").assertExists()
        compose.onNodeWithText("Écouter le modèle").assertExists()
        compose.onNodeWithText("Fermer").performScrollTo().performClick()
        compose.mainClock.autoAdvance = false
        try {
            BeatboxClassifier.detectableInstruments.forEach { instrument ->
                compose.runOnIdle { drums.startBeatbox(instrument, Source(sequence(List(10) { instrument }))) }
                compose.waitUntil(15000) { !drums.uiState.value.recording && !drums.uiState.value.analyzing }
                compose.runOnIdle { assertNull(drums.uiState.value.error); assertTrue((drums.uiState.value.learned[instrument] ?: 0) >= 10) }
            }
            val otherProfile = BeatboxProfile.decode(File(folder, "beatbox_profile.json").readText())
                .filter { it.instrument != DrumInstrument.KICK }.map { it.features.toList() }
            val newKick = sequence(List(10) { DrumInstrument.KICK }).map { (it / 2).toShort() }.toShortArray()
            compose.runOnIdle { drums.startBeatbox(DrumInstrument.KICK, Source(newKick)) }
            compose.waitUntil(15000) { !drums.uiState.value.recording && !drums.uiState.value.analyzing }
            compose.runOnIdle {
                assertNull(drums.uiState.value.error)
                assertEquals(10, drums.uiState.value.learned[DrumInstrument.KICK])
                assertEquals(otherProfile, BeatboxProfile.decode(File(folder, "beatbox_profile.json").readText())
                    .filter { it.instrument != DrumInstrument.KICK }.map { it.features.toList() })
            }
            val savedKick = File(folder, "beatbox_KICK.wav").readBytes()
            compose.runOnIdle { drums.startBeatbox(DrumInstrument.KICK, Source(sequence(List(3) { DrumInstrument.KICK }))) }
            compose.waitUntil(15000) { !drums.uiState.value.recording && !drums.uiState.value.analyzing }
            compose.runOnIdle {
                assertEquals(10, drums.uiState.value.learned[DrumInstrument.KICK])
                assertArrayEquals(savedKick, File(folder, "beatbox_KICK.wav").readBytes())
            }
            compose.runOnIdle {
                assertTrue(drums.uiState.value.hits.isEmpty())
                assertEquals(BeatboxClassifier.detectableInstruments.toSet(), drums.uiState.value.recordedLearning)
                drums.listenLearning(DrumInstrument.KICK)
                assertEquals(DrumInstrument.KICK, drums.uiState.value.listeningLearning)
                drums.stopLearningPlayback()
                val restored = DrumsViewModel().apply { attachProfile(folder) }
                assertEquals(BeatboxClassifier.detectableInstruments.toSet(), restored.uiState.value.recordedLearning)
                val stored = BeatboxProfile.decode(File(folder, "beatbox_profile.json").readText())
                assertEquals(BeatboxClassifier.detectableInstruments.toSet(), stored.map { it.instrument }.toSet())
                drums.importBeatbox { DecodedAudio(sequence(BeatboxClassifier.detectableInstruments), 44100) }
            }
            compose.waitUntil(15000) { !drums.uiState.value.analyzing }
            compose.runOnIdle {
                assertNull(drums.uiState.value.error)
                assertEquals(listOf(36, 38, 42, 46), drums.notes().map { it.midiNote })
                assertTrue(drums.uiState.value.quantized)
                // La prise contrôlée est volontairement irrégulière : la sortie seule doit tomber sur la grille.
                assertTrue(drums.uiState.value.hits.any { hit ->
                    val grid = 60000.0 / drums.uiState.value.bpm / 4
                    abs(hit.timeMs / grid - round(hit.timeMs / grid)) > 0.05
                })
                for (bpm in listOf(119, 60, 173)) {
                    drums.setBpm(bpm)
                    val grid = 60000.0 / bpm / 4
                    drums.notes().forEach { note ->
                        assertEquals(round(note.startTimeMs / grid) * grid, note.startTimeMs.toDouble(), 0.51)
                        assertEquals(DrumInstrument.fromMidi(note.midiNote)!!.durationMs, note.durationMs)
                    }
                    assertTrue(drums.buildMidi().size > 50)
                }
                drums.setBpm(119)
                val first = drums.uiState.value.hits.first()
                drums.correctHit(first.id, DrumInstrument.SNARE)
                assertEquals(38, drums.notes().first().midiNote)
                drums.togglePlayback()
            }
            compose.waitUntil(5000) { drums.uiState.value.playing && drums.uiState.value.positionMs > 100 }
        } finally {
            compose.runOnIdle { drums.suspendAudio(); assertFalse(drums.uiState.value.microphone) }
        }
    }
}
