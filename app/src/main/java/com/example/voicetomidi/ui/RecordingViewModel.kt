package com.example.voicetomidi.ui

import com.example.voicetomidi.audio.TempoPlayer
import com.example.voicetomidi.project.BackingTake
import com.example.voicetomidi.project.DEFAULT_PROJECT_BPM
import com.example.voicetomidi.project.scaleTime
import android.os.SystemClock
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.voicetomidi.audio.AudioCaptureManager
import com.example.voicetomidi.audio.AudioSource
import com.example.voicetomidi.audio.DecodedAudio
import com.example.voicetomidi.audio.DemoScenario
import com.example.voicetomidi.audio.FileAudioSource
import com.example.voicetomidi.audio.Metronome
import com.example.voicetomidi.audio.SyntheticVoiceSource
import com.example.voicetomidi.audio.TakeDiagnostics
import com.example.voicetomidi.midi.MidiFileWriter
import com.example.voicetomidi.notes.AnalysisSteps
import com.example.voicetomidi.notes.Chord
import com.example.voicetomidi.notes.DetectedKey
import com.example.voicetomidi.notes.MAX_CHORD_SIZE
import com.example.voicetomidi.notes.MelodyAnalyzer
import com.example.voicetomidi.notes.NoteEvent
import com.example.voicetomidi.notes.PitchBendEvent
import com.example.voicetomidi.notes.RawPitchFrame
import com.example.voicetomidi.notes.Scale
import com.example.voicetomidi.notes.ScaleConstraint
import com.example.voicetomidi.notes.TapSegment
import com.example.voicetomidi.notes.afterRemoving
import com.example.voicetomidi.notes.buildPitchBendCurve
import com.example.voicetomidi.notes.chordPitches
import com.example.voicetomidi.notes.frenchNoteName
import com.example.voicetomidi.notes.frequencyToMidiNote
import com.example.voicetomidi.notes.snapMelodyToBeatGrid
import com.example.voicetomidi.notes.canTransposeOctaves
import com.example.voicetomidi.notes.transposeOctaves
import com.example.voicetomidi.notes.withChords
import com.example.voicetomidi.notes.withUniformVelocity
import java.util.Collections
import kotlin.math.log2
import com.example.voicetomidi.pipeline.VoiceToMidiPipeline
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class RecordingUiState(
    val isRecording: Boolean = false,
    /** Vrai brièvement après l'arrêt, pendant que l'analyse (MelodyAnalyzer) calcule les notes finales. */
    val isRefining: Boolean = false,
    val currentNoteName: String? = null,
    val currentFrequencyHz: Float? = null,
    /** Note stabilisée par le NoteSegmenter (confirmée), pour un affichage visuel stable. */
    val currentTrackedMidiNote: Int? = null,
    /** Intensité normalisée [0, 1] de la note tenue, pour une jauge visuelle. */
    val currentIntensity: Float = 0f,
    val completedNotes: List<NoteEvent> = emptyList(),
    val backingProjectId: Long? = null,
    /** Message si la capture a échoué (micro indisponible, etc.) ; effacé au prochain démarrage. */
    val errorMessage: String? = null,
    /**
     * Tempo du projet FL Studio, s'il a été donné avant la prise. Il déclenche
     * un décompte de [COUNT_IN_BEATS] clics avant de chanter, ce qui place les
     * temps dans l'enregistrement : la quantification n'a de sens qu'avec lui.
     */
    val projectBpm: Int? = null,
    /** Garde le métronome pendant toute la prise (sinon : décompte seul). */
    val isMetronomeEnabled: Boolean = false,
    /** Temps du décompte en cours (1 à [COUNT_IN_BEATS]), ou null hors décompte. */
    val countInBeat: Int? = null,
    /** Cale les notes sur les doubles-croches de [projectBpm] à l'export. */
    val isQuantizeEnabled: Boolean = true,
    /** Préserve le vibrato/l'imprécision de la voix à l'export via des messages MIDI Pitch Bend. */
    val isPitchBendEnabled: Boolean = false,
    /** Option "Rendre plus juste" : recentre une voix qui chante entre deux notes ou qui dérive. */
    val isPitchCorrectionEnabled: Boolean = false,
    /** Option "Gamme de mon projet" : null = automatique (rien d'imposé). */
    val projectScale: ScaleConstraint? = null,
    /** Tempo écrit dans le MIDI exporté (demandé à l'export, pré-rempli avec [projectBpm]). */
    val exportBpm: Int = MidiFileWriter.DEFAULT_BPM,
    /** Vrai tant que l'utilisateur maintient le gros bouton "note". */
    val isHolding: Boolean = false,
    /** Nombre de notes marquées au bouton pendant la prise en cours. */
    val heldNoteCount: Int = 0,
    /** Courbe de hauteur des [TRAIL_WINDOW_MS] dernières ms, pour l'affichage en direct. */
    val pitchTrail: List<TrailPoint> = emptyList(),
    /** Tonalité détectée sur la dernière prise (ex: "Do majeur"), ou null. */
    val detectedKeyName: String? = null,
    /**
     * Courbe de toute la dernière prise, donnée une fois l'analyse finie : la
     * courbe se dézoome alors pour montrer la mélodie en entier. Null pendant
     * la prise, ou si rien n'a été chanté.
     */
    val takeTrail: List<TrailPoint>? = null,
    /**
     * Accords ajoutés à la main : index d'une note de [completedNotes] → son accord
     * (2 à [MAX_CHORD_SIZE] notes, et sa couleur). Une note absente n'a pas d'accord.
     */
    val chords: Map<Int, Chord> = emptyMap(),
    /** Gamme dans laquelle les accords sont construits (celle du projet, sinon la tonalité détectée). */
    val chordScale: ScaleConstraint? = null,
    /** Position de l'écoute au piano, sur la timeline de la prise (ms), ou null si rien ne joue. */
    val playbackPositionMs: Long? = null,
    val loopEnabled: Boolean = false,
    /** Curseur de lecture posé par l'utilisateur (ms dans la prise), ou null = début de la mélodie. */
    val cursorMs: Long? = null
)

