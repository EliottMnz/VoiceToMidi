package com.example.voicetomidi.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.example.voicetomidi.audio.AudioSource
import com.example.voicetomidi.drums.DrumInstrument
import com.example.voicetomidi.drums.beatbox.*
import com.example.voicetomidi.ui.theme.VoiceToMidiTheme
import java.io.File
import kotlin.math.*
import kotlinx.coroutines.flow.flow
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** Prises contrôlées : décompte exclu, couches synchronisées, essai/validation/reprise indépendants. */
class GuidedBeatboxUiTest {
    @get:Rule val compose = createComposeRule()
    private fun sound(kind: DrumInstrument): ShortArray {
        val frequency = listOf(120, 1100, 5200, 7500, 2500)[kind.ordinal]
        return ShortArray(4000) { i -> (sin(2 * PI * frequency * i / 44100) * exp(-i / 650.0) * 22000).toInt().toShort() }
    }
    private class Source(val data: ShortArray) : AudioSource {
        override val sampleRate = 44100
        override fun captureAudio() = flow {
            for (offset in data.indices step 1024) emit(data.copyOfRange(offset, min(offset + 1024, data.size)))
        }
        override fun stop() {}
    }
    private fun phrase(kind: DrumInstrument, first: Int, count: Int = 2): ShortArray {
        val data = ShortArray(44100 * 4)
        // Un clic pendant le décompte ne doit jamais devenir une frappe.
        sound(DrumInstrument.KICK).copyInto(data, 22050)
        repeat(count) { i -> sound(kind).copyInto(data, 88200 + (first + i * 500) * 44100 / 1000) }
        return data
    }
    @Test fun enregistrerEcouterRefaireValiderEtSuperposerLesPistes() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val folder = File(context.cacheDir, "guided-${System.nanoTime()}").apply { mkdirs() }
        val analyzer = BeatboxAnalyzer()
        val profile = BeatboxClassifier.detectableInstruments.flatMap { instrument ->
            val input = ShortArray(11025) + sound(instrument) + ShortArray(11025)
            List(10) { BeatboxExample(instrument, analyzer.segments(input).single().features) }
        }
        File(folder, "beatbox_profile.json").writeText(BeatboxProfile.encode(profile))
        val drums = DrumsViewModel().apply { attachProfile(folder) }
        val projects = ProjectsViewModel().apply { attach(folder, folder) }
        compose.setContent { VoiceToMidiTheme { Surface(Modifier.fillMaxSize()) {
            DrumsScreen(projects, null, {}, {}, viewModel = drums)
        } } }
        compose.waitUntil(10000) { drums.uiState.value.ready }
        compose.onNodeWithText("Beatbox").performClick()
        compose.onNodeWithText("Un par un").performScrollTo().performClick()
        compose.onNode(hasText("Écouter le tempo", substring = true)).performScrollTo().performClick()
        compose.runOnIdle {
            assertTrue(drums.uiState.value.tempoPreviewing)
            drums.setBpm(125)
            assertTrue(drums.uiState.value.tempoPreviewing)
            drums.suspendAudio()
            assertFalse(drums.uiState.value.tempoPreviewing)
        }
        compose.mainClock.autoAdvance = false
        fun capture(kind: DrumInstrument, first: Int, count: Int = 2) {
            compose.runOnIdle { drums.setBpm(120); drums.chooseGuidedInstrument(kind); drums.startBeatbox(source = Source(phrase(kind, first, count))) }
            compose.waitUntil(15000) { !drums.uiState.value.recording && !drums.uiState.value.analyzing }
            compose.mainClock.advanceTimeBy(32)
            compose.runOnIdle {
                assertNull(drums.uiState.value.error)
                assertEquals(count, drums.uiState.value.guidedDraft.size)
                assertTrue(drums.uiState.value.guidedDraft.all { it.instrument == kind })
                assertEquals(first.toDouble(), drums.draftNotes().first().startTimeMs.toDouble(), 1.0)
            }
        }
        try {
            compose.runOnIdle { assertEquals(DrumInstrument.SNARE, drums.uiState.value.guidedInstrument) }
            capture(DrumInstrument.SNARE, 500)
            compose.onNodeWithText("Valider").assertExists()
            compose.onNodeWithText("Écouter la ligne Snare").performScrollTo().performClick()
            compose.runOnIdle {
                assertTrue(drums.uiState.value.playing)
                assertEquals(DrumInstrument.SNARE, drums.uiState.value.playingLine)
                drums.stopPlayback()
            }
            compose.runOnIdle {
                assertTrue(drums.notes().isEmpty())
                drums.previewGuidedTake(); assertTrue(drums.uiState.value.playing)
                drums.stopPlayback(); drums.redoGuidedTake()
                assertTrue(drums.uiState.value.guidedDraft.isEmpty())
            }
            capture(DrumInstrument.SNARE, 500)
            compose.runOnIdle {
                drums.setBpm(60)
                assertEquals(1000L, drums.draftNotes().first().startTimeMs)
                drums.validateGuidedTake()
                assertEquals(DrumInstrument.KICK, drums.uiState.value.guidedInstrument)
                drums.previewGuidedTake()
                assertTrue(drums.uiState.value.playing)
                assertEquals(DrumInstrument.SNARE, drums.uiState.value.playingLine)
                // Basculer vers l'ensemble puis revenir à la ligne fonctionne en un seul appui.
                drums.togglePlayback()
                assertTrue(drums.uiState.value.playing)
                assertNull(drums.uiState.value.playingLine)
                drums.previewGuidedTake()
                assertTrue(drums.uiState.value.playing)
                assertEquals(DrumInstrument.SNARE, drums.uiState.value.playingLine)
                drums.stopPlayback()
                drums.setBpm(120)
            }
            capture(DrumInstrument.KICK, 0)
            compose.runOnIdle { drums.validateGuidedTake(); assertEquals(DrumInstrument.CLOSED_HAT, drums.uiState.value.guidedInstrument) }
            capture(DrumInstrument.CLOSED_HAT, 0)
            compose.runOnIdle {
                drums.validateGuidedTake()
                assertEquals(6, drums.notes().size)
                assertEquals(500L, drums.notes().first { it.midiNote == 38 }.startTimeMs)
                assertEquals(0L, drums.notes().first { it.midiNote == 36 }.startTimeMs)
                assertEquals(0L, drums.notes().first { it.midiNote == 42 }.startTimeMs)
                assertEquals(3, drums.uiState.value.guidedDone.size)
            }
            capture(DrumInstrument.SNARE, 0, 1)
            compose.runOnIdle { drums.redoGuidedTake(); assertEquals(6, drums.notes().size) }
            capture(DrumInstrument.SNARE, 0, 1)
            compose.runOnIdle {
                drums.validateGuidedTake()
                assertEquals(5, drums.notes().size)
                assertEquals(1, drums.notes().count { it.midiNote == 38 })
                val id = projects.createProject("Guidé", 120)
                assertEquals(listOf("Snare", "Kick", "Hi-hat"), projects.addDrumLayers(id, drums.notes(), 120))
                assertEquals(3, projects.project(id)!!.tracks.size)
                assertTrue(projects.project(id)!!.tracks.all { it.notes.map { note -> note.midiNote }.distinct().size == 1 })
                assertTrue(drums.buildMidi().size > 50)
            }
        } finally { compose.runOnIdle { drums.suspendAudio() } }
    }
}
