package com.example.voicetomidi.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.example.voicetomidi.drums.DrumInstrument
import com.example.voicetomidi.drums.DrumSampleBank
import com.example.voicetomidi.project.TrackKind
import com.example.voicetomidi.ui.theme.VoiceToMidiTheme
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class DrumsUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun jouerMaintenirEcouterEtEnvoyerAuProjet() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val folder = File(context.cacheDir, "drums-test-${System.nanoTime()}").apply { mkdirs() }
        val projects = ProjectsViewModel().apply { attach(folder, folder) }
        val drums = DrumsViewModel()
        compose.setContent { VoiceToMidiTheme { Surface(Modifier.fillMaxSize()) {
            DrumsScreen(projects, null, {}, {}, viewModel = drums)
        } } }
        compose.waitUntil(10000) { drums.uiState.value.ready || drums.uiState.value.error != null }
        compose.runOnIdle {
            assertTrue(drums.uiState.value.error, drums.uiState.value.ready)
            assertTrue(DrumSampleBank.samples(DrumInstrument.CRASH).size > 44100 * 8)
            assertTrue(DrumSampleBank.durationMs(DrumInstrument.OPEN_HAT) > DrumSampleBank.durationMs(DrumInstrument.CLOSED_HAT))
        }
        compose.mainClock.autoAdvance = false
        try {
            compose.onNodeWithContentDescription("Kick").performClick()
            compose.onNodeWithContentDescription("Snare").performClick()
            compose.onNodeWithContentDescription("Hi-hat").performTouchInput { down(center) }
            compose.mainClock.advanceTimeBy(500)
            compose.waitUntil(2000) { drums.uiState.value.hits.any { it.instrument == DrumInstrument.OPEN_HAT } }
            compose.onNodeWithContentDescription("Hi-hat").performTouchInput { up() }
            compose.onNodeWithContentDescription("Crash").performClick()
            val kick = compose.onNodeWithContentDescription("Kick").fetchSemanticsNode().boundsInRoot.center
            val snare = compose.onNodeWithContentDescription("Snare").fetchSemanticsNode().boundsInRoot.center
            compose.onRoot().performTouchInput { down(0, kick); down(1, snare) }
            compose.mainClock.advanceTimeByFrame()
            compose.onRoot().performTouchInput { up(0); up(1) }
            compose.mainClock.advanceTimeByFrame()
            compose.runOnIdle {
                assertEquals(6, drums.uiState.value.hits.size)
                assertEquals(DrumInstrument.OPEN_HAT, drums.uiState.value.hits[2].instrument)
                assertTrue(drums.uiState.value.recording)
                assertTrue(drums.uiState.value.quantized)
                drums.notes().forEach { assertEquals(0L, it.startTimeMs % 125L) }
                drums.stopRecording()
                drums.notes().forEach { assertEquals(0L, it.startTimeMs % 125L) }
                val id = projects.createProject("Avec batterie")
                projects.addDrums(id, drums.notes(), drums.uiState.value.bpm)
                val saved = ProjectsViewModel().apply { attach(folder, folder) }
                assertEquals(TrackKind.DRUMS, saved.project(id)!!.tracks.single().kind)
                assertEquals(6, saved.project(id)!!.tracks.single().notes.size)
                drums.togglePlayback()
            }
            compose.waitUntil(5000) { drums.uiState.value.positionMs > 100 || drums.uiState.value.error != null }
            compose.runOnIdle { assertNull(drums.uiState.value.error) }
        } finally {
            compose.runOnIdle {
                drums.suspendAudio()
                assertFalse(drums.uiState.value.playing)
                assertFalse(drums.uiState.value.recording)
            }
        }
    }
}