/** Bornes d'amplitude RMS utilisées pour normaliser la jauge visuelle (cohérent avec NoteSegmenter). */
private const val MIN_GAUGE_AMPLITUDE = 0.01f
private const val MAX_GAUGE_AMPLITUDE = 0.5f

/** En dessous, la mesure YIN est trop douteuse pour être tracée (évite les pics parasites). */
private const val TRAIL_MIN_CONFIDENCE = 0.5f

/**
 * Gamme des accords : celle choisie pour le projet si c'est une gamme de 7 notes
 * (majeure ou mineure), sinon la tonalité détectée, même peu sûre (un accord
 * dans une tonalité approximative sonne mieux qu'un accord majeur partout).
 */
private fun chordScaleFor(projectScale: ScaleConstraint?, key: DetectedKey?): ScaleConstraint? = when {
    projectScale != null && projectScale.scale.semitoneSteps.size == 7 -> projectScale
    key != null -> ScaleConstraint(if (key.isMinor) Scale.NATURAL_MINOR else Scale.MAJOR, key.tonicPitchClass)
    else -> null
}

/** Confiance minimale pour afficher la tonalité détectée à l'utilisateur. */
private const val MIN_KEY_CONFIDENCE_TO_SHOW = 0.6

const val MIN_EXPORT_BPM = 40
const val MAX_EXPORT_BPM = 300

/** Clics de décompte avant de chanter quand un tempo est donné. */
const val COUNT_IN_BEATS = 4

/** En dessous, un appui sur le bouton est un effleurement, pas une note. */
private const val MIN_TAP_MS = 80L

/** Rafraîchissement maximal de l'affichage en direct (~30 images/s). */
private const val UI_REFRESH_MS = 33L
private const val COUNT_IN_REFRESH_MS = 20L
private const val LAG_TAG = "VoiceToMidiLag"

/** L'écoute démarre un peu avant la 1re note, pour ne pas la couper. */
private const val PREVIEW_LEAD_IN_MS = 150L

/** Note jouée seule dans la roue des notes : assez longue pour être reconnue, assez forte pour être entendue. */
private const val AUDITION_NOTE_MS = 700L
private const val AUDITION_VELOCITY = 100

/** Accord joué quand on tourne la molette : un peu plus long qu'une note, pour l'entendre sonner. */
private const val AUDITION_CHORD_MS = 1200L

/** Valeur de pitch bend « pas de déviation ». */
private const val PITCH_BEND_CENTER = 8192

/** Point de courbe d'une frame : hauteur en demi-tons MIDI, ou null si la hauteur n'est pas fiable. */
private fun trailPoint(timestampMs: Long, frequencyHz: Float, confidence: Float, isHeld: Boolean) = TrailPoint(
    timestampMs = timestampMs,
    semitones = if (confidence >= TRAIL_MIN_CONFIDENCE && frequencyHz > 0f) 69 + 12 * log2(frequencyHz / 440f) else null,
    isHeld = isHeld
)

/** Courbe de toute une prise (pour la vue d'ensemble), ou null si aucune hauteur fiable. */
private fun buildTakeTrail(frames: List<RawPitchFrame>, taps: List<TapSegment>): List<TrailPoint>? {
    val points = frames.map { f ->
        trailPoint(f.timestampMs, f.frequencyHz, f.confidence, isHeld = taps.any { f.timestampMs in it.startMs..it.endMs })
    }
    return points.takeIf { list -> list.any { it.semitones != null } }
}

private fun amplitudeToIntensity(rms: Float): Float {
    val clamped = rms.coerceIn(MIN_GAUGE_AMPLITUDE, MAX_GAUGE_AMPLITUDE)
    return (clamped - MIN_GAUGE_AMPLITUDE) / (MAX_GAUGE_AMPLITUDE - MIN_GAUGE_AMPLITUDE)
}

class RecordingViewModel : ViewModel() {

    private var pipeline: VoiceToMidiPipeline? = null
    private var captureJob: Job? = null

    // Historique brut de la session en cours, analysé en entier à l'arrêt (MelodyAnalyzer).
    // Voir NoteSegmenter (temps réel, hystérésis) vs MelodyAnalyzer (post-traitement).
    // Rempli par le fil de traitement du son, lu par le fil de l'interface : synchronisé.
    private val rawFrameLog: MutableList<RawPitchFrame> = Collections.synchronizedList(mutableListOf())

    // Appuis sur le gros bouton, sur la timeline audio (timestamps des frames, pas l'horloge
    // murale) : c'est ce qui permet de les comparer aux frames, même en démo accélérée.
    private val tapSegments = mutableListOf<TapSegment>()
    @Volatile
    private var holdStartMs: Long? = null
    @Volatile
    private var lastFrameTimestampMs = 0L

