package com.example.voicetomidi.ui

import android.graphics.Bitmap
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.example.voicetomidi.notes.NoteEvent
import com.example.voicetomidi.ui.theme.VoiceToMidiTheme
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** La règle ne doit pas décaler les zones tactiles des notes ni les poignées de la loupe. */
class TimeGridUiTest {
    @get:Rule val compose = createComposeRule()
    @Test fun lesGrillesGardentLesNotesEtLeurEditionAccessibles() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val density = context.resources.displayMetrics.density
        val melody = listOf(NoteEvent(60, 0, 500, 100), NoteEvent(64, 625, 1000, 100), NoteEvent(67, 1250, 2000, 100))
        val points = (0..40).map { i ->
            val t = i * 50L
            TrailPoint(t, melody.firstOrNull { t in it.startTimeMs..it.endTimeMs }?.midiNote?.toFloat(), false)
        }
        val drums = listOf(NoteEvent(36, 0, 100, 100), NoteEvent(38, 500, 650, 100),
            NoteEvent(42, 750, 850, 100), NoteEvent(36, 1000, 1100, 100), NoteEvent(46, 1750, 2000, 100))
        val editNotes = listOf(NoteEvent(60, 0, 250, 100), NoteEvent(64, 500, 1500, 100), NoteEvent(67, 2000, 2400, 100))
        var edited by mutableStateOf(editNotes[1])
        var picked = -1
        compose.setContent { VoiceToMidiTheme { Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Mélodie · 120 BPM")
                PitchTrail(points, takeTrail = points, notes = melody, bpm = 120,
                    modifier = Modifier.fillMaxWidth().height(220.dp).testTag("grid-melody"))
                Text("Drums · 120 BPM")
                DrumTimeline(drums, 120, null, Modifier.fillMaxWidth().height(164.dp).testTag("grid-drums"), onNoteTap = { picked = it })
                Text("Édition d’une note · 120 BPM")
                NoteTimingEditor(editNotes, 1, edited, { edited = it }, Modifier.fillMaxWidth().height(96.dp).testTag("grid-editor"), bpm = 120)
            }
        } } }
        compose.mainClock.advanceTimeBy(1200)
        compose.onNodeWithTag("grid-drums").performTouchInput {
            click(Offset(54 * density + (width - 54 * density) * .2f + 3 * density,
                20 * density + (height - 20 * density) * .625f))
        }
        compose.runOnIdle { assertEquals(1, picked) }
        compose.onNodeWithTag("grid-editor").performTouchInput {
            swipe(center, center + Offset(45f, 0f), 400)
        }
        compose.runOnIdle {
            assertTrue(edited.startTimeMs > editNotes[1].startTimeMs)
            assertEquals(editNotes[1].durationMs, edited.durationMs)
        }
        compose.onRoot().captureToImage().asAndroidBitmap().let { image ->
            File(context.cacheDir, "time-grid-preview.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}
