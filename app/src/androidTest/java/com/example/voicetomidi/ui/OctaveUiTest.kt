package com.example.voicetomidi.ui

import android.graphics.Bitmap
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.example.voicetomidi.notes.Chord
import com.example.voicetomidi.notes.ChordColor
import com.example.voicetomidi.ui.theme.VoiceToMidiTheme
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class OctaveUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun lesBoutonsTransposentLaPriseLesAccordsEtLeMidiPuisReviennentALOriginal() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val recording = RecordingViewModel()
        val folder = File(context.cacheDir, "octave-test-${System.nanoTime()}").apply { mkdirs() }
        val projects = ProjectsViewModel().apply { attach(folder, folder) }
        instrumentation.runOnMainSync { recording.setProjectBpm(120); recording.startDemo() }
        compose.waitUntil(15000) { !recording.uiState.value.isRecording && !recording.uiState.value.isRefining }
        var original = emptyList<com.example.voicetomidi.notes.NoteEvent>()
        var midi = byteArrayOf()
        compose.runOnIdle {
            recording.setChord(setOf(0), Chord(3, ChordColor.MAJOR))
            original = recording.melodyForComposition()
            midi = recording.buildMidiFile()
            assertTrue(original.isNotEmpty())
        }
        compose.setContent { VoiceToMidiTheme { Surface(Modifier.fillMaxSize()) {
            RecordingScreen(projects, null, {}, {}, viewModel = recording)
        } } }
        try {
            compose.onNodeWithText("+1 octave").performScrollTo().assertIsEnabled().performClick()
            compose.runOnIdle {
                val higher = recording.melodyForComposition()
                assertEquals(original.map { it.midiNote + 12 }, higher.map { it.midiNote })
                assertEquals(original.map { it.startTimeMs }, higher.map { it.startTimeMs })
                assertEquals(original.map { it.velocity }, higher.map { it.velocity })
                assertFalse(midi.contentEquals(recording.buildMidiFile()))
                recording.togglePreview()
                assertNotNull(recording.uiState.value.playbackPositionMs)
                recording.shiftOctave(-1)
                assertNotNull(recording.uiState.value.playbackPositionMs)
                recording.shiftOctave(1)
                assertNotNull(recording.uiState.value.playbackPositionMs)
                recording.stopPreview()
            }
            compose.onNodeWithText("−1 octave").performScrollTo().performClick()
            compose.runOnIdle {
                assertEquals(original, recording.melodyForComposition())
                assertArrayEquals(midi, recording.buildMidiFile())
            }
            compose.mainClock.advanceTimeBy(500)
            compose.onRoot().captureToImage().asAndroidBitmap().let { image ->
                File(context.cacheDir, "octave-preview.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
        } finally { compose.runOnIdle { recording.stopRecording(); recording.stopPreview() } }
    }
}