    // Horloge des appuis. Le son arrive par paquets, en retard sur le temps réel
    // (~300 ms mesurés sur une Galaxy Tab A8) : dater un appui avec "la dernière
    // frame analysée" le plaçait d'autant trop tôt dans l'enregistrement. On garde
    // plutôt l'ancre la plus fraîche observée : temps audio de fin de frame moins
    // instant de réception (× vitesse de lecture). Un appui à l'instant P
    // correspond alors au temps audio ancre + P × vitesse.
    @Volatile
    private var clockAnchorMs = Double.NEGATIVE_INFINITY
    private var clockSpeed = 1f
    private var clockWindowMs = 0.0

    private var clockSource: AudioSource? = null

    /**
     * Position, dans l'enregistrement, de l'instant présent. De préférence
     * l'horloge du micro lui-même (exacte, latence matérielle comprise) ; à
     * défaut (démo, fichier, appareil qui ne la fournit pas), l'ancre estimée.
     */
    private fun audioNowMs(): Long {
        clockSource?.audioPositionMsAt(System.nanoTime())?.let { return maxOf(it, 0L) }
        if (clockAnchorMs == Double.NEGATIVE_INFINITY) return lastFrameTimestampMs
        val now = clockAnchorMs + SystemClock.elapsedRealtime() * clockSpeed.toDouble()
        return maxOf(now.toLong(), 0L)
    }
    private val trail = ArrayDeque<TrailPoint>()

    // Frames recentrées sur les notes finales (vibrato seul), pour le pitch bend à l'export.
    private var vibratoFrames: List<RawPitchFrame> = emptyList()

    // Dernière prise analysée, pour la ré-analyser si l'option "Rendre plus juste" change.
    private var lastTakeFrames: List<RawPitchFrame> = emptyList()
    private var lastTakeTaps: List<TapSegment> = emptyList()

    private var metronome: Metronome? = null

    // Position du 1er temps après le décompte dans la dernière prise (ms) : le MIDI
    // exporté commence là, sur le temps, et la quantification se cale dessus.
    private var beatOriginMs = 0L

    /** Dossier où chaque prise au micro est sauvegardée (son brut + mesures), ou null pour ne rien garder. */
    var diagnosticsDir: File? = null

    /** Dossier temporaire où écrire le MIDI à écouter (le synthé d'Android lit un fichier). */
    var previewDir: File? = null

    private var previewPlayer: TempoPlayer? = null
    private var takeBpm = DEFAULT_PROJECT_BPM
    private var previewJob: Job? = null

    // Note jouée seule au piano pendant qu'on fait défiler la roue des notes.
    private var auditionPlayer: TempoPlayer? = null

    // Lecture en cours quand l'utilisateur a commencé à faire glisser le curseur : elle reprend au lâcher.
    private var resumeAfterScrub = false

    // Chaque note de completedNotes telle que l'analyse l'a trouvée (même ordre). Le vibrato
    // exporté est mesuré par rapport à elle : une note corrigée à la main garde son vibrato
    // au lieu d'être tirée vers la hauteur chantée, et une note déplacée ou étirée emporte
    // le vibrato chanté à son instant d'origine.
    private var analyzedNotes: List<NoteEvent> = emptyList()

    private val _uiState = MutableStateFlow(RecordingUiState())
    val uiState: StateFlow<RecordingUiState> = _uiState.asStateFlow()

    /** Capture réelle au micro (nécessite la permission RECORD_AUDIO). */
    var backingProvider: (() -> BackingTake?)? = null

    fun startRecording() = start(AudioCaptureManager(), backingProvider?.invoke())

    /**
     * Rejoue un [DemoScenario] à la place du micro — pour tester tout le
     * pipeline (clavier, export) sans chanter, ex. dans un lieu où on ne peut
     * pas faire de bruit. Aucune permission requise.
     */
    fun startDemo(scenario: DemoScenario = DemoScenario.STANDARD, backing: BackingTake? = null) = start(SyntheticVoiceSource(scenario = scenario), backing)

    /**
     * Importe un fichier audio (ex: une prise du Dictaphone de l'iPhone) et
     * l'analyse comme une prise au micro. [decode] tourne hors du thread principal.
     */
    fun importAudio(decode: () -> DecodedAudio) {
        if (captureJob != null || _uiState.value.isRefining) return
        viewModelScope.launch {
            _uiState.update { it.copy(isRefining = true, errorMessage = null) }
            val audio = try {
                withContext(Dispatchers.IO) { decode() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(isRefining = false, errorMessage = "Impossible de lire ce fichier : ${e.message}") }
                return@launch
            }
            _uiState.update { it.copy(isRefining = false) }
            start(FileAudioSource(audio))
        }
    }

