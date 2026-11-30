package com.example.voicetomidi.ui

import com.example.voicetomidi.audio.fourBarDurationMs

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/** Lecteur commun à tous les écrans, déplacé directement au doigt et gardé dans la zone visible. */
@Composable
fun FloatingProjectPlayer(projects: ProjectsViewModel, recording: Boolean, onOpen: (Long) -> Unit,
                          modifier: Modifier = Modifier) {
    val state by projects.uiState.collectAsState()
    val project = state.projects.firstOrNull { it.id == state.selectedProjectId } ?: return
    val context = LocalContext.current
    val preferences = remember(context) { context.getSharedPreferences("floating_project_player", Context.MODE_PRIVATE) }
    var x by rememberSaveable { mutableFloatStateOf(preferences.getFloat("x", 0.96f).coerceIn(0f, 1f)) }
    var y by rememberSaveable { mutableFloatStateOf(preferences.getFloat("y", 0.66f).coerceIn(0f, 1f)) }
    var expanded by remember { mutableStateOf(false) }
    val playing = state.playingProjectId == project.id
    val playable = project.tracks.any { !it.muted && it.notes.isNotEmpty() }
    BoxWithConstraints(modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val width = with(density) { (maxWidth - 128.dp).coerceAtLeast(0.dp).toPx() }
        val height = with(density) { (maxHeight - 128.dp).coerceAtLeast(0.dp).toPx() }
        Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceVariant,
            shadowElevation = 10.dp, border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
            modifier = Modifier.offset { IntOffset((x * width).roundToInt(), (y * height).roundToInt()) }
                .size(128.dp).testTag("floating-project-player")
                .pointerInput(width, height) {
                    detectDragGestures(onDragEnd = { preferences.edit().putFloat("x", x).putFloat("y", y).apply() }) { change, amount ->
                        change.consume()
                        if (width > 0) x = (x + amount.x / width).coerceIn(0f, 1f)
                        if (height > 0) y = (y + amount.y / height).coerceIn(0f, 1f)
                    }
                }) {
            Column(Modifier.padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box {
                    TextButton(onClick = { expanded = true }, enabled = !recording,
                        modifier = Modifier.fillMaxWidth().height(40.dp).semantics { contentDescription = "Choisir le projet du lecteur flottant" },
                        contentPadding = PaddingValues(horizontal = 4.dp)) {
                        Text(project.name, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.labelMedium)
                        Text(" ▾")
                    }
                    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                        state.projects.forEach { candidate -> DropdownMenuItem(text = { Text(candidate.name) },
                            onClick = { projects.selectProject(candidate.id); expanded = false }) }
                    }
                }
                Row {
                    val accent = MaterialTheme.colorScheme.primary
                    IconButton(onClick = { projects.togglePlay(project.id) }, enabled = !recording && playable,
                        modifier = Modifier.semantics { contentDescription = if (playing) "Mettre le projet en pause" else "Lire le projet sélectionné" }) {
                        Canvas(Modifier.size(24.dp).alpha(if (recording || !playable) 0.35f else 1f)) {
                            if (playing) {
                                drawLine(accent, Offset(size.width * .32f, size.height * .18f), Offset(size.width * .32f, size.height * .82f), 5.dp.toPx())
                                drawLine(accent, Offset(size.width * .68f, size.height * .18f), Offset(size.width * .68f, size.height * .82f), 5.dp.toPx())
                            } else drawPath(Path().apply { moveTo(size.width * .2f, size.height * .12f); lineTo(size.width * .86f, size.height * .5f); lineTo(size.width * .2f, size.height * .88f); close() }, accent)
                        }
                    }
                    IconButton(onClick = { onOpen(project.id) }, enabled = !recording,
                        modifier = Modifier.semantics { contentDescription = "Ouvrir le projet sélectionné" }) {
                        Canvas(Modifier.size(23.dp).alpha(if (recording) 0.35f else 1f)) {
                            drawRect(accent, topLeft = Offset(2.dp.toPx(), 7.dp.toPx()), size = androidx.compose.ui.geometry.Size(14.dp.toPx(), 14.dp.toPx()), style = Stroke(1.7.dp.toPx()))
                            drawLine(accent, Offset(10.dp.toPx(), 13.dp.toPx()), Offset(21.dp.toPx(), 2.dp.toPx()), 1.7.dp.toPx())
                            drawLine(accent, Offset(14.dp.toPx(), 2.dp.toPx()), Offset(21.dp.toPx(), 2.dp.toPx()), 1.7.dp.toPx())
                            drawLine(accent, Offset(21.dp.toPx(), 2.dp.toPx()), Offset(21.dp.toPx(), 9.dp.toPx()), 1.7.dp.toPx())
                        }
                    }
                }
                Text(if (recording) "Prise en cours" else if (!playable) {
                    if (project.tracks.any { it.notes.isNotEmpty() }) "Pistes muettes" else "Projet vide"
                } else if (project.loopEnabled) "Boucle · ${project.bpm} BPM" else "${project.bpm} BPM",
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                LinearProgressIndicator(progress = { (state.positionMs.toFloat() / (if (project.loopEnabled) fourBarDurationMs(project.bpm) else project.durationMs).coerceAtLeast(1)).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(2.dp), color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surface)
            }
        }
    }
}

