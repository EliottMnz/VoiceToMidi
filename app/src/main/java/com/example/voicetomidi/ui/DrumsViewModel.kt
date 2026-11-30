package com.example.voicetomidi.ui

import android.os.SystemClock
import android.media.MediaPlayer
import java.nio.ByteBuffer
import java.nio.ByteOrder
import com.example.voicetomidi.audio.Metronome
import com.example.voicetomidi.audio.AudioCaptureManager
import com.example.voicetomidi.audio.AudioSource
import com.example.voicetomidi.audio.DecodedAudio
import com.example.voicetomidi.drums.beatbox.*
import com.example.voicetomidi.pipeline.BeatboxPipeline
import kotlinx.coroutines.CancellationException
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.voicetomidi.audio.DrumSoundPlayer
import com.example.voicetomidi.audio.TempoPlayer
import com.example.voicetomidi.drums.DrumHit
import com.example.voicetomidi.drums.DrumInstrument
import com.example.voicetomidi.drums.quantizeDrums
import com.example.voicetomidi.midi.MidiFileWriter
import com.example.voicetomidi.notes.NoteEvent
import com.example.voicetomidi.project.BackingTake
import com.example.voicetomidi.project.DEFAULT_PROJECT_BPM
import com.example.voicetomidi.project.scaleTime
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Une prise reste disponible en quittant le mode Drums, comme la prise mélodique. */
data class DrumsUiState(
    val hits: List<DrumHit> = emptyList(),
    val bpm: Int = DEFAULT_PROJECT_BPM,
    val ready: Boolean = false,
    val recording: Boolean = false,
    val playing: Boolean = false,
    val loopEnabled: Boolean = false,
    val positionMs: Long = 0,
    val quantized: Boolean = true,
    val error: String? = null,
    val beatboxMode: Boolean = false,
    val microphone: Boolean = false,
    val analyzing: Boolean = false,
    val inputLevel: Float = 0f,
    val uncertainHits: Set<Long> = emptySet(),
    val learned: Map<DrumInstrument, Int> = emptyMap(),
    val learning: DrumInstrument? = null,
    val recordedLearning: Set<DrumInstrument> = emptySet(),
    val listeningLearning: DrumInstrument? = null,
    val learningAdvice: String? = null,
    val guidedMode: Boolean = false,
    val guidedInstrument: DrumInstrument = DrumInstrument.SNARE,
    val guidedDraft: List<DrumHit> = emptyList(),
    val guidedDone: Set<DrumInstrument> = emptySet(),
    val countIn: Int? = null,
    val lastGuidedInstrument: DrumInstrument? = null,
    val playingLine: DrumInstrument? = null,
    val tempoPreviewing: Boolean = false,
    val backingProjectId: Long? = null
)

class DrumsViewModel : ViewModel() {
    var backingProvider: (() -> BackingTake?)? = null
    private val state = MutableStateFlow(DrumsUiState())
    val uiState = state.asStateFlow()
    private var sounds: DrumSoundPlayer? = null
    private var preparing: Job? = null
    private var ticker: Job? = null
    private var playback: TempoPlayer? = null
    private var originMs = 0L
    private var sourceBpm = DEFAULT_PROJECT_BPM
    private var nextId = 0L
    private var capture: BeatboxPipeline? = null
    private var captureJob: Job? = null
    private var captureGeneration = 0
    private var profileFile: File? = null
    private var profile = emptyList<BeatboxExample>()
    private var learningPlayer: MediaPlayer? = null
    private var profileRevision = 0
    private var draftBpm = DEFAULT_PROJECT_BPM
    private var guidedMetronome: Metronome? = null
    private var guidedClickJob: Job? = null
    private var tempoPreview: Metronome? = null
    private var tempoPreviewJob: Job? = null
    private fun learningFile(instrument: DrumInstrument) = profileFile?.parentFile?.let { File(it, "beatbox_${instrument.name}.wav") }
    private val detectedFeatures = mutableMapOf<Long, DoubleArray>()