    private fun start(source: AudioSource, backing: BackingTake? = null) {
        if (captureJob != null) return
        auditionPlayer?.stop(); auditionPlayer = null
        stopPreview()
        rawFrameLog.clear()
        tapSegments.clear()
        holdStartMs = null
        lastFrameTimestampMs = 0L
        clockAnchorMs = Double.NEGATIVE_INFINITY
        clockSpeed = source.playbackSpeed
        clockSource = source
        clockWindowMs = VoiceToMidiPipeline.WINDOW_SIZE * 1000.0 / source.sampleRate
        trail.clear()
        // Seules les vraies prises au micro sont gardées : la démo est connue d'avance.
        val takeDiagnostics = if (source is AudioCaptureManager && diagnosticsDir != null) TakeDiagnostics(source.sampleRate) else null
        val newPipeline = VoiceToMidiPipeline(audioSource = source, rawAudioSink = takeDiagnostics?.let { it::append })
        pipeline = newPipeline
        _uiState.update {
            RecordingUiState(
                isRecording = true,
                completedNotes = it.completedNotes,
                projectBpm = backing?.bpm ?: it.projectBpm,
                backingProjectId = backing?.projectId,
                isMetronomeEnabled = it.isMetronomeEnabled,
                isQuantizeEnabled = it.isQuantizeEnabled,
                loopEnabled = it.loopEnabled,
                isPitchBendEnabled = it.isPitchBendEnabled,
                isPitchCorrectionEnabled = it.isPitchCorrectionEnabled,
                projectScale = it.projectScale,
                exportBpm = backing?.bpm ?: it.exportBpm
            )
        }

        // Tempo donné : décompte (et métronome si demandé), joué en même temps que le micro
        // tourne. Seulement au micro : un fichier importé ou la démo ont leur propre rythme.
        beatOriginMs = 0L
        takeBpm = _uiState.value.projectBpm ?: _uiState.value.exportBpm
        val bpm = _uiState.value.projectBpm
        val click = if (backing == null && bpm != null && source is AudioCaptureManager) Metronome() else null
        metronome = click
        if (click != null && bpm != null) {
            val keepClicking = _uiState.value.isMetronomeEnabled
            viewModelScope.launch(Dispatchers.Default) { click.play(bpm, COUNT_IN_BEATS, keepClicking) }
            viewModelScope.launch {
                while (metronome === click) {
                    val beat = click.beatAt(System.nanoTime())
                    if (beat >= COUNT_IN_BEATS) break
                    _uiState.update { it.copy(countInBeat = if (beat < 0) null else COUNT_IN_BEATS - beat) }
                    delay(COUNT_IN_REFRESH_MS)
                }
                _uiState.update { it.copy(countInBeat = null) }
            }
        }

        captureJob = viewModelScope.launch {
            try {
                // Le traitement de chaque frame se fait hors du fil de l'interface, et
                // l'écran n'est rafraîchi qu'au plus toutes les [UI_REFRESH_MS] avec
                // l'état le plus récent : avant, ~86 mises à jour par seconde sur le fil
                // principal s'accumulaient en file d'attente, et la courbe affichait la
                // voix avec un retard croissant.
                var lastUiRefresh = 0L
                var lagSum = 0.0
                var lagCount = 0
                var lastLagLog = SystemClock.elapsedRealtime()
                withContext(Dispatchers.Default) { newPipeline.run().collect { frame ->
                    if (backing != null) beatOriginMs = -backing.offsetMs(source.audioPositionMsAt(backing.nanoTime))
                    if (click != null) source.audioPositionMsAt(click.beatNanoTime(COUNT_IN_BEATS))?.let {
                        beatOriginMs = it.coerceAtLeast(0L)
                    }
                    rawFrameLog.add(
                        RawPitchFrame(
                            timestampMs = frame.timestampMs,
                            frequencyHz = frame.pitch.frequencyHz,
                            confidence = frame.pitch.confidence,
                            rmsAmplitude = frame.rmsAmplitude
                        )
                    )
                    lastFrameTimestampMs = frame.timestampMs
                    val anchor = frame.timestampMs + clockWindowMs - SystemClock.elapsedRealtime() * clockSpeed.toDouble()
                    if (anchor > clockAnchorMs) clockAnchorMs = anchor
                    val voiced = frame.pitch.confidence > 0f
                    trail.addLast(trailPoint(frame.timestampMs, frame.pitch.frequencyHz, frame.pitch.confidence, isHeld = holdStartMs != null))
                    while (trail.first().timestampMs < frame.timestampMs - TRAIL_WINDOW_MS) trail.removeFirst()

                    val now = SystemClock.elapsedRealtime()
                    lagSum += audioNowMs() - (frame.timestampMs + clockWindowMs)
                    lagCount++
                    if (now - lastLagLog >= 2000) {
                        Log.d(LAG_TAG, "retard de traitement moyen : ${(lagSum / lagCount).toInt()} ms")
                        lagSum = 0.0
                        lagCount = 0
                        lastLagLog = now
                    }
                    if (frame.completedNote == null && now - lastUiRefresh < UI_REFRESH_MS) return@collect
                    lastUiRefresh = now

                    val trailSnapshot = trail.toList()
                    _uiState.update { current ->
                        current.copy(
                            currentNoteName = if (voiced) frenchNoteName(frequencyToMidiNote(frame.pitch.frequencyHz)) else null,
                            currentFrequencyHz = if (voiced) frame.pitch.frequencyHz else null,
                            currentTrackedMidiNote = frame.trackedNote,
                            currentIntensity = if (frame.trackedNote != null) amplitudeToIntensity(frame.rmsAmplitude) else 0f,
                            pitchTrail = trailSnapshot,
                            completedNotes = frame.completedNote?.let { current.completedNotes + listOf(it).withUniformVelocity() }
                                ?: current.completedNotes
                        )
                    }
                } }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Ex: AudioRecord indisponible (micro pris par une autre appli), erreur
                // matérielle... On informe l'UI au lieu de laisser planter l'app.
                _uiState.update { it.copy(errorMessage = e.message ?: "Erreur pendant la capture audio") }
            }

            // Bouton encore maintenu au moment de l'arrêt : la note se termine là.
            closeHeldNote()

            if (backing != null) {
                // L'origine négative garde les silences avant la voix dans la timeline du projet.
                beatOriginMs = -backing.offsetMs(source.audioPositionMsAt(backing.nanoTime))
            }
            if (click != null) {
                click.stop()
                // Instant où le 1er temps après le décompte a été entendu, placé dans
                // l'enregistrement par l'horloge du micro (les deux latences comprises).
                beatOriginMs = source.audioPositionMsAt(click.beatNanoTime(COUNT_IN_BEATS))?.coerceAtLeast(0L) ?: 0L
                metronome = null
            }

            _uiState.update {
                it.copy(
                    isRecording = false,
                    isRefining = true,
                    isHolding = false,
                    countInBeat = null,
                    currentNoteName = null,
                    currentFrequencyHz = null,
                    currentTrackedMidiNote = null,
                    currentIntensity = 0f
                )
            }

            // Recalcule les notes finales hors-ligne sur toute la session (justesse, découpage,
            // tonalité, correction) : remplace la liste temps réel par une version propre,
            // utilisée aussi bien pour l'historique affiché que pour l'export MIDI.
            val frames = synchronized(rawFrameLog) { rawFrameLog.toList() }
            val taps = tapSegments.toList()
            lastTakeFrames = frames
            lastTakeTaps = taps
            val analysis = withContext(Dispatchers.Default) {
                try {
                    analyzer().analyze(frames, taps)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    _uiState.update { it.copy(errorMessage = "Échec de l'analyse des notes : ${e.message}") }
                    null
                }
            }
            vibratoFrames = analysis?.vibratoFrames ?: emptyList()
            analyzedNotes = analysis?.notes ?: emptyList()
            val takeTrail = withContext(Dispatchers.Default) { buildTakeTrail(frames, taps) }
            val dir = diagnosticsDir
            if (takeDiagnostics != null && dir != null) {
                withContext(Dispatchers.IO) {
                    try {
                        takeDiagnostics.save(dir, frames, taps, analysis?.notes ?: emptyList())
                    } catch (e: Exception) {
                        // Le diagnostic ne doit jamais empêcher d'utiliser la prise.
                    }
                }
            }
            _uiState.update {
                it.copy(
                    isRefining = false,
                    completedNotes = analysis?.notes?.withUniformVelocity() ?: emptyList(),
                    takeTrail = takeTrail,
                    cursorMs = null,
                    errorMessage = if (analysis?.inputTooQuiet == true) {
                        "Je n'ai rien entendu : le son capté est trop faible. Vérifie que le micro est bien actif et chante plus près."
                    } else {
                        it.errorMessage
                    },
                    // Sous ce seuil (ex: 2-3 notes), afficher une tonalité serait trompeur.
                    detectedKeyName = analysis?.key?.takeIf { key -> key.confidence >= MIN_KEY_CONFIDENCE_TO_SHOW }?.displayName,
                    chords = emptyMap(),
                    chordScale = chordScaleFor(it.projectScale, analysis?.key)
                )
            }

            captureJob = null
        }
    }

