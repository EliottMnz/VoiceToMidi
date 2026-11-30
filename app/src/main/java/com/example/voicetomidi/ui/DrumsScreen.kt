package com.example.voicetomidi.ui

import android.widget.Toast
import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.core.app.ActivityCompat
import com.example.voicetomidi.audio.AudioFileDecoder
import com.example.voicetomidi.drums.DrumInstrument
import com.example.voicetomidi.drums.beatbox.BeatboxClassifier
import com.example.voicetomidi.ui.theme.EmoCard
import kotlin.math.sqrt
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.voicetomidi.ui.theme.EmoButton
import com.example.voicetomidi.ui.theme.EmoOutlinedButton
import com.example.voicetomidi.ui.theme.ScreenHeader

/** Le même parcours que Mélodie : voir les notes, jouer, écouter, exporter ou envoyer au projet. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DrumsScreen(projects: ProjectsViewModel, targetProjectId: Long?, onBack: () -> Unit,
                onSentToTarget: () -> Unit, modifier: Modifier = Modifier,
                viewModel: DrumsViewModel = viewModel()) {
    val state by viewModel.uiState.collectAsState()
    viewModel.backingProvider = projects::recordingAnchor
    val projectState by projects.uiState.collectAsState()
    val target = projectState.projects.firstOrNull { it.id == (state.backingProjectId ?: targetProjectId) }
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var tempoOpen by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    var clearing by remember { mutableStateOf(false) }
    val hasNotes = state.hits.isNotEmpty()
    val busy = state.recording || state.analyzing
    val reviewing = state.guidedDraft.isNotEmpty()
    var learningOpen by remember { mutableStateOf(false) }
    var selectedLearning by remember { mutableStateOf<DrumInstrument?>(null) }
    var editingHit by remember { mutableStateOf<Long?>(null) }
    var pendingLearning by remember { mutableStateOf<DrumInstrument?>(null) }
    var permissionBlocked by remember { mutableStateOf(false) }
    var permissionMessage by remember { mutableStateOf<String?>(null) }
    val microphonePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted && owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            permissionMessage = null
            viewModel.startBeatbox(pendingLearning)
        } else if (!granted) {
            val activity = context.beatboxActivity()
            permissionBlocked = activity != null && !ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.RECORD_AUDIO)
            permissionMessage = "Autorise le micro pour enregistrer ton beatbox. L’import de fichiers reste disponible."
        }
        pendingLearning = null
    }
    val startMicrophone: (DrumInstrument?) -> Unit = { instrument ->
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            permissionMessage = null; viewModel.startBeatbox(instrument)
        } else if (permissionBlocked) {
            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
        } else {
            pendingLearning = instrument
            microphonePermission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
    val importAudio = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.importBeatbox { AudioFileDecoder.decode(context, uri) }
    }

    LaunchedEffect(targetProjectId) {
        viewModel.setBpm(target?.bpm ?: projectState.lastBpm)
        viewModel.prepare(context.cacheDir)
        viewModel.attachProfile(context.filesDir)
    }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) viewModel.suspendAudio()
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer); viewModel.suspendAudio() }
    }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("audio/midi")) { uri ->
        if (uri != null) try {
            val output = context.contentResolver.openOutputStream(uri) ?: error("Fichier inaccessible")
            output.use { it.write(viewModel.buildMidi()) }
            Toast.makeText(context, "Batterie exportée en MIDI", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) { Toast.makeText(context, "Export impossible : ${e.message}", Toast.LENGTH_LONG).show() }
    }
    val send: (Long) -> Unit = { id ->
        viewModel.suspendAudio()
        if (state.guidedMode) {
            val names = projects.addDrumLayers(id, viewModel.notes(), state.bpm)
            Toast.makeText(context, "${names.size} pistes ajoutées à « ${projects.project(id)?.name} »", Toast.LENGTH_SHORT).show()
        } else {
            val name = projects.addDrums(id, viewModel.notes(), state.bpm)
            Toast.makeText(context, "« $name » ajoutée à « ${projects.project(id)?.name} »", Toast.LENGTH_SHORT).show()
        }
    }

    Column(modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        ScreenHeader("Drums", onBack, backLabel = target?.name ?: "Accueil") {
            TextButton(onClick = { tempoOpen = true }, enabled = !busy) { Text("${state.bpm} BPM") }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            FilterChip(selected = !state.beatboxMode, onClick = { viewModel.setBeatboxMode(false) },
                label = { Text("Batterie") }, enabled = !busy && !reviewing,
                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                    selectedLabelColor = MaterialTheme.colorScheme.primary))
            FilterChip(selected = state.beatboxMode, onClick = { viewModel.setBeatboxMode(true) },
                label = { Text("Beatbox") }, enabled = !busy && !reviewing,
                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                    selectedLabelColor = MaterialTheme.colorScheme.primary))
            Spacer(Modifier.weight(1f))
            if (state.beatboxMode) TextButton(onClick = { selectedLearning = null; learningOpen = true }, enabled = state.ready && !busy && !reviewing) {
                Text("Mes sons", style = MaterialTheme.typography.labelMedium)
            }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(when { state.analyzing -> "Analyse du beatbox…"; !state.ready -> "Préparation des sons…";
                    state.learning != null -> "Apprentissage : ${state.learning!!.label}";
                    state.microphone -> "Beatbox en cours"; state.recording -> "Enregistrement"; state.playing -> "Écoute"; hasNotes -> "Ton rythme"; else -> "À toi de jouer" },
                    style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                if (hasNotes) Text("${state.hits.size} frappes", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            val displayNotes = if (reviewing) (viewModel.notes().filterNot { it.midiNote == state.guidedInstrument.midiNote } + viewModel.draftNotes()).sortedBy { it.startTimeMs } else viewModel.notes()
            DrumTimeline(displayNotes, state.bpm,
                state.positionMs.takeIf { state.recording || state.playing },
                Modifier.fillMaxWidth().height(164.dp),
                onNoteTap = if (busy || reviewing) null else { index -> editingHit = state.hits.getOrNull(index)?.id })
            if (hasNotes || reviewing) LoopPlaybackButton(
                selected = state.loopEnabled, onToggle = viewModel::toggleLoop,
                enabled = !busy, modifier = Modifier.fillMaxWidth()
            )
            if (state.beatboxMode) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(false to "Libre", true to "Un par un").forEach { (guided, label) ->
                        FilterChip(selected = state.guidedMode == guided, onClick = { viewModel.setGuidedMode(guided) },
                            enabled = !busy && !reviewing, label = { Text(label) },
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                                selectedLabelColor = MaterialTheme.colorScheme.primary))
                    }
                }
                TextButton(onClick = viewModel::toggleTempoPreview, enabled = !busy) {
                    Text(if (state.tempoPreviewing) "Couper le métronome" else "Écouter le tempo · ${state.bpm} BPM")
                }
                if (state.guidedMode) {
                    GuidedBeatboxCard(state, viewModel::chooseGuidedInstrument, viewModel::previewGuidedTake,
                        viewModel::validateGuidedTake, { viewModel.redoGuidedTake(); startMicrophone(null) })
                } else EmoCard {
                    Text(if (state.learning != null) "Répète dix fois ${state.learning!!.label}, avec un silence entre chaque son."
                        else "Fais ton rythme au micro, puis arrête la prise. Les frappes sont calées automatiquement sur le tempo choisi.",
                        style = MaterialTheme.typography.bodyLarge)
                    LinearProgressIndicator(progress = { sqrt((state.inputLevel / 0.15f).coerceIn(0f, 1f)) },
                        modifier = Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant)
                    Text("Kick · Snare · Hi-hat · Open hat", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                permissionMessage?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                if (!busy && !reviewing && state.uncertainHits.isNotEmpty()) TextButton(onClick = { editingHit = state.uncertainHits.first() }) {
                    Text("${state.uncertainHits.size} frappes à vérifier")
                }
            } else {
                DrumKit(state.ready && !state.analyzing, viewModel::hit, viewModel::openHat,
                    Modifier.fillMaxWidth().aspectRatio(1.12f))
            }
            Text(if (reviewing) "Écoute ta prise, puis valide-la ou recommence."
                else if (state.beatboxMode) "Touche une frappe pour changer l’instrument ou la supprimer."
                else "Maintiens le hi-hat pour l’ouvrir. Le premier tap lance la prise.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            state.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            if (hasNotes && !busy && !reviewing) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    EmoOutlinedButton("Exporter MIDI", {
                        viewModel.suspendAudio()
                        export.launch("drums_${System.currentTimeMillis()}.mid")
                    }, modifier = Modifier.weight(1f))
                    EmoOutlinedButton("Effacer", { clearing = true }, modifier = Modifier.weight(1f))
                }
                EmoButton(target?.let { "Ajouter à « ${it.name} »" } ?: "Envoyer dans la composition", {
                    if (target != null) { send(target.id); onSentToTarget() }
                    else { viewModel.suspendAudio(); sending = true }
                }, modifier = Modifier.fillMaxWidth())
            }
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = { if (reviewing) viewModel.previewGuidedTake() else viewModel.togglePlayback() },
                enabled = (hasNotes || reviewing) && !busy, modifier = Modifier.width(96.dp)) {
                val samePlayback = state.playing && if (reviewing) state.playingLine == state.guidedInstrument else state.playingLine == null
                Text(if (samePlayback) "Arrêter" else if (reviewing) "Écouter la ligne" else if (state.guidedMode) "Tout écouter" else "Écouter", textAlign = TextAlign.Center)
            }
            RecordButton(state.recording, state.ready && !state.analyzing && !reviewing, {
                if (state.recording) viewModel.stopRecording()
                else if (state.beatboxMode) startMicrophone(null) else viewModel.startRecording()
            })
            if (state.beatboxMode && state.guidedMode) Text(state.guidedInstrument.label,
                style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(96.dp))
            else if (state.beatboxMode) TextButton(onClick = { importAudio.launch(arrayOf("audio/*")) }, enabled = !busy,
                modifier = Modifier.width(96.dp)) { Text("Importer") }
            else Text(if (state.recording) "Arrête la prise" else "Enregistrer",
                style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(96.dp))
        }
    }
    if (tempoOpen) Dialog(onDismissRequest = { tempoOpen = false }) {
        Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                TempoCard(state.bpm, { bpm ->
                    viewModel.setBpm(bpm)
                    if (targetProjectId != null) projects.setTempo(targetProjectId, bpm) else projects.rememberTempo(bpm)
                }, { viewModel.align(); tempoOpen = false }, hasNotes, !busy)
                TextButton(onClick = { tempoOpen = false }, modifier = Modifier.align(Alignment.End)) { Text("Fermer") }
            }
        }
    }
    if (sending) SendToProjectSheet(projectState.projects, projects.suggestedProjectName(),
        onSendTo = { id -> sending = false; send(id) },
        onCreateAndSend = { name -> sending = false; send(projects.createProject(name, state.bpm)) },
        onDismiss = { sending = false })
    if (learningOpen) ModalBottomSheet(onDismissRequest = {
        viewModel.suspendAudio(); learningOpen = false
    }, containerColor = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)
            .padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Mes sons", style = MaterialTheme.typography.titleLarge)
            Text("Choisis une percussion, écoute le modèle puis imite-la dix fois. Laisse un petit silence entre chaque son.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            state.learningAdvice?.let { Text(it, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary) }
            if (selectedLearning == null) BeatboxClassifier.detectableInstruments.forEach { instrument ->
                TextButton(onClick = { viewModel.stopLearningPlayback(); selectedLearning = instrument },
                    enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                    Text(instrument.label, modifier = Modifier.weight(1f), textAlign = TextAlign.Start)
                    val count = state.learned[instrument] ?: 0
                    Text(if (count >= 10) "Appris · $count sons" else "$count / 10")
                }
            }
            selectedLearning?.let { instrument ->
                TextButton(onClick = { viewModel.stopLearningPlayback(); selectedLearning = null }, enabled = !busy) {
                    Text("‹ Toutes les percussions")
                }
                Text("${instrument.label} · ${state.learned[instrument] ?: 0} sons appris", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { viewModel.listenReference(instrument) }, enabled = !busy) { Text("Écouter le modèle") }
                    TextButton(onClick = { viewModel.listenLearning(instrument) },
                        enabled = !busy && instrument in state.recordedLearning) {
                        Text(if (state.listeningLearning == instrument) "Arrêter l’écoute" else "Écouter ma prise")
                    }
                }
                if (state.learning == instrument) {
                    Text(if (state.analyzing) "Analyse de tes répétitions…" else "Répète ce son dix fois, puis touche Arrêter. · ${state.positionMs / 1000} s")
                    LinearProgressIndicator(progress = { sqrt((state.inputLevel / 0.15f).coerceIn(0f, 1f)) },
                        modifier = Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant)
                    EmoButton("Arrêter", viewModel::stopRecording, enabled = state.recording, modifier = Modifier.fillMaxWidth())
                } else {
                    EmoButton(if ((state.learned[instrument] ?: 0) > 0) "Recommencer l’apprentissage" else "Enregistrer dix sons",
                        { startMicrophone(instrument) }, enabled = state.ready && !busy, modifier = Modifier.fillMaxWidth())
                }
                Text("Recommencer remplace uniquement cette percussion après dix sons détectés. Ta prise vocale est conservée sur cet appareil pour la réécoute.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            permissionMessage?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            TextButton(onClick = { viewModel.suspendAudio(); learningOpen = false }, modifier = Modifier.align(Alignment.End)) { Text("Fermer") }
        }
    }
    editingHit?.let { id ->
        val hit = state.hits.firstOrNull { it.id == id }
        if (hit != null) AlertDialog(onDismissRequest = { editingHit = null }, title = { Text("Quelle percussion ?") },
            text = { Column { DrumInstrument.entries.forEach { instrument ->
                TextButton(onClick = { viewModel.correctHit(id, instrument); editingHit = null }, modifier = Modifier.fillMaxWidth()) {
                    Text("${instrument.label} · ${instrument.midiName}",
                        color = if (instrument == hit.instrument) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                }
            } } },
            confirmButton = { TextButton(onClick = { editingHit = null }) { Text("Fermer") } },
            dismissButton = { TextButton(onClick = { viewModel.deleteHit(id); editingHit = null }) { Text("Supprimer la frappe") } })
    }
    if (clearing) AlertDialog(onDismissRequest = { clearing = false },
        title = { Text("Effacer ce rythme ?") }, text = { Text("Les frappes de cette prise seront supprimées.") },
        confirmButton = { TextButton(onClick = { viewModel.clear(); clearing = false }) { Text("Effacer") } },
        dismissButton = { TextButton(onClick = { clearing = false }) { Text("Annuler") } })
}


/** Le parcours garde une seule action principale : enregistrer, puis valider la prise sélectionnée. */
@Composable
private fun GuidedBeatboxCard(state: DrumsUiState, choose: (DrumInstrument) -> Unit, listen: () -> Unit,
                              validate: () -> Unit, redo: () -> Unit) {
    val busy = state.recording || state.analyzing
    val reviewing = state.guidedDraft.isNotEmpty()
    EmoCard {
        val order = listOf(DrumInstrument.SNARE, DrumInstrument.KICK, DrumInstrument.CLOSED_HAT, DrumInstrument.OPEN_HAT)
        Text("Snare → Kick → Hi-hat", style = MaterialTheme.typography.titleMedium)
        Text("Suis l’ordre proposé ou choisis ta percussion.", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        order.chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { instrument ->
                    FilterChip(selected = state.guidedInstrument == instrument, onClick = { choose(instrument) },
                        enabled = !busy && !reviewing, modifier = Modifier.weight(1f),
                        label = { Text(instrument.label + if (instrument in state.guidedDone) " · validé" else "") },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                            selectedLabelColor = MaterialTheme.colorScheme.primary))
                }
            }
        }
        Text(when {
            state.countIn != null -> "Prêt ? ${state.countIn}"
            state.analyzing -> "Analyse de ta prise…"
            state.recording -> "Fais tes ${state.guidedInstrument.label} · temps ${(state.positionMs / (60000.0 / state.bpm)).toInt() % 4 + 1}"
            reviewing -> "${state.guidedDraft.size} frappes de ${state.guidedInstrument.label} à valider"
            else -> "À toi : ${state.guidedInstrument.label}"
        }, style = MaterialTheme.typography.bodyLarge)
        if (state.recording) LinearProgressIndicator(progress = { sqrt((state.inputLevel / 0.15f).coerceIn(0f, 1f)) },
            modifier = Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.primary,
            trackColor = MaterialTheme.colorScheme.surfaceVariant)
        val line = if (reviewing) state.guidedInstrument else
            state.lastGuidedInstrument?.takeIf { kind -> state.hits.any { it.instrument == kind } }
                ?: state.guidedInstrument.takeIf { kind -> state.hits.any { it.instrument == kind } }
        if (line != null) EmoOutlinedButton(
            if (state.playing && state.playingLine == line) "Arrêter la ligne" else "Écouter la ligne ${line.label}",
            listen, enabled = !busy, modifier = Modifier.fillMaxWidth())
        if (reviewing) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                EmoOutlinedButton("Refaire", redo, modifier = Modifier.weight(1f))
                EmoButton("Valider", validate, modifier = Modifier.weight(1f))
            }
            Text("La validation remplace uniquement la piste ${state.guidedInstrument.label}.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else Text("Touche le bouton rouge. Après les quatre temps, fais seulement cette percussion, puis arrête. Le métronome continue pendant la prise. Les sons proches sont acceptés avec plus de tolérance.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (listOf(DrumInstrument.SNARE, DrumInstrument.KICK, DrumInstrument.CLOSED_HAT).all { it in state.guidedDone }) {
            Text("Tes trois pistes sont prêtes. Tu peux écouter l’ensemble ou reprendre une percussion.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
        }
    }
}

private fun Context.beatboxActivity(): Activity? {
    var current = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}