    /** Prépare une seule banque de sons, sans bloquer l'interface. */
    fun prepare(cache: File) {
        if (sounds != null || preparing != null) return
        preparing = viewModelScope.launch {
            try {
                val player = DrumSoundPlayer().also { sounds = it }
                withContext(Dispatchers.IO) { player.load(File(cache, "drums")) }
                val deadline = SystemClock.uptimeMillis() + 8000
                while (!player.ready && !player.failed && SystemClock.uptimeMillis() < deadline) delay(20)
                check(player.ready) { "Les sons n’ont pas pu être chargés." }
                state.update { it.copy(ready = true, error = null) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                sounds?.release(); sounds = null
                state.update { it.copy(error = e.message ?: "Batterie indisponible") }
            } finally { preparing = null }
        }
    }

    /** Le premier tap lance la prise ; les frappes sont datées dès le contact du doigt. */
    fun hit(instrument: DrumInstrument): Long {
        if (!state.value.ready || state.value.beatboxMode || state.value.analyzing) return -1
        stopPlayback()
        if (!state.value.recording) startRecording()
        val time = (SystemClock.uptimeMillis() - originMs).coerceAtLeast(0)
        val id = ++nextId
        sounds?.play(instrument)
        state.update { it.copy(hits = it.hits + DrumHit(id, instrument, time), positionMs = time) }
        return id
    }

    /** Un maintien ouvre le même hi-hat : une seule note dans la prise et pas un cinquième pad. */
    fun openHat(id: Long) {
        if (!state.value.recording || state.value.hits.none { it.id == id && it.instrument == DrumInstrument.CLOSED_HAT }) return
        sounds?.play(DrumInstrument.OPEN_HAT)
        state.update { it.copy(hits = it.hits.map { hit -> if (hit.id == id) hit.copy(instrument = DrumInstrument.OPEN_HAT) else hit }) }
    }

    fun startRecording() {
        stopPlayback()
        if (state.value.recording || state.value.analyzing || captureJob != null || !state.value.ready) return
        val backing = backingProvider?.invoke()
        if (backing != null) state.update { it.copy(bpm = backing.bpm) }
        if (sourceBpm != state.value.bpm) {
            val previousBpm = sourceBpm
            val targetBpm = state.value.bpm
            state.update { it.copy(hits = it.hits.map { hit -> hit.copy(timeMs = scaleTime(hit.timeMs, previousBpm, targetBpm)) }) }
        }
        sourceBpm = state.value.bpm
        val resumeMs = backing?.let { it.positionMs + (System.nanoTime() - it.nanoTime) / 1_000_000 }
            ?: state.value.hits.maxOfOrNull { it.timeMs + 60000 / sourceBpm / 4 } ?: 0L
        originMs = SystemClock.uptimeMillis() - resumeMs
        state.update { it.copy(recording = true, quantized = true, error = null, positionMs = resumeMs, backingProjectId = backing?.projectId) }
        ticker = viewModelScope.launch {
            while (true) {
                val position = SystemClock.uptimeMillis() - originMs
                if (position > 180000) { stopRecording(); break }
                state.update { it.copy(positionMs = position) }
                delay(33)
            }
        }
    }

    fun stopRecording() {
        capture?.let {
            guidedMetronome?.stop(); guidedClickJob?.cancel()
            it.stop()
            state.update { current -> current.copy(recording = false, microphone = false, analyzing = true, inputLevel = 0f) }
            return
        }
        if (!state.value.recording) return
        ticker?.cancel(); ticker = null
        state.update { it.copy(recording = false) }
    }

    fun setBpm(bpm: Int) {
        if (state.value.recording || state.value.analyzing) return
        val chosen = bpm.coerceIn(40, 300)
        playback?.setTempo(chosen)
        val wasPreviewing = state.value.tempoPreviewing
        if (wasPreviewing) stopTempoPreview()
        state.update { it.copy(bpm = chosen) }
        if (wasPreviewing) toggleTempoPreview()
    }

    /** Notes dans le tempo choisi ; le calage reste polyphonique. */
    fun notes(): List<NoteEvent> {
        val current = state.value
        val notes = current.hits.map { hit ->
            val note = hit.note()
            val start = scaleTime(note.startTimeMs, sourceBpm, current.bpm)
            note.copy(startTimeMs = start, endTimeMs = start + hit.instrument.durationMs)
        }
        return if (current.quantized) quantizeDrums(notes, current.bpm) else notes
    }

    fun align() {
        if (state.value.recording || state.value.analyzing) return
        val wasPlaying = state.value.playing
        stopPlayback()
        state.update { it.copy(quantized = true) }
        if (wasPlaying) togglePlayback()
    }

    fun buildMidi(): ByteArray {
        check(state.value.guidedDraft.isEmpty()) { "Valide ou refais d’abord ta prise." }
        return MidiFileWriter(beatsPerMinute = state.value.bpm).writeDrums(notes())
    }

    /** Écouter le BPM sans enregistrer ; le même clic accompagne ensuite les prises Beatbox. */
    fun toggleTempoPreview() {
        if (state.value.recording || state.value.analyzing) return
        if (state.value.tempoPreviewing) { stopTempoPreview(); return }
        stopPlayback(); stopLearningPlayback(); sounds?.stop()
        val click = Metronome(beatboxTone = true)
        tempoPreview = click
        val bpm = state.value.bpm
        state.update { it.copy(tempoPreviewing = true, error = null) }
        tempoPreviewJob = viewModelScope.launch(Dispatchers.Default) {
            try { click.play(bpm, 0, true) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { state.update { it.copy(error = "Le métronome est indisponible.") } }
            finally {
                click.stop()
                if (tempoPreview === click) { tempoPreview = null; state.update { it.copy(tempoPreviewing = false) } }
            }
        }
    }

    private fun stopTempoPreview() {
        tempoPreview?.stop(); tempoPreview = null
        tempoPreviewJob?.cancel(); tempoPreviewJob = null
        state.update { it.copy(tempoPreviewing = false) }
    }

    fun toggleLoop() {
        val current = state.value
        if (current.recording || current.analyzing) return
        stopPlayback()
        state.update { it.copy(loopEnabled = !it.loopEnabled) }
        if (current.playing) {
            val line = current.playingLine
            val output = if (line == null) notes() else if (current.guidedDraft.isNotEmpty()) draftNotes()
                else notes().filter { it.midiNote == line.midiNote }
            playNotes(output, line)
        }
    }

    fun togglePlayback() = playNotes(notes())

    private fun playNotes(output: List<NoteEvent>, line: DrumInstrument? = null) {
        stopTempoPreview()
        if (state.value.analyzing || captureJob != null) return
        if (state.value.playing) {
            val same = state.value.playingLine == line
            stopPlayback()
            if (same) return
        }
        stopRecording()
        if (output.isEmpty()) return
        val bpm = state.value.bpm
        val notes = output.map { note ->
            val start = scaleTime(note.startTimeMs, bpm, DEFAULT_PROJECT_BPM)
            note.copy(startTimeMs = start, endTimeMs = start + scaleTime(note.durationMs, bpm, DEFAULT_PROJECT_BPM))
        }
        try {
            val player = TempoPlayer(emptyList(), 0.0, bpm, drumNotes = notes, loopEnabled = state.value.loopEnabled)
            playback = player
            state.update { it.copy(playing = true, playingLine = line, positionMs = 0, error = null) }
            player.start()
            ticker = viewModelScope.launch {
                while (true) {
                    if (player.completed || player.failure != null) {
                        val error = player.failure
                        stopPlayback()
                        state.update { it.copy(error = error) }
                        break
                    }
                    state.update { it.copy(positionMs = scaleTime(player.positionMs().toLong(), DEFAULT_PROJECT_BPM, it.bpm)) }
                    delay(33)
                }
            }
        } catch (e: Exception) {
            state.update { it.copy(error = "Écoute impossible : ${e.message}") }
        }
    }

    fun stopPlayback() {
        if (!state.value.playing) return
        ticker?.cancel(); ticker = null
        playback?.stop(); playback = null
        state.update { it.copy(playing = false, playingLine = null, positionMs = 0) }
    }

    fun clear() {
        captureGeneration++
        capture?.stop(); captureJob?.cancel(); capture = null; captureJob = null
        suspendAudio()
        detectedFeatures.clear()
        state.update { it.copy(hits = emptyList(), positionMs = 0, quantized = true, uncertainHits = emptySet(),
            analyzing = false, microphone = false, recording = false, learning = null,
            guidedDraft = emptyList(), guidedDone = emptySet(), guidedInstrument = DrumInstrument.SNARE, countIn = null, lastGuidedInstrument = null, backingProjectId = null) }
    }

    fun setBeatboxMode(enabled: Boolean) {
        if (!state.value.recording && !state.value.analyzing && state.value.guidedDraft.isEmpty()) {
            stopPlayback()
            state.update { it.copy(beatboxMode = enabled, error = null) }
        }
    }

    fun setGuidedMode(enabled: Boolean) {
        if (state.value.recording || state.value.analyzing || state.value.guidedDraft.isNotEmpty()) return
        stopPlayback()
        state.update { it.copy(guidedMode = enabled, error = null) }
    }

    fun chooseGuidedInstrument(instrument: DrumInstrument) {
        if (instrument !in BeatboxClassifier.detectableInstruments || state.value.recording || state.value.analyzing || state.value.guidedDraft.isNotEmpty()) return
        stopPlayback()
        state.update { it.copy(guidedInstrument = instrument,
            lastGuidedInstrument = instrument.takeIf { kind -> it.hits.any { hit -> hit.instrument == kind } } ?: it.lastGuidedInstrument,
            error = null) }
    }

    fun draftNotes(): List<NoteEvent> = state.value.guidedDraft.map { hit ->
        val start = scaleTime(hit.timeMs, draftBpm, state.value.bpm)
        hit.note().copy(startTimeMs = start, endTimeMs = start + hit.instrument.durationMs)
    }.let { quantizeDrums(it, state.value.bpm) }

    /** La prise en essai prime ; sinon on écoute la ligne sélectionnée ou celle qui vient d'être validée. */
    fun previewGuidedTake() {
        val current = state.value
        val instrument = if (current.guidedDraft.isNotEmpty()) current.guidedInstrument
            else current.lastGuidedInstrument?.takeIf { kind -> current.hits.any { it.instrument == kind } }
                ?: current.guidedInstrument.takeIf { kind -> current.hits.any { it.instrument == kind } } ?: return
        val output = if (current.guidedDraft.isNotEmpty()) draftNotes() else notes().filter { it.midiNote == instrument.midiNote }
        playNotes(output, instrument)
    }

    /** Valider remplace seulement la couche choisie, toutes les couches partageant le même début. */
    fun validateGuidedTake() {
        val current = state.value
        if (current.recording || current.analyzing || current.guidedDraft.isEmpty()) return
        stopPlayback()
        val instrument = current.guidedInstrument
        val removed = current.hits.filter { it.instrument == instrument }.map { it.id }.toSet()
        removed.forEach { detectedFeatures.remove(it) }
        val existing = current.hits.filterNot { it.instrument == instrument }.map { it.copy(timeMs = scaleTime(it.timeMs, sourceBpm, current.bpm)) }
        val accepted = current.guidedDraft.map { it.copy(timeMs = scaleTime(it.timeMs, draftBpm, current.bpm)) }
        sourceBpm = current.bpm
        val done = current.guidedDone + instrument
        val next = listOf(DrumInstrument.SNARE, DrumInstrument.KICK, DrumInstrument.CLOSED_HAT).firstOrNull { it !in done } ?: instrument
        state.update { it.copy(hits = (existing + accepted).sortedBy { hit -> hit.timeMs }, guidedDraft = emptyList(),
            guidedDone = done, guidedInstrument = next, lastGuidedInstrument = instrument, uncertainHits = it.uncertainHits - removed,
            quantized = true, positionMs = 0, error = null) }
    }

    /** Le rythme validé reste intact tant qu'une nouvelle prise n'est pas validée. */
    fun redoGuidedTake() {
        if (state.value.recording || state.value.analyzing) return
        stopPlayback()
        state.value.guidedDraft.forEach { detectedFeatures.remove(it.id) }
        state.update { it.copy(guidedDraft = emptyList(), positionMs = 0, error = null) }
    }

    /** Profil vocal local, partagé par les prises mais indépendant des fichiers des projets. */
    fun attachProfile(directory: File) {
        if (profileFile != null) return
        profileFile = File(directory, "beatbox_profile.json")
        try {
            profile = profileFile!!.takeIf { it.exists() }?.let { BeatboxProfile.decode(it.readText()) } ?: emptyList()
            state.update { it.copy(learned = profile.groupingBy { example -> example.instrument }.eachCount(),
                recordedLearning = DrumInstrument.entries.filter { instrument -> learningFile(instrument)?.exists() == true }.toSet()) }
            refreshLearningAdvice()
        } catch (_: Exception) {
            state.update { it.copy(error = "Le profil vocal n’a pas pu être relu. Tu peux réapprendre tes sons.") }
        }
    }

    private fun refreshLearningAdvice() {
        val snapshot = profile.toList()
        val revision = ++profileRevision
        viewModelScope.launch {
            val advice = withContext(Dispatchers.Default) {
                val conflicts = BeatboxClassifier(snapshot).confusingPairs
                if (conflicts.isEmpty()) null else
                    "Ces sons appris se ressemblent : " + conflicts.take(3).joinToString(" ; ") { "${it.first.label} / ${it.second.label}" } +
                        ". Réapprends-les en les différenciant davantage."
            }
            if (revision == profileRevision) state.update { it.copy(learningAdvice = advice) }
        }
    }

    private fun saveProfile(examples: List<BeatboxExample>) {
        profile = examples.groupBy { it.instrument }.values.flatMap { it.takeLast(24) }
        state.update { it.copy(learned = profile.groupingBy { example -> example.instrument }.eachCount()) }
        refreshLearningAdvice()
        try {
            profileFile?.let { file ->
                val temp = File(file.parentFile, file.name + ".tmp")
                temp.writeText(BeatboxProfile.encode(profile))
                check(temp.renameTo(file))
            }
        } catch (_: Exception) { state.update { it.copy(error = "Le profil est actif mais sa sauvegarde a échoué.") } }
    }

    /** Réutilise le vrai micro de Mélodie ; une autre AudioSource permet les tests de bout en bout. */
    fun startBeatbox(learning: DrumInstrument? = null, source: AudioSource = AudioCaptureManager()) {
        if (captureJob != null || state.value.recording || state.value.analyzing || !state.value.ready) return
        if (learning != null && learning !in BeatboxClassifier.detectableInstruments) return
        if (state.value.guidedDraft.isNotEmpty()) return
        val backing = if (learning == null) backingProvider?.invoke() else null
        if (backing != null) state.update { it.copy(bpm = backing.bpm) }
        val guided = state.value.guidedInstrument.takeIf { learning == null && state.value.guidedMode }
        val takeBpm = state.value.bpm
        val defaultOrigin = if (guided != null && backing == null) 240000L / takeBpm else 0L
        val click = if (backing == null && learning == null && source is AudioCaptureManager) Metronome(beatboxTone = true) else null
        stopTempoPreview(); stopLearningPlayback(); stopPlayback(); sounds?.stop()
        val pipeline = BeatboxPipeline(source)
        capture = pipeline
        guidedMetronome = click
        val generation = ++captureGeneration
        state.update { it.copy(recording = true, microphone = true, analyzing = false, error = null,
            inputLevel = 0f, learning = learning, beatboxMode = true, positionMs = 0, countIn = if (guided != null && backing == null) 4 else null,
            backingProjectId = if (learning == null) backing?.projectId else it.backingProjectId) }
        captureJob = viewModelScope.launch {
            var clickJob: Job? = null
            try {
                if (click != null) clickJob = viewModelScope.launch(Dispatchers.Default) {
                    try { click.play(takeBpm, if (guided != null) 4 else 0, true) }
                    catch (e: CancellationException) { throw e }
                    catch (_: Exception) { state.update { it.copy(error = "Le métronome est indisponible. Suis les temps à l’écran.") } }
                }
                guidedClickJob = clickJob
                var lastUi = -100L
                pipeline.run().collect { frame ->
                    if (frame.timeMs - lastUi >= 33) {
                        lastUi = frame.timeMs
                        val origin = if (guided != null && click != null) source.audioPositionMsAt(click.beatNanoTime(4))?.takeIf { it >= 0 } ?: defaultOrigin else defaultOrigin
                        val remaining = if (guided != null && backing == null && frame.timeMs < origin) ((origin - frame.timeMs + 60000L / takeBpm - 1) / (60000L / takeBpm)).toInt().coerceIn(1, 4) else null
                        state.update { it.copy(positionMs = (frame.timeMs - origin).coerceAtLeast(0), inputLevel = frame.rms, countIn = remaining) }
                    }
                }
                state.update { it.copy(recording = false, microphone = false, analyzing = true, inputLevel = 0f) }
                val samples = withContext(Dispatchers.Default) { pipeline.samples() }
                val origin = if (guided != null && click != null) source.audioPositionMsAt(click.beatNanoTime(4))?.takeIf { it >= 0 } ?: defaultOrigin else defaultOrigin
                val offset = backing?.offsetMs(source.audioPositionMsAt(backing.nanoTime))
                analyzeBeatbox(samples, source.sampleRate, learning, generation, guided, origin, closeMicrophone = true, backingOffsetMs = offset)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { state.update { it.copy(error = "Beatbox impossible : ${e.message}") } }
            finally {
                pipeline.stop(); click?.stop(); clickJob?.cancel()
                if (generation == captureGeneration) {
                    guidedClickJob = null; guidedMetronome = null
                    capture = null; captureJob = null
                    state.update { it.copy(recording = false, microphone = false, analyzing = false, inputLevel = 0f, learning = null, countIn = null) }
                }
            }
        }
    }

    fun importBeatbox(decode: () -> DecodedAudio) {
        if (captureJob != null || state.value.recording || state.value.analyzing || state.value.guidedMode || state.value.guidedDraft.isNotEmpty()) return
        stopPlayback()
        val generation = ++captureGeneration
        state.update { it.copy(analyzing = true, error = null, beatboxMode = true) }
        captureJob = viewModelScope.launch {
            try {
                val audio = withContext(Dispatchers.IO) { decode() }
                require(audio.durationMs <= BeatboxPipeline.MAX_SECONDS * 1000L) { "Limite : 3 minutes de beatbox" }
                analyzeBeatbox(audio.samples, audio.sampleRate, null, generation)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { state.update { it.copy(error = "Import impossible : ${e.message}") } }
            finally {
                if (generation == captureGeneration) { captureJob = null; state.update { it.copy(analyzing = false) } }
            }
        }
    }

    private suspend fun analyzeBeatbox(samples: ShortArray, sampleRate: Int, learning: DrumInstrument?, generation: Int,
                                       guided: DrumInstrument? = null, originMs: Long = 0, closeMicrophone: Boolean = false, backingOffsetMs: Long? = null) {
        val examples = profile.toList()
        val detections = withContext(Dispatchers.Default) {
            // Le décompte est retiré avant la segmentation : ses clics ne peuvent ni créer de notes ni modifier le seuil.
            val preRoll = if (guided != null) sampleRate * 8 / 1000 else 0
            val input = if (guided != null) ShortArray(preRoll) + samples.copyOfRange((originMs * sampleRate / 1000).toInt().coerceIn(0, samples.size), samples.size) else samples
            // Le premier coup bénéficie du même pré-silence que les sons appris ; ce tampon ne décale pas la piste.
            val analyzer = if (closeMicrophone) BeatboxAnalyzer(sampleRate, BeatboxAnalyzer.CLOSE_MIC_RMS) else BeatboxAnalyzer(sampleRate)
            analyzer.analyze(input, BeatboxClassifier(examples), guided).map {
                it.copy(startMs = (it.startMs - preRoll * 1000L / sampleRate + (backingOffsetMs ?: 0)).coerceAtLeast(0))
            }
        }
        if (generation != captureGeneration) return
        if (learning != null) {
            if (detections.size < 10) {
                state.update { it.copy(error = "${detections.size} sons entendus sur 10. Rapproche-toi du micro et laisse un silence entre les frappes. Ton ancien apprentissage est conservé.") }
            } else {
                // Une nouvelle prise remplace seulement cette percussion, une fois les dix exemples obtenus.
                withContext(Dispatchers.IO) {
                    learningFile(learning)?.let { file ->
                        val dataSize = samples.size * 2
                        val wav = ByteBuffer.allocate(44 + dataSize).order(ByteOrder.LITTLE_ENDIAN)
                        wav.put("RIFF".toByteArray()).putInt(36 + dataSize).put("WAVEfmt ".toByteArray())
                        wav.putInt(16).putShort(1).putShort(1).putInt(sampleRate).putInt(sampleRate * 2)
                        wav.putShort(2).putShort(16).put("data".toByteArray()).putInt(dataSize)
                        samples.forEach { wav.putShort(it) }
                        val temp = File(file.parentFile, file.name + ".tmp")
                        temp.writeBytes(wav.array())
                        check(temp.renameTo(file)) { "La prise vocale n’a pas pu être sauvegardée." }
                    }
                }
                saveProfile(profile.filterNot { it.instrument == learning } + detections.take(10).map { BeatboxExample(learning, it.features) })
                state.update { it.copy(recordedLearning = it.recordedLearning + learning) }
            }
            return
        }
        if (detections.isEmpty()) {
            state.update { it.copy(error = if (closeMicrophone) "Aucun son assez fort détecté. Rapproche-toi du micro et fais tes percussions plus nettement."
                else "Aucune percussion détectée dans ce fichier.") }
            return
        }
        if (guided != null) {
            draftBpm = state.value.bpm
            val draft = detections.map { detection ->
                val id = ++nextId
                detectedFeatures[id] = detection.features
                DrumHit(id, guided, detection.startMs, detection.velocity)
            }
            state.update { it.copy(guidedDraft = draft, positionMs = 0, error = null) }
            return
        }
        val currentBpm = state.value.bpm
        val oldBpm = sourceBpm
        val existing = state.value.hits.map { it.copy(timeMs = scaleTime(it.timeMs, oldBpm, currentBpm)) }
        sourceBpm = currentBpm
        val offset = if (backingOffsetMs != null) 0 else existing.maxOfOrNull { it.timeMs + 60000 / currentBpm / 4 } ?: 0
        val first = if (backingOffsetMs != null) 0 else detections.first().startMs
        val uncertain = mutableSetOf<Long>()
        val hits = detections.map { detection ->
            val id = ++nextId
            detectedFeatures[id] = detection.features
            if (detection.confidence < 0.65) uncertain += id
            DrumHit(id, detection.instrument, offset + detection.startMs - first, detection.velocity)
        }
        // Le beatbox est calé automatiquement ; les dates brutes restent disponibles pour le changement de BPM.
        state.update { it.copy(hits = existing + hits, uncertainHits = it.uncertainHits + uncertain,
            positionMs = 0, quantized = true) }
    }

    /** Une correction manuelle étiquette aussi l'exemple vocal pour les prochaines prises. */
    fun correctHit(id: Long, instrument: DrumInstrument) {
        if (state.value.recording || state.value.analyzing) return
        stopPlayback()
        detectedFeatures[id]?.let { saveProfile(profile + BeatboxExample(instrument, it.copyOf())) }
        state.update { it.copy(hits = it.hits.map { hit -> if (hit.id == id) hit.copy(instrument = instrument) else hit },
            uncertainHits = it.uncertainHits - id) }
    }

    fun deleteHit(id: Long) {
        if (state.value.recording || state.value.analyzing) return
        stopPlayback(); detectedFeatures.remove(id)
        state.update { it.copy(hits = it.hits.filterNot { hit -> hit.id == id }, uncertainHits = it.uncertainHits - id) }
    }

    /** Réécoute locale de la dernière prise validée, indépendante du rythme en cours. */
    fun listenLearning(instrument: DrumInstrument) {
        if (state.value.recording || state.value.analyzing) return
        stopTempoPreview()
        if (state.value.listeningLearning == instrument) { stopLearningPlayback(); return }
        stopLearningPlayback(); stopPlayback(); sounds?.stop()
        val file = learningFile(instrument)?.takeIf { it.exists() } ?: return
        try {
            val player = MediaPlayer()
            learningPlayer = player
            player.setDataSource(file.absolutePath)
            player.setOnCompletionListener { stopLearningPlayback() }
            player.setOnErrorListener { _, _, _ ->
                stopLearningPlayback()
                state.update { it.copy(error = "La prise vocale ne peut pas être écoutée.") }; true
            }
            player.prepare()
            state.update { it.copy(listeningLearning = instrument) }
            player.start()
        } catch (_: Exception) {
            stopLearningPlayback()
            state.update { it.copy(error = "La prise vocale ne peut pas être écoutée.") }
        }
    }

    fun stopLearningPlayback() {
        learningPlayer?.release(); learningPlayer = null
        state.update { it.copy(listeningLearning = null) }
    }

    /** Le sample donne un repère sonore avant de faire sa propre imitation. */
    fun listenReference(instrument: DrumInstrument) {
        if (state.value.recording || state.value.analyzing) return
        stopTempoPreview(); stopLearningPlayback(); stopPlayback(); sounds?.stop(); sounds?.play(instrument)
    }

    /** Arrête le son et la prise quand l'écran est quitté ou l'application passe en arrière-plan. */
    fun suspendAudio() {
        stopTempoPreview(); stopLearningPlayback(); stopRecording(); stopPlayback(); sounds?.stop()
    }

    override fun onCleared() {
        captureGeneration++
        capture?.stop(); captureJob?.cancel()
        suspendAudio()
        sounds?.release()
        super.onCleared()
    }
}