    fun stopRecording() {
        pipeline?.stop()
    }

    /**
     * Début d'une note marquée au bouton. Si rien n'enregistre encore, l'appui
     * lance l'enregistrement : un seul geste suffit pour commencer à chanter.
     */
    fun onHoldStart() {
        if (_uiState.value.isRefining) return
        if (captureJob == null) startRecording()
        holdStartMs = audioNowMs()
        _uiState.update { it.copy(isHolding = true) }
    }

    /** Fin de la note marquée au bouton. */
    fun onHoldEnd() {
        closeHeldNote()
        _uiState.update { it.copy(isHolding = false, heldNoteCount = tapSegments.size) }
    }

    private fun closeHeldNote() {
        val start = holdStartMs ?: return
        holdStartMs = null
        val end = audioNowMs()
        // Appui très bref (ex : celui qui lance l'enregistrement) : ce n'est pas une note.
        if (end - start >= MIN_TAP_MS) tapSegments += TapSegment(start, end)
    }

    fun clearNotes() {
        stopPreview()
        rawFrameLog.clear()
        vibratoFrames = emptyList()
        analyzedNotes = emptyList()
        _uiState.update {
            it.copy(
                completedNotes = emptyList(),
                chords = emptyMap(),
                detectedKeyName = null,
                heldNoteCount = 0,
                pitchTrail = emptyList(),
                takeTrail = null,
                backingProjectId = null,
                cursorMs = null
            )
        }
    }

    fun toggleQuantize() {
        val playing = previewPlayer != null
        stopPreview()
        _uiState.update { it.copy(isQuantizeEnabled = !it.isQuantizeEnabled) }
        if (playing) togglePreview()
    }

    private fun analyzer() = MelodyAnalyzer(
        steps = if (_uiState.value.isPitchCorrectionEnabled) AnalysisSteps.CORRECTED else AnalysisSteps.AS_SUNG,
        scale = _uiState.value.projectScale
    )

    /** Active/désactive "Rendre plus juste" (la dernière prise est ré-analysée aussitôt). */
    fun togglePitchCorrection() {
        if (_uiState.value.isRecording || _uiState.value.isRefining) return
        _uiState.update { it.copy(isPitchCorrectionEnabled = !it.isPitchCorrectionEnabled) }
        reanalyzeLastTake()
    }

    /** Choisit la gamme du projet (null = automatique) ; la dernière prise est ré-analysée aussitôt. */
    fun setProjectScale(scale: ScaleConstraint?) {
        if (_uiState.value.isRecording || _uiState.value.isRefining) return
        _uiState.update { it.copy(projectScale = scale) }
        reanalyzeLastTake()
    }

