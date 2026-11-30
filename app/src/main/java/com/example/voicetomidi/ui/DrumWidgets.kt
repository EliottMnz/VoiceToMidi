package com.example.voicetomidi.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.voicetomidi.drums.DrumInstrument
import com.example.voicetomidi.notes.NoteEvent
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.max

/** Quatre lignes musicales communes à la prise et aux pistes de composition. */
@Composable
fun DrumTimeline(notes: List<NoteEvent>, bpm: Int, positionMs: Long?, modifier: Modifier = Modifier,
                 compact: Boolean = false, totalMs: Long? = null, onSeek: ((Long) -> Unit)? = null,
                 onNoteTap: ((Int) -> Unit)? = null) {
    val accent = MaterialTheme.colorScheme.primary
    val grid = MaterialTheme.colorScheme.outline
    val beat = 60000.0 / bpm
    val timeGrid = rememberTimeGrid()
    val currentSeek by rememberUpdatedState(onSeek)
    val currentNotes by rememberUpdatedState(notes)
    val currentNoteTap by rememberUpdatedState(onNoteTap)
    val span = if (totalMs != null) totalMs.coerceAtLeast(1).toDouble() else if (positionMs != null) beat * 8 else max(beat * 4, (notes.maxOfOrNull { it.endTimeMs } ?: 0L) + beat)
    val start = if (totalMs != null) 0.0 else if (positionMs != null) (positionMs - span * 0.85).coerceAtLeast(0.0) else 0.0
    val labels = listOf("Crash", "Hi-hat", "Snare", "Kick")
    Row(modifier = modifier.clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surface)
        .pointerInput(totalMs) {
            if (totalMs != null) detectTapGestures { point -> currentSeek?.invoke((point.x / size.width * totalMs).toLong().coerceIn(0, totalMs)) }
        }) {
        if (!compact) Column(Modifier.width(54.dp).fillMaxHeight()) {
            Spacer(Modifier.height(TIME_RULER_HEIGHT))
            labels.forEach { label ->
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        Box(Modifier.weight(1f).fillMaxHeight().pointerInput(span, start, onNoteTap != null) {
            if (onNoteTap != null) detectTapGestures { point ->
                val ruler = if (compact) 0f else TIME_RULER_HEIGHT.toPx()
                if (point.y < ruler) return@detectTapGestures
                val lane = ((point.y - ruler) / ((size.height - ruler) / 4)).toInt().coerceIn(0, 3)
                val hit = currentNotes.indices.filter { index ->
                    val note = currentNotes[index]
                    val x = ((note.startTimeMs - start) / span * size.width).toFloat()
                    val width = (note.durationMs / span * size.width).toFloat().coerceIn(5.dp.toPx(), 36.dp.toPx())
                    DrumInstrument.fromMidi(note.midiNote)?.lane == lane && point.x in (x - 8.dp.toPx())..(x + width + 8.dp.toPx())
                }.minByOrNull { kotlin.math.abs(currentNotes[it].startTimeMs - (start + point.x / size.width * span)) }
                if (hit != null) currentNoteTap?.invoke(hit)
            }
        }) {
            Canvas(Modifier.fillMaxSize().clipToBounds()) {
                val ruler = if (compact) 0f else TIME_RULER_HEIGHT.toPx()
                val lane = (size.height - ruler) / 4
                repeat(5) { i -> drawLine(grid, Offset(0f, ruler + lane * i), Offset(size.width, ruler + lane * i), 1.dp.toPx()) }
                timeGrid.draw(this, start, start + span, bpm, labels = !compact)
                notes.forEach { note ->
                    val instrument = DrumInstrument.fromMidi(note.midiNote) ?: return@forEach
                    val x = ((note.startTimeMs - start) / span * size.width).toFloat()
                    val width = (note.durationMs / span * size.width).toFloat().coerceIn(5.dp.toPx(), 36.dp.toPx())
                    val top = ruler + lane * instrument.lane + lane * 0.25f
                    drawRoundRect(if (instrument == DrumInstrument.OPEN_HAT) accent.copy(alpha = 0.5f) else accent,
                        Offset(x, top), Size(width, lane * 0.5f), CornerRadius(3.dp.toPx()))
                    if (instrument == DrumInstrument.OPEN_HAT) drawLine(Color.White.copy(alpha = 0.7f),
                        Offset(x + 2.dp.toPx(), top + lane * 0.25f), Offset(x + width - 2.dp.toPx(), top + lane * 0.25f), 1.dp.toPx())
                }
                positionMs?.let {
                    val x = ((it - start) / span * size.width).toFloat()
                    drawLine(Color.White.copy(alpha = 0.75f), Offset(x, ruler), Offset(x, size.height), 1.5.dp.toPx())
                }
            }
            if (notes.isEmpty() && !compact) Text("Tes frappes apparaissent ici", modifier = Modifier.align(Alignment.Center).padding(12.dp),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
    }
}

/** Batterie dessinée à plat : deux cymbales, une snare et un kick, avec des ombres portées sobres. */
@Composable
fun DrumKit(enabled: Boolean, onHit: (DrumInstrument) -> Long, onOpenHat: (Long) -> Unit, modifier: Modifier = Modifier) {
    val stand = MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)
    BoxWithConstraints(modifier) {
        val w = maxWidth
        val h = maxHeight
        Canvas(Modifier.fillMaxSize()) {
            // Pieds discrets derrière les éléments : aucun reflet ni dégradé brillant.
            listOf(0.22f to 0.24f, 0.80f to 0.21f).forEach { (x, y) ->
                drawLine(stand, Offset(size.width * x, size.height * y), Offset(size.width * x, size.height * 0.88f), 3.dp.toPx(), StrokeCap.Round)
                drawLine(stand, Offset(size.width * x, size.height * 0.80f), Offset(size.width * (x - 0.09f), size.height * 0.96f), 2.dp.toPx(), StrokeCap.Round)
                drawLine(stand, Offset(size.width * x, size.height * 0.80f), Offset(size.width * (x + 0.09f), size.height * 0.96f), 2.dp.toPx(), StrokeCap.Round)
            }
        }
        DrumElement(DrumInstrument.CLOSED_HAT, enabled, onHit, onOpenHat,
            Modifier.offset(w * 0.015f, h * 0.06f).size(w * 0.40f, h * 0.31f))
        DrumElement(DrumInstrument.CRASH, enabled, onHit, onOpenHat,
            Modifier.offset(w * 0.59f, h * 0.015f).size(w * 0.40f, h * 0.32f))
        DrumElement(DrumInstrument.SNARE, enabled, onHit, onOpenHat,
            Modifier.offset(w * 0.005f, h * 0.43f).size(w * 0.42f, h * 0.43f))
        DrumElement(DrumInstrument.KICK, enabled, onHit, onOpenHat,
            Modifier.offset(w * 0.445f, h * 0.38f).size(w * 0.545f, h * 0.60f))
    }
}

@Composable
private fun DrumElement(instrument: DrumInstrument, enabled: Boolean, onHit: (DrumInstrument) -> Long,
                        onOpenHat: (Long) -> Unit, modifier: Modifier) {
    var pressed by remember { mutableStateOf(false) }
    var open by remember { mutableStateOf(false) }
    val currentHit by rememberUpdatedState(onHit)
    val currentOpen by rememberUpdatedState(onOpenHat)
    val accent = MaterialTheme.colorScheme.primary
    val base = lerp(accent, MaterialTheme.colorScheme.background, if (pressed) 0.02f else 0.18f)
    val rim = lerp(accent, Color.Black, 0.45f)
    val isHat = instrument == DrumInstrument.CLOSED_HAT
    val cymbal = isHat || instrument == DrumInstrument.CRASH
    Box(modifier = modifier
        .semantics(mergeDescendants = true) {
            contentDescription = instrument.label
            role = Role.Button
            if (!enabled) disabled()
            onClick(label = "Jouer ${instrument.label}") { if (enabled) { currentHit(instrument); true } else false }
            if (isHat) customActions = listOf(CustomAccessibilityAction("Jouer le hi-hat ouvert") {
                if (enabled) { currentHit(DrumInstrument.OPEN_HAT); true } else false
            })
        }
        .pointerInput(instrument, enabled) {
            if (!enabled) return@pointerInput
            detectTapGestures(onPress = {
                coroutineScope {
                    pressed = true; open = false
                    val id = currentHit(instrument)
                    val hold = if (isHat) launch { delay(350); open = true; currentOpen(id) } else null
                    try { tryAwaitRelease() } finally { hold?.cancel(); pressed = false; open = false }
                }
            })
        }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val inset = 8.dp.toPx()
            val left = inset
            val top = inset + if (pressed) 3.dp.toPx() else 0f
            val width = size.width - inset * 2
            val height = (size.height - inset * 2) * if (cymbal) 0.72f else 0.9f
            val center = Offset(left + width / 2, top + height / 2)
            // Ombre douce à deux niveaux, toujours décalée vers le bas.
            drawOval(Color.Black.copy(alpha = 0.16f), Offset(left - 3.dp.toPx(), top + 10.dp.toPx()), Size(width + 6.dp.toPx(), height))
            drawOval(Color.Black.copy(alpha = 0.35f), Offset(left, top + 7.dp.toPx()), Size(width, height))
            drawOval(rim, Offset(left, top + if (cymbal) 3.dp.toPx() else 8.dp.toPx()), Size(width, height))
            drawOval(base, Offset(left, top), Size(width, height))
            drawOval(accent.copy(alpha = 0.48f), Offset(left + 5.dp.toPx(), top + 5.dp.toPx()),
                Size(width - 10.dp.toPx(), height - 10.dp.toPx()), style = Stroke(1.dp.toPx()))
            if (cymbal) {
                drawOval(rim.copy(alpha = 0.45f), Offset(center.x - width * 0.12f, center.y - height * 0.12f), Size(width * 0.24f, height * 0.24f), style = Stroke(1.5.dp.toPx()))
                drawCircle(rim, 2.dp.toPx(), center)
                if (open) drawOval(accent, Offset(left, top - 6.dp.toPx()), Size(width, height), style = Stroke(2.dp.toPx()))
            } else if (instrument == DrumInstrument.KICK) {
                drawCircle(rim, width * 0.075f, Offset(left + width * 0.72f, top + height * 0.75f))
                // Deux petits pieds du kick.
                drawLine(rim, Offset(left + width * 0.12f, top + height * 0.80f), Offset(left + width * 0.06f, top + height + 5.dp.toPx()), 4.dp.toPx(), StrokeCap.Round)
                drawLine(rim, Offset(left + width * 0.88f, top + height * 0.80f), Offset(left + width * 0.94f, top + height + 5.dp.toPx()), 4.dp.toPx(), StrokeCap.Round)
            } else {
                listOf(0.15f, 0.5f, 0.85f).forEach { x ->
                    drawLine(rim, Offset(left + width * x, top + height * 0.84f), Offset(left + width * x, top + height + 6.dp.toPx()), 3.dp.toPx(), StrokeCap.Round)
                }
            }
        }
        Text(if (open) "Open hat" else instrument.label,
            modifier = Modifier.align(Alignment.Center).offset(y = if (cymbal) (-2).dp else 0.dp),
            style = MaterialTheme.typography.labelLarge, color = Color(0xFFF7F2F3), textAlign = TextAlign.Center)
    }
}
