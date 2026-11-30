package com.example.voicetomidi.ui

import android.graphics.Bitmap
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.example.voicetomidi.drums.DrumInstrument
import com.example.voicetomidi.notes.NoteEvent
import com.example.voicetomidi.ui.theme.VoiceToMidiTheme
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class FourBarLoopUiTest {
    @get:Rule val compose = createComposeRule()

    private fun waitForWrap(position: () -> Long) {
        var high = false
        compose.waitUntil(7000) {
            val value = position()
            if (value > 2500) high = true
            high && value < 400
        }
    }

    private fun capture(name: String) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        compose.onRoot().captureToImage().asAndroidBitmap().let { image ->
            File(context.cacheDir, name).outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test fun lesTroisBoutonsBouclentSurQuatreMesuresEtPeuventEtreDesactives() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val folder = File(instrumentation.targetContext.cacheDir, "loop-${System.nanoTime()}").apply { mkdirs() }
        val projects = ProjectsViewModel().apply { attach(folder, folder) }
        val melody = RecordingViewModel()
        val drums = DrumsViewModel()
        var screen by mutableIntStateOf(0)
        var projectId = 0L
        instrumentation.runOnMainSync {
            projectId = projects.createProject("Projet en boucle", 300)
            projects.addMelody(projectId, listOf(NoteEvent(60, 0, 1000, 100)), 300)
            projects.addDrums(projectId, listOf(NoteEvent(36, 0, 250, 110)), 300)
            melody.setProjectBpm(300)
            melody.startDemo()
        }
        compose.waitUntil(15000) { !melody.uiState.value.isRecording && !melody.uiState.value.isRefining }
        val originalMidi = melody.buildMidiFile()
        compose.setContent { VoiceToMidiTheme { Surface(Modifier.fillMaxSize()) {
            when (screen) {
                0 -> RecordingScreen(projects, projectId, {}, {}, viewModel = melody)
                1 -> DrumsScreen(projects, projectId, {}, {}, viewModel = drums)
                else -> ProjectScreen(projectId, projects, {}, {})
            }
        } } }
        try {
            compose.onNodeWithText("Boucle · 4 mesures").performScrollTo().assertIsNotSelected().performClick().assertIsSelected()
            capture("loop-melodie.png")
            compose.mainClock.autoAdvance = false
            compose.runOnIdle { melody.togglePreview() }
            waitForWrap { melody.uiState.value.playbackPositionMs ?: -1 }
            compose.runOnIdle {
                assertNotNull(melody.uiState.value.playbackPositionMs)
                assertArrayEquals(originalMidi, melody.buildMidiFile())
            }
            compose.onNodeWithText("Boucle · 4 mesures").performScrollTo().performClick()
            compose.mainClock.advanceTimeBy(64)
            compose.onNodeWithText("Boucle · 4 mesures").assertIsNotSelected()
            compose.runOnIdle { melody.stopPreview(); screen = 1 }
            compose.mainClock.autoAdvance = true

            compose.waitUntil(10000) { drums.uiState.value.ready }
            compose.runOnIdle { drums.hit(DrumInstrument.KICK); drums.stopRecording() }
            val originalNotes = drums.notes()
            compose.onNodeWithText("Boucle · 4 mesures").performScrollTo().assertIsNotSelected().performClick().assertIsSelected()
            capture("loop-drums.png")
            compose.mainClock.autoAdvance = false
            compose.runOnIdle { drums.togglePlayback() }
            waitForWrap { drums.uiState.value.positionMs }
            compose.runOnIdle { assertTrue(drums.uiState.value.playing); assertEquals(originalNotes, drums.notes()) }
            compose.onNodeWithText("Boucle · 4 mesures").performScrollTo().performClick()
            compose.mainClock.advanceTimeBy(64)
            compose.onNodeWithText("Boucle · 4 mesures").assertIsNotSelected()
            compose.runOnIdle { drums.stopPlayback(); screen = 2 }
            compose.mainClock.autoAdvance = true

            compose.onNodeWithText("Boucle · 4 mesures").performScrollTo().assertIsNotSelected().performClick().assertIsSelected()
            capture("loop-projet.png")
            compose.mainClock.autoAdvance = false
            compose.runOnIdle {
                val restored = ProjectsViewModel().apply { attach(folder, folder) }
                assertTrue(restored.project(projectId)!!.loopEnabled)
                projects.togglePlay(projectId)
            }
            waitForWrap { projects.uiState.value.positionMs }
            compose.runOnIdle { assertEquals(projectId, projects.uiState.value.playingProjectId) }
            compose.onNodeWithText("Boucle · 4 mesures").performScrollTo().performClick()
            compose.mainClock.advanceTimeBy(64)
            compose.onNodeWithText("Boucle · 4 mesures").assertIsNotSelected()
            compose.runOnIdle { projects.stop(); assertFalse(projects.project(projectId)!!.loopEnabled) }
        } finally {
            compose.mainClock.autoAdvance = false
            compose.runOnIdle { melody.stopPreview(); drums.suspendAudio(); projects.stop() }
            compose.mainClock.autoAdvance = true
        }
    }
}