    /** Ré-analyse la dernière prise avec les options actuelles, pour comparer sans rechanter. */
    private fun reanalyzeLastTake() {
        val frames = lastTakeFrames
        if (frames.isEmpty()) return
        val taps = lastTakeTaps
        stopPreview()
        viewModelScope.launch {
            _uiState.update { it.copy(isRefining = true) }
            val analysis = withContext(Dispatchers.Default) { analyzer().analyze(frames, taps) }
            vibratoFrames = analysis.vibratoFrames
            analyzedNotes = analysis.notes
            _uiState.update {
                it.copy(
                    isRefining = false,
                    completedNotes = analysis.notes.withUniformVelocity(),
                    detectedKeyName = analysis.key?.takeIf { key -> key.confidence >= MIN_KEY_CONFIDENCE_TO_SHOW }?.displayName,
                    // Les notes ont pu changer de nombre : les accords repartent de zéro.
                    chords = emptyMap(),
                    chordScale = chordScaleFor(it.projectScale, analysis.key)
                )
            }
        }
    }

    fun setExportBpm(bpm: Int) {
        _uiState.update { it.copy(exportBpm = bpm.coerceIn(MIN_EXPORT_BPM, MAX_EXPORT_BPM)) }
    }

    fun togglePitchBend() {
        _uiState.update { it.copy(isPitchBendEnabled = !it.isPitchBendEnabled) }
    }

    /** Tempo du projet donné avant la prise (null = aucun décompte ; le calage utilise le tempo de la prise). */
    fun setProjectBpm(bpm: Int?) {
        if (_uiState.value.isRecording || _uiState.value.isRefining) return
        val chosen = bpm?.coerceIn(MIN_EXPORT_BPM, MAX_EXPORT_BPM)
        previewPlayer?.setTempo(chosen ?: takeBpm)
        _uiState.update {
            it.copy(
                projectBpm = chosen,
                exportBpm = chosen ?: it.exportBpm,
                isMetronomeEnabled = it.isMetronomeEnabled && bpm != null,
                isQuantizeEnabled = it.isQuantizeEnabled
            )
        }
    }

    fun toggleMetronome() {
        _uiState.update { it.copy(isMetronomeEnabled = !it.isMetronomeEnabled && it.projectBpm != null) }
    }

    /** Le dessin utilise le temps de la prise originale, même quand son écoute change de BPM. */
    fun gridBpm(): Int = if (_uiState.value.isRecording || _uiState.value.takeTrail != null) takeBpm
        else _uiState.value.projectBpm ?: _uiState.value.exportBpm

    fun gridOriginMs(): Long = beatOriginMs

    /** Notes telles qu'écrites dans le MIDI, avec l'index de chacune dans completedNotes. */
    private class ExportedNotes(val kept: List<Int>, val originalNotes: List<NoteEvent>, val outputNotes: List<NoteEvent>)

    private fun exportedNotes(state: RecordingUiState): ExportedNotes {
        // Après un décompte, le MIDI commence sur le 1er temps : ce qui précède
        // (le décompte) est coupé, et le reste est décalé d'autant.
        val origin = beatOriginMs
        val kept = state.completedNotes.indices.filter { state.completedNotes[it].endTimeMs > origin }
        val originalNotes = kept.map { state.completedNotes[it] }
        val alignedNotes = originalNotes.map {
            it.copy(startTimeMs = (it.startTimeMs - origin).coerceAtLeast(0L), endTimeMs = it.endTimeMs - origin)
        }

        // Le MIDI est écrit au tempo du projet de l'utilisateur : importé dans un
        // projet FL Studio à ce même tempo, chaque note tombe à son instant réel.
        // Sans décompte, le zéro de la prise sert d'origine à la grille affichée.
        val quantizeOn = state.isQuantizeEnabled
        val tempo = state.projectBpm ?: takeBpm
        val timedNotes = alignedNotes.map { note ->
            val start = scaleTime(note.startTimeMs, takeBpm, tempo)
            note.copy(startTimeMs = start, endTimeMs = scaleTime(note.endTimeMs, takeBpm, tempo).coerceAtLeast(start + 1))
        }
        val outputNotes = if (quantizeOn) snapMelodyToBeatGrid(timedNotes, tempo) else timedNotes
        return ExportedNotes(kept, originalNotes, outputNotes)
    }

    /** Affiche le calage sur le piano roll en gardant le repère temporel de la voix originale. */
    fun notesForDisplay(): List<NoteEvent> {
        val state = _uiState.value
        if (state.isRecording || state.isRefining) return if (state.isQuantizeEnabled)
            snapMelodyToBeatGrid(state.completedNotes, takeBpm, beatOriginMs) else state.completedNotes
        val exported = exportedNotes(state)
        val tempo = state.projectBpm ?: takeBpm
        val corrected = exported.kept.zip(exported.outputNotes).associate { (index, note) ->
            index to note.copy(
                startTimeMs = beatOriginMs + scaleTime(note.startTimeMs, tempo, takeBpm),
                endTimeMs = beatOriginMs + scaleTime(note.endTimeMs, tempo, takeBpm)
            )
        }
        return state.completedNotes.mapIndexed { index, note -> corrected[index] ?: note }
    }

