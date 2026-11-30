package com.example.voicetomidi.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.example.voicetomidi.audio.AudioSource
import com.example.voicetomidi.audio.DemoScenario
import com.example.voicetomidi.drums.DrumInstrument
import com.example.voicetomidi.drums.beatbox.*
import com.example.voicetomidi.notes.NoteEvent
import com.example.voicetomidi.ui.theme.VoiceToMidiTheme
import java.io.File
import kotlin.math.*
import kotlinx.coroutines.flow.flow
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** Navigation réelle entre Projet et Drums, déplacement du lecteur et prises calées sur sa lecture. */
class FloatingProjectPlayerTest {
    @get:Rule val compose = createComposeRule()
    private class Source : AudioSource {
        override val sampleRate = 44100
        override fun audioPositionMsAt(nanoTime: Long) = -120L
        override fun captureAudio() = flow {
            val pcm = ShortArray(44100)
            for (i in 0 until 5000) pcm[11025 + i] = (sin(2 * PI * 120 * i / 44100) * exp(-i / 1000.0) * 22000).toInt().toShort()
            for (offset in pcm.indices step 1024) emit(pcm.copyOfRange(offset, min(offset + 1024, pcm.size)))
        }
        override fun stop() {}
    }
    @Test fun deplacerChoisirNaviguerEtEnregistrerSurLeProjet() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val preferences = context.getSharedPreferences("floating_project_player", android.content.Context.MODE_PRIVATE)
        val previousPosition = preferences.all.filterKeys { it == "x" || it == "y" }
        val folder = File(context.cacheDir, "floating-${System.nanoTime()}").apply { mkdirs() }
        val projects = ProjectsViewModel().apply { attach(folder, folder) }
        val profilePcm = ShortArray(44100)
        for (i in 0 until 5000) profilePcm[11025 + i] = (sin(2 * PI * 120 * i / 44100) * exp(-i / 1000.0) * 22000).toInt().toShort()
        val feature = BeatboxAnalyzer().segments(profilePcm).single().features
        File(folder, "beatbox_profile.json").writeText(BeatboxProfile.encode(List(10) { BeatboxExample(DrumInstrument.KICK, feature) }))
        val drums = DrumsViewModel().apply { attachProfile(folder) }
        val melody = RecordingViewModel()
        var opened by mutableStateOf<Long?>(null)
        var screen by mutableStateOf("accueil")
        compose.setContent { VoiceToMidiTheme { Surface(Modifier.fillMaxSize()) {
            val capture by drums.uiState.collectAsState()
            Box {
                when (screen) {
                    "projet" -> ProjectScreen(opened!!, projects, { screen = "accueil" }, {}, onAddDrums = { screen = "drums" })
                    "drums" -> DrumsScreen(projects, opened, { screen = "projet" }, {}, viewModel = drums)
                    else -> HomeScreen(0, {})
                }
                FloatingProjectPlayer(projects, capture.recording || capture.analyzing, { id -> opened = id; screen = "projet" })
            }
        } } }
        compose.onNodeWithTag("floating-project-player").assertDoesNotExist()
        var first = 0L; var second = 0L
        compose.runOnIdle {
            first = projects.createProject("Projet Alpha", 120)
            projects.addMelody(first, listOf(NoteEvent(60, 0, 30000, 25)), 120)
            second = projects.createProject("Projet Bêta", 100)
            projects.addMelody(second, listOf(NoteEvent(64, 0, 30000, 25)), 100)
        }
        compose.onNodeWithTag("floating-project-player").assertExists()
        compose.onNodeWithContentDescription("Choisir le projet du lecteur flottant").performClick()
        compose.onNodeWithText("Projet Alpha").performClick()
        compose.runOnIdle { assertEquals(first, projects.uiState.value.selectedProjectId) }
        val before = compose.onNodeWithTag("floating-project-player").fetchSemanticsNode().boundsInRoot
        compose.onNodeWithTag("floating-project-player").performTouchInput { swipe(center, center + Offset(-180f, -160f), 400) }
        val after = compose.onNodeWithTag("floating-project-player").fetchSemanticsNode().boundsInRoot
        assertTrue(after.left < before.left || after.top < before.top)
        assertTrue(after.left >= 0 && after.top >= 0)
        compose.onNodeWithContentDescription("Lire le projet sélectionné").performClick()
        compose.waitUntil(5000) { projects.uiState.value.positionMs > 100 }
        compose.mainClock.autoAdvance = false
        try {
            compose.onNodeWithContentDescription("Ouvrir le projet sélectionné").performClick()
            compose.mainClock.advanceTimeBy(32)
            compose.runOnIdle { assertEquals(first, opened); assertEquals(first, projects.uiState.value.playingProjectId) }
            compose.onNodeWithText("Ajouter des drums").performScrollTo().performClick()
            compose.mainClock.advanceTimeBy(32)
            compose.waitUntil(10000) { drums.uiState.value.ready }
            compose.runOnIdle { assertEquals(first, projects.uiState.value.playingProjectId); drums.hit(DrumInstrument.KICK); drums.stopRecording() }
            compose.runOnIdle { assertNotNull(drums.uiState.value.backingProjectId); assertTrue(drums.notes().first().startTimeMs >= 100); drums.clear() }
            // Le chemin Beatbox vérifie aussi l'horloge d'entrée retardée, sans refaire de décompte.
            compose.runOnIdle { drums.setBeatboxMode(true); drums.setGuidedMode(true); drums.chooseGuidedInstrument(DrumInstrument.KICK); drums.startBeatbox(source = Source()) }
            compose.waitUntil(15000) { !drums.uiState.value.recording && !drums.uiState.value.analyzing }
            compose.runOnIdle {
                assertNull(drums.uiState.value.error)
                assertEquals(first, drums.uiState.value.backingProjectId)
                assertTrue(drums.uiState.value.guidedDraft.isNotEmpty())
                assertTrue(drums.draftNotes().first().startTimeMs >= 350)
                drums.redoGuidedTake()
                val backing = projects.recordingAnchor()!!
                melody.startDemo(DemoScenario.STANDARD, backing)
            }
            compose.waitUntil(20000) { !melody.uiState.value.isRecording && !melody.uiState.value.isRefining }
            compose.runOnIdle {
                assertEquals(first, melody.uiState.value.backingProjectId)
                assertTrue(melody.melodyForComposition().isNotEmpty())
                assertTrue(melody.melodyForComposition().first().startTimeMs >= 100)
                projects.pause()
                val restored = ProjectsViewModel().apply { attach(folder, folder) }
                assertEquals(first, restored.uiState.value.selectedProjectId)
                projects.deleteProject(first)
                assertEquals(second, projects.uiState.value.selectedProjectId)
            }
        } finally {
            compose.runOnIdle { projects.stop(); drums.suspendAudio(); melody.stopRecording(); melody.stopPreview() }
            preferences.edit().remove("x").remove("y").apply {
                previousPosition.forEach { (key, value) -> if (value is Float) putFloat(key, value) }
            }.apply()
        }
    }
}