    /**
     * La mélodie à envoyer dans la composition : les notes exportées, avec les
     * mêmes options. Sans tempo de projet, rien ne cale la prise sur un temps :
     * elle commence alors à sa 1re note plutôt qu'après un silence.
     */
    fun melodyForComposition(): List<NoteEvent> {
        val state = _uiState.value
        val exported = exportedNotes(state)
        val notes = withChords(exported.outputNotes, exportedChords(state, exported.kept), state.chordScale)
        if (notes.isEmpty() || state.projectBpm != null) return notes
        val shift = notes.minOf { it.startTimeMs }
        return notes.map { it.copy(startTimeMs = it.startTimeMs - shift, endTimeMs = it.endTimeMs - shift) }
    }

    /** Les accords, renumérotés comme les notes exportées (celles d'avant le 1er temps sont retirées). */
    private fun exportedChords(state: RecordingUiState, kept: List<Int>): Map<Int, Chord> =
        kept.withIndex().mapNotNull { (i, index) -> state.chords[index]?.let { i to it } }.toMap()

    fun buildMidiFile(): ByteArray {
        val state = _uiState.value
        val rendered = renderedMelody(state, exportedNotes(state))
        return MidiFileWriter(beatsPerMinute = state.exportBpm).write(rendered.notes, rendered.pitchBends)
    }

    /** Ce qui est joué : la mélodie avec ses accords, et le vibrato (pitch bend) à appliquer. */
    private class RenderedMelody(val notes: List<NoteEvent>, val pitchBends: List<PitchBendEvent>)

    /**
     * La mélodie telle qu'elle est exportée et écoutée (mêmes notes, mêmes
     * accords, même vibrato), aux temps de [exported].
     */
    private fun renderedMelody(state: RecordingUiState, exported: ExportedNotes): RenderedMelody {
        val kept = exported.kept
        val originalNotes = exported.originalNotes
        val outputNotes = exported.outputNotes
        val chords = exportedChords(state, kept)

        val pitchBends = if (state.isPitchBendEnabled) {
            // Le vibrato est mesuré autour de la hauteur trouvée par l'analyse, puis appliqué
            // tel quel : sur une note corrigée à la main, il s'applique à la nouvelle note.
            // Les frames sont cherchées à l'instant chanté (note d'origine), puis étalées
            // sur la note telle qu'elle est maintenant (déplacée, étirée, quantifiée).
            val analyzed = kept.mapIndexed { i, index -> analyzedNotes.getOrElse(index) { originalNotes[i] } }
            val bendBasis = outputNotes.mapIndexed { i, note -> note.copy(midiNote = analyzed[i].midiNote) }
            // Le pitch bend vaut pour tout le canal : sur un accord, il ferait vibrer toutes
            // ses notes. Les notes en accord restent donc droites (bend remis au centre).
            val plain = outputNotes.indices.filter { it !in chords }
            buildPitchBendCurve(plain.map { analyzed[it] }, plain.map { bendBasis[it] }, vibratoFrames) +
                chords.keys.map { PitchBendEvent(outputNotes[it].startTimeMs, PITCH_BEND_CENTER) }
        } else {
            emptyList()
        }
        return RenderedMelody(withChords(outputNotes, chords, state.chordScale), pitchBends)
    }

    /**
     * Pose (ou retire, avec une taille de 1) l'accord [chord] sur chacune des
     * notes [indices]. En couleur « Auto », il suit la gamme [RecordingUiState.chordScale].
     */
    fun setChord(indices: Set<Int>, chord: Chord) {
        stopPreview()
        _uiState.update { state ->
            val valid = indices.filter { it in state.completedNotes.indices }
            val chords = state.chords.toMutableMap()
            for (index in valid) {
                if (chord.size <= 1) chords.remove(index) else chords[index] = chord.copy(size = chord.size.coerceAtMost(MAX_CHORD_SIZE))
            }
            state.copy(chords = chords)
        }
    }

    /** Fait entendre l'accord [chord] bâti sur [root], dans la gamme des accords. */
    fun auditionChord(root: Int, chord: Chord) {
        val pitches = chordPitches(root, chord.size, _uiState.value.chordScale, chord.color)
        audition(pitches.map { NoteEvent(it, 0L, AUDITION_CHORD_MS, AUDITION_VELOCITY) })
    }

    /**
     * Écoute avec le piano échantillonné : mêmes notes, accords et options que le MIDI.
     * Un deuxième appui arrête la lecture.
     */
    fun toggleLoop() {
        if (_uiState.value.isRecording || _uiState.value.isRefining) return
        val playing = previewPlayer != null
        stopPreview()
        _uiState.update { it.copy(loopEnabled = !it.loopEnabled,
            cursorMs = if (!it.loopEnabled) beatOriginMs else it.cursorMs) }
        if (playing) togglePreview()
    }

    fun togglePreview() {
        if (previewPlayer != null) { stopPreview(); return }
        auditionPlayer?.stop(); auditionPlayer = null
        val state = _uiState.value
        if (state.completedNotes.isEmpty() || state.isRecording || state.isRefining) return
        val tempo = state.projectBpm ?: takeBpm
        // Mêmes notes, accords et vibrato que l'export, ramenés au tempo de lecture.
        val rendered = renderedMelody(state, exportedNotes(state))
        val notes = rendered.notes.map { note ->
            val start = scaleTime(note.startTimeMs, tempo, DEFAULT_PROJECT_BPM)
            note.copy(startTimeMs = start, endTimeMs = scaleTime(note.endTimeMs, tempo, DEFAULT_PROJECT_BPM).coerceAtLeast(start + 1))
        }
        val bends = rendered.pitchBends.map {
            it.copy(timestampMs = scaleTime(it.timestampMs, tempo, DEFAULT_PROJECT_BPM))
        }
        val origin = beatOriginMs
        val rawStart = state.cursorMs ?: (state.completedNotes.minOf { it.startTimeMs } - PREVIEW_LEAD_IN_MS)
        val player = try {
            TempoPlayer(notes, (rawStart - origin).coerceAtLeast(0L).toDouble() * takeBpm / DEFAULT_PROJECT_BPM, tempo, bends, loopEnabled = state.loopEnabled)
        } catch (e: Exception) {
            _uiState.update { it.copy(errorMessage = "Écoute impossible : ${e.message}") }
            return
        }
        previewPlayer = player
        _uiState.update { it.copy(playbackPositionMs = origin + scaleTime(player.positionMs().toLong(), DEFAULT_PROJECT_BPM, takeBpm)) }
        player.start()
        previewJob = viewModelScope.launch {
            while (true) {
                if (player.completed || player.failure != null) {
                    val failure = player.failure
                    stopPreview()
                    _uiState.update { it.copy(cursorMs = null, errorMessage = failure?.let { message -> "Écoute impossible : $message" }) }
                    break
                }
                _uiState.update { it.copy(playbackPositionMs = origin + scaleTime(player.positionMs().toLong(), DEFAULT_PROJECT_BPM, takeBpm)) }
                delay(UI_REFRESH_MS)
            }
        }
    }

    /** Active le calage sur la grille choisie et actualise immédiatement l'écoute. */
    fun alignToTempo() {
        if (_uiState.value.isRecording || _uiState.value.isRefining || _uiState.value.projectBpm == null) return
        val playing = previewPlayer != null
        stopPreview()
        _uiState.update { it.copy(isQuantizeEnabled = true) }
        if (playing) togglePreview()
    }

    /** Arrête l'écoute ; le curseur reste là où la lecture en était (pause). */
    fun stopPreview() {
        auditionPlayer?.stop(); auditionPlayer = null
        previewJob?.cancel()
        previewJob = null
        previewPlayer?.stop()
        previewPlayer = null
        _uiState.update { it.copy(cursorMs = it.playbackPositionMs ?: it.cursorMs, playbackPositionMs = null) }
    }

    /** Place le curseur de lecture (toucher le graphique) ; si l'écoute tourne, elle repart de là. */
    fun seekTo(positionMs: Long) {
        val playing = previewPlayer != null
        if (playing) stopPreview()
        _uiState.update { it.copy(cursorMs = positionMs) }
        if (playing) togglePreview()
    }

    /** Le curseur suit le doigt ; une écoute en cours est suspendue et reprend au lâcher. */
    fun scrubTo(positionMs: Long) {
        if (previewPlayer != null) {
            resumeAfterScrub = true
            stopPreview()
        }
        _uiState.update { it.copy(cursorMs = positionMs) }
    }

    fun endScrub() {
        if (resumeAfterScrub) {
            resumeAfterScrub = false
            togglePreview()
        }
    }

    /** Joue une seule note au piano (roue de choix des notes, réglage de la force). */
    fun auditionNote(midiNote: Int, velocity: Int = AUDITION_VELOCITY) {
        audition(listOf(NoteEvent(midiNote, 0L, AUDITION_NOTE_MS, velocity)))
    }

    private fun audition(notes: List<NoteEvent>) {
        stopPreview()
        auditionPlayer = try {
            TempoPlayer(notes, 0.0, DEFAULT_PROJECT_BPM).also { it.start() }
        } catch (_: Exception) { null }
    }

    /**
     * Remplace une note corrigée à la main (hauteur choisie à la roue, décalée ou
     * allongée dans la loupe). L'ordre des notes ne change pas : la loupe empêche
     * de passer une voisine.
     */
    fun updateNote(index: Int, note: NoteEvent) {
        stopPreview()
        _uiState.update { state ->
            if (index !in state.completedNotes.indices) return@update state
            state.copy(completedNotes = state.completedNotes.toMutableList().also { it[index] = note })
        }
    }

    fun canShiftOctave(direction: Int): Boolean {
        val current = _uiState.value
        return direction in listOf(-1, 1) && !current.isRecording && !current.isRefining &&
            canTransposeOctaves(withChords(current.completedNotes, current.chords, current.chordScale), direction)
    }

    /** Déplace toute la mélodie ; les accords suivent leurs fondamentales et l'écoute reprend au curseur. */
    fun shiftOctave(direction: Int) {
        if (!canShiftOctave(direction)) return
        val playing = previewPlayer != null
        stopPreview()
        _uiState.update { it.copy(completedNotes = transposeOctaves(it.completedNotes, direction)) }
        if (playing) togglePreview()
    }

    /** Supprime une note (ex : un bruit pris pour une note). */
    fun deleteNote(index: Int) {
        stopPreview()
        val notes = _uiState.value.completedNotes
        if (index !in notes.indices) return
        if (index in analyzedNotes.indices) analyzedNotes = analyzedNotes.toMutableList().also { it.removeAt(index) }
        _uiState.update {
            it.copy(
                completedNotes = notes.toMutableList().also { list -> list.removeAt(index) },
                chords = it.chords.afterRemoving(index)
            )
        }
    }

    override fun onCleared() {
        stopPreview()
        auditionPlayer?.stop()
        pipeline?.stop()
        metronome?.stop()
        super.onCleared()
    }
}
