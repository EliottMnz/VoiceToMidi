# VoiceToMidi — project status

*English translation of [`ETAT_DU_PROJET.md`](ETAT_DU_PROJET.md). Last updated on 27 October 2026 (interface redesign, piano playback, note correction, three-mode home screen), with dated update sections at the end. This document is meant for a human or an AI agent taking over the project: it explains the goal, what exists, how it works, how it is measured, and what remains open.*

> **Update of 1 December 2026.** Sections 1 to 9 describe the Melody part as it was on 27 October. What has been added since is described in the dated sections at the end of the document (section 10 onwards), which take precedence in case of contradiction: per-project tempo, Drums and Beatbox mode, sampled piano (playback no longer uses Android's MIDI synthesizer), time grid, automatic snapping enabled by default, 4-bar loop, octave transposition and floating project player. Today: **169 JUnit tests on PC** (`./gradlew testDebugUnitTest`), 7 of which are skipped on purpose (measurements on external datasets).

---

## 1. The goal

An Android app that **turns a sung melody into a MIDI file**, to be imported into music software (FL Studio for the author).

Constraints that drive every choice:

- **No musical knowledge required.** No scale to choose, no technical terms on screen: you sing, you stop, you get your notes.
- **For beginners and experienced users alike.** Beginners sing out of tune, hesitate, drift; experienced singers use ornaments, deliberate out-of-scale notes and octave leaps. The app must break neither.
- **The result must be usable in a DAW**: the right notes, at the right time, with no spurious notes.

## 2. What the app does today

The home screen offers three modes: **Melody** (everything below), **Composition** and **Drums** (playable kit and Beatbox, see the dated sections at the end). Composition contains **projects**, saved on the phone (`projets.json`, via `ProjectJson`). A project groups tracks (melodies and drums) that all start at 0; "Play all" plays every non-muted track together on a single clock, so they are always in sync. Each track has a mute button (you can mute during playback without losing the position), and touching a track moves the playback position. Sending a melody from Melody mode opens "Send to…" (existing or new project); "Add a melody" from a project opens Melody mode, which then sends directly to that project and returns to it. The long-term goal: make a melody, some drums, and assemble a complete song in the composition.

In Melody mode:

- **Microphone recording** (16-bit mono PCM, 44.1 kHz), with a **small live curve** of the voice (mini piano roll over 2 octaves, note names in French solfège, current note highlighted).
- **Large "hold during the note" pad** (optional): the user presses at the start of each note and releases at the end. The first press starts the recording if it has not started yet.
- **Full analysis after stopping** (not real-time): tuning, note segmentation, key, clean-up.
- **Audio file import** ("Import" button): iPhone Voice Memos m4a, mp3, wav… decoded by `MediaExtractor`/`MediaCodec`, converted to mono 44.1 kHz, then analysed exactly like a microphone take. This makes it possible to test one's voice without an Android phone (record on iPhone, drag the file onto the emulator window, import it).
- **MIDI export** (SMF format 0). On export, the app asks for **the BPM of the FL Studio project** (pre-filled with the project tempo if it was given): the MIDI is written at that tempo, so the notes land in the right place when imported.
- **Collapsible options, all optional**:
  - **Project tempo (BPM)**: if given, every microphone take starts with **4 count-in clicks** (`Metronome`), and the exported MIDI starts on the first beat that follows. The moment each click is *heard* is known from the speaker clock (`AudioTrack.getTimestamp`) and placed in the recording using the microphone clock. The click is a short pitchless noise, so the microphone does not mistake it for a note. Options available with a tempo: "Hear the metronome during the take" and "Snap notes to the tempo" (quantisation to sixteenth notes). *(Since 1 December, snapping is on by default even without a tempo, see section 10.)*
  - **"Scale of my project"** (automatic by default, or one of the 24 major / minor scales): each note is pulled to the nearest note of the scale (see 5.5).
  - **"Make it more in tune"** (see 4.3 and 4.7) and **pitch bend** (vibrato).
  - Tap tempo was removed (it was only used to pre-fill the BPM). *(It was later reintroduced, see section 10.)*
- **Demo mode** without a microphone: synthetic voices, including "Au clair de la lune" sung by a simulated beginner (~30 s, singing 30 cents flat, slight wrong notes, hesitations). The app finds the exact 33 notes; the export opened in FL Studio was checked by the author.
- **Diagnostics of real takes**: each microphone take is saved (raw WAV + presses + notes + frame-by-frame measurements) in the app's `prises` folder; the last 10 are kept. Used to understand a strange result after the fact.
- **Volume safeguards**: below ~−50 dBFS, sound is treated as silence (otherwise YIN finds "notes" in the background noise); a take that is too quiet overall shows a message instead of notes.
- **`VOICE_RECOGNITION` microphone source** (otherwise `MIC`): calibrated gain, no automatic gain control or noise suppression. **Never `UNPROCESSED`**: on the author's Galaxy Tab A8 (SM-X200, Android 13), the device declares it unsupported but opens it anyway and delivers sound ~35 dB too quiet (no notes detected). The on-device `MicSourceProbe` test (run manually) measures each source by playing an A through the speaker.
- **Timing of presses**: using the microphone clock (`AudioRecord.getTimestamp`), which includes hardware latency; otherwise estimated from the frames received. On the tablet, timing presses with "the last analysed frame" placed them ~300 ms too early. Presses shorter than 80 ms (e.g. the one that starts the recording) are not notes.

- **Take overview**: at the end of the analysis, the curve zooms out over the whole take and the detected notes appear as bars (piano roll). Touching a note opens a **note wheel**: each note passing through the centre is played on the piano and redrawn in the graph; the note can be confirmed or deleted. The exported vibrato (pitch bend) is measured around the pitch found by the analysis, so a corrected note keeps its vibrato.
- **Piano playback**: the notes as they would be exported are played by a sampled piano (`TempoPlayer`/`TempoRenderer`, Salamander Grand Piano samples; originally by Android's General MIDI synthesizer, see the dated sections at the end). A cursor on the overview chooses where to start listening (tap to place it, drag to move it); the note being played lights up.
- **Sending to the composition**: the exported notes (same options), shifted to start at 0 if no project tempo was given.

Interface: Jetpack Compose, single dark theme (black, blood red), system font, rounded corners, a single main action per screen (round record button at the bottom, "hold" pad above it, settings in a bottom sheet). Changing "Make it more in tune" or the scale re-analyses the take and **erases manual corrections**.

## 3. Architecture

```
app/src/main/java/com/example/voicetomidi/
├── audio/      microphone capture (AudioCaptureManager), windowing (PcmWindower),
│               synthetic demo voice (SyntheticVoiceSource, DemoScenario),
│               metronome, take diagnostics (TakeDiagnostics),
│               audio file import (AudioFileDecoder, FileAudioSource),
│               playback engine (TempoPlayer, TempoRenderer, PianoSampleBank)
├── pitch/      YIN pitch detection (YinPitchDetector)
├── pipeline/   VoiceToMidiPipeline: microphone -> windows -> YIN + RMS -> frames
├── notes/      the whole musical algorithm:
│               MelodyAnalyzer (conductor of the final analysis,
│                 steps enabled via AnalysisSteps: AS_SUNG by default, CORRECTED)
│               TuningEstimator (tuning / drift)
│               KeyDetector (key)
│               ViterbiNoteSegmenter (HMM segmentation)
│               NoteSegmenter (real-time segmentation, for the live display only)
│               Quantizer, RhythmSnap, BeatGrid, PitchBendEvent, Scale, PitchMath, Chords
├── midi/       MidiFileWriter (hand-written SMF; javax.sound.midi does not exist on Android)
├── ui/         HomeScreen (home), RecordingScreen + RecordingViewModel (Melody mode),
│               SingingWidgets (curve / piano roll, pad, record button),
│               CompositionScreen + ProjectsViewModel (projects and tracks), DrumsScreen + DrumsViewModel,
│               FloatingProjectPlayer (floating player), TimeGrid (time grid), theme
├── drums/      drum kit (DrumInstrument, DrumSampleBank) and Beatbox (drums/beatbox/)
└── project/    Project, ProjectJson (project model and storage)

app/src/test/java/com/example/voicetomidi/
├── notes/, midi/, pitch/, pipeline/, drums/, project/, audio/   unit and integration tests
└── benchmark/  VocaditoBenchmark (measurement on real voices), VocaditoMidiExport (export for a DAW + HTML page),
                BeatboxCorpusBenchmark (measurement on a beatbox corpus)
```

Data flow:

1. `AudioCaptureManager` reads the microphone in blocks.
2. `VoiceToMidiPipeline` cuts it into windows of **2048 samples (~46 ms), hop 512 (~11.6 ms)**. For each window: RMS volume and YIN pitch. This gives a `RawPitchFrame(timestampMs, frequencyHz, confidence, rmsAmplitude)`.
3. During recording, `NoteSegmenter` (rules with hysteresis) gives a "stabilised" note for the live display only.
4. On stop, `MelodyAnalyzer.analyze(frames, taps)` produces the final notes. This is the heart of the project.

## 4. The algorithms, step by step

### 4.1 Pitch detection: YIN

YIN (de Cheveigné & Kawahara, 2002): difference function, cumulative mean normalisation, first minimum below a threshold of 0.15, parabolic interpolation. Range 50 to 1500 Hz. Confidence = 1 − value of the minimum. Its octave errors account for only about 1 % of notes (see 5.4): contrary to what an earlier version of this document said, YIN is **not** the main measured source of errors.

### 4.2 Volume gates

- Absolute minimum volume `MIN_VOICE_RMS = 0.003` (~−50 dBFS): below it, the frame is unvoiced.
- Relative gate: a frame quieter than 6 % of the "loud" level of the take (90th percentile of voiced frames) is considered breath or noise.

### 4.3 Tuning calibration: `TuningEstimator` (disabled by default)

**Active only with the "Make it more in tune" option** (`AnalysisSteps.CORRECTED`). By default (`AnalysisSteps.AS_SUNG`), the app keeps the sung pitch: on vocadito, calibration did better on 4 excerpts but worse on 7, and cost 3 to 4 points overall (see 5.4).

Problem: someone who sings everything 40 cents flat has correct intervals, but every note falls between two semitones and rounding oscillates randomly. A beginner also drifts slowly over the take.

- Model: **offset(t) = a + b·t** (starting offset + drift speed), fitted over the whole take.
- For each frame, we keep the deviation from the nearest semitone (−50 to +50 cents). These deviations are **circular** (+50 and −50 are the same point). For each candidate drift b (−8 to +8 cents/s, step 0.25), the best a is a **circular mean**. We keep the pair that best aligns the frames with the grid.
- Weighting: YIN confidence × pitch stability (glides say nothing about the reference pitch).
- Before measuring, the pitch is **smoothed over ±100 ms**: this cancels vibrato. Without this smoothing, a ±60-cent vibrato made it look like a 50-cent offset.
- Safeguards: a drift is accepted only if the resulting alignment is good (concentration ≥ 0.6) and clearly better than without drift (+0.3). Otherwise, on a very scattered voice, drifts were "invented" out of noise. If alignment is poor even without drift (< 0.2), no correction is applied.
- **Why a straight line and not a sliding window**: a short window absorbed each note's own errors (the singer seemed in tune when they were not), and a long window lagged behind the drift at the ends.

### 4.4 Note segmentation

**Automatic mode (no pad): HMM + Viterbi** (`ViterbiNoteSegmenter`, in the spirit of pYIN-notes / Tony):

- States: silence + one state per semitone from A1 to C7.
- Emission: Gaussian in cents (σ = 35) around the note, weighted by YIN confidence.
- Transitions: stay on the same note 0.965, stay in silence 0.9, enter or leave silence 0.02, note to note ln(0.03) − 0.4 × distance in semitones.
- Post-processing: pieces shorter than 60 ms are merged with their neighbour, and a short first note one or two octaves away from the second is corrected (attack artefact).
- **Two passes**: the first gives notes, hence a key. The second re-runs Viterbi with a slight cost for entering out-of-scale notes (0.5 × ln(prior)).

**Pad mode**: each press gives one note. Its boundaries are re-aligned with the voice:

0. **systematic offset**: if there is an offset (±400 ms) that makes clearly more presses coincide with voice events (sound onsets, note changes) than no offset, and it exceeds 130 ms, all presses are shifted by that amount (correlation, not median: with short notes, the event closest to an early press is often the previous note). On the author's tablet, presses arrived ~250 ms before the voice; benchmark with a simulated finger 150–300 ms early: 0.36 → 0.70; finger 40–120 ms late: unchanged (0.73);
1. if a sound onset or offset (silence → voice, small gaps ≤ 60 ms filled) lies within ±150 ms of the press, we snap to it;
2. otherwise (legato singing, no silence between notes), we look **just before the press** for the moment where the median pitch changes by at least 0.7 semitone: the finger almost always arrives after the voice;
3. a note ends at the latest when the next one starts;
4. anything sung more than 1 s away from any press is segmented automatically (Viterbi) instead of being lost: on a 40 s take with 3 presses at the start, 3 → 29 notes. No effect on vocadito (the simulated presses cover every note).

This re-alignment on pitch change took the pad mode from 0.52 to 0.68 on the benchmark.

### 4.5 One pitch per note

Confidence-weighted median of the **core** of the note: the 20 % at each edge are ignored, up to 80 ms, because that is where the voice attacks and glides. In pad mode, frames more than 6 semitones from the median are discarded (isolated octave errors). In automatic mode, the median is bounded to ±0.49 semitone around the note chosen by Viterbi: letting it contradict Viterbi cost correct notes.

### 4.6 Key: `KeyDetector`

- Bayesian approach over the 24 keys (12 major, 12 natural minor), with **squared Krumhansl-Kessler profiles** (raw, they were too timid: 68 % confidence on 15 notes of a C scale). Each note votes, weighted by its duration (duration/300 ms, bounded between 0.5 and 2). A note between two semitones votes for both (soft assignment, σ = 0.3 semitone).
- Result: a probability distribution. The displayed confidence is that of the *note set* (major and relative minor combined). The key is only shown to the user if confidence exceeds 60 %.
- For correction, probabilities are "sharpened" (raised to the power 3): a 98 % verdict becomes near-certain, a real hesitation stays a hesitation.

### 4.7 The scale as referee, not dictator

Each note chooses the semitone that maximises `gaussian(sung pitch, σ = 25 cents) × prior(scale)`, with a weight of 0.3 for an out-of-scale note. Result: **only truly ambiguous notes** (whose centre falls within ±8 cents of the midpoint between two semitones) switch towards the scale. A clearly sung note is respected, even out of scale.

In automatic mode, this arbitration is done by the second Viterbi pass (no second correction afterwards, it cost 2 points); its effect is minimal (it only decides within ±1 cent of the midpoint). In pad mode, it is done note by note (`snap`), **only with the "Make it more in tune" option**: by default, the note is the rounded median (arbitration cost 1 to 2 points on vocadito).

### 4.8 Final clean-up (automatic mode)

- **Re-joining** two contiguous pieces (≤ 30 ms apart) that landed on the same semitone.
- **Absorbing hesitations** ("doooo do# doo"): a short note (< 150 ms), close (≤ 2 semitones), squeezed between two pieces of the *same* note at least twice as long, is absorbed. A real fast ornament ("mi fa mi" in equal notes) is left alone.
- **Splitting repeated notes** ("Do-Do-Do" with mere consonants): the pitch does not move and the 46 ms window spills over such short breaks, so the only clue is volume. A note is cut where the volume falls below 35 % of the lower of the two surrounding peaks, if each piece lasts at least 80 ms.

### 4.9 Pitch bend

On export, if the option is ticked, frames are re-centred note by note on the final note. The pitch bend therefore keeps only the vibrato, not the tuning error that the analysis corrected. The pitch bend range (±2 semitones, RPN 0) is written explicitly in the file.

## 5. How it is measured

### 5.1 Automated tests

- 84 JUnit tests on PC at that date (169 on 1 December 2026), including 4 measurements on real voices that only run if the dataset is provided (see 5.3). They cover YIN, Viterbi, real-time segmentation, tuning (constant offset, drift, noise not to be mistaken for drift), key, the analyser (hesitations, repeated notes, late presses, glides, ambiguous notes, deliberate out-of-scale notes, default setting and "Make it more in tune"), MIDI, the full pipeline on each demo scenario, and the author's real takes (5.5).
- 2 on-device tests (`./gradlew connectedDebugAndroidTest`, `AudioFileDecoderTest`): the test builds a real m4a (stereo AAC 48 kHz, like Voice Memos) and a wav, and checks that the import decodes them to mono 44.1 kHz with the right duration and pitch.
- Synthetic validation (demo scenarios, stress tests): useful to check that the code does what we think, but **circular** (the simulated voice follows the algorithm's assumptions). It proves nothing about real singers.

### 5.2 Benchmark on real voices: vocadito

- **vocadito** dataset (CC BY 4.0, https://zenodo.org/records/5578807): 40 solo singing excerpts, 7 languages, singers of various levels, various devices, notes annotated by hand by **two** musicians (A1, A2).
- Run: `VOCADITO_DIR=<folder containing Audio/ and Annotations/> ./gradlew testDebugUnitTest --tests '*VocaditoBenchmark*' -i` (skipped without the variable). After a measurement, run `./gradlew --stop`: the Gradle daemon keeps the variable in memory and would re-run the (long) benchmark on every test.
- **Tuning / test split**: excerpts 4, 8, 12… 40 (10 excerpts) are not used to tune any parameter; the other 30 (DEV) are.
- Two metrics, with a **maximum matching** of notes (like `mir_eval`):
  - "app" rule: onset within ±100 ms, less than a semitone apart, best global transposition (−1, 0, +1 semitone);
  - **standard COnP**: onset within ±50 ms, ±50 cents, no transposition (comparable with the literature).
- **95 % interval** of the gain over the old algorithm, by paired bootstrap over excerpts (1000 draws).
- **Error breakdown** (`errorBreakdown`): each reference note is classified OK / onset shifted (100–250 ms) / semitone / octave / split / merged / other pitch / missed, plus "extra" notes and the median onset bias.
- **Ablation** (`ablation`): each step removed (or added) on its own.
- Simulated pad mode: finger 40 to 120 ms late at the start of each note, released at ±60 ms.
- `VocaditoMidiExport` (variables `VOCADITO_DIR` and `EXPORT_DIR`) exports, for the 4 longest excerpts, the WAV, the app's MIDI, the reference MIDI and a `comparaison.html` page (green = correct, orange = wrong or extra, dotted = missed).

### 5.3 Current results ("app" rule, reference A1)

| Version | DEV (30) | TEST (10, never used for tuning) | COnP DEV / TEST |
|---|---|---|---|
| Old algorithm (Viterbi only) | 0.637 | 0.710 | 0.553 / 0.623 |
| Auto (default) | 0.644 | 0.716 | 0.550 / 0.618 |
| **Pad (default)** | **0.723** | **0.754** | 0.612 / 0.675 |
| Auto + "Make it more in tune" | 0.642 | 0.675 | 0.546 / 0.572 |
| Pad + "Make it more in tune" | 0.692 | 0.693 | 0.585 / 0.625 |
| Annotator A2 vs A1 (reference point) | 0.757 | 0.817 | 0.718 / 0.766 |

Gain of pad mode over the old algorithm: [+0.057; +0.113] on DEV (significant), [+0.010; +0.075] on TEST (only 10 excerpts, wide interval). Automatic mode: minimal gain, barely significant on DEV.

Breakdown (A1, % of reference notes, measured on 20 October):

| | OK | onset shifted | semitone | octave | merged | other pitch | missed | extra | onset bias |
|---|---|---|---|---|---|---|---|---|---|
| old | 65 % | 10 % | 6 % | 0.4 % | 4 % | 6 % | 8 % | 0.2 % | 0 ms |
| auto | 66 % | 10 % | 7 % | 0.4 % | 4 % | 5 % | 8 % | 0 % | 0 ms |
| pad | 65 % | 6 % | **13 %** | 0.6 % | 1.7 % | 9 % | 5 % | 0 % | −17 ms |

The 13 October version of this table gave 71 % OK notes in pad mode: unexplained gap (the overall F-score itself slightly improved), to be checked.

Ablation (DEV, default setting): each step of automatic mode (noise gate, second pass, re-joining/hesitations, volume-based splitting) weighs less than half a point; adding calibration costs 2.3 points in pad mode, adding scale arbitration 1.2 points.

### 5.4 What the measurements taught us (important)

1. **Forcing notes into the scale does more harm than good.** The initial version moved 21 % of the notes, and in 295 cases out of 463 the note was correct before. On real voices, an out-of-scale note sung clearly is almost always intended.
2. **Do not invent drift**: without safeguards, the fit found absurd drifts on scattered voices.
3. **Octave errors cannot be told apart from intended octave leaps** (same duration, same YIN confidence). They weigh only about 1 % of notes. No after-the-fact rule was added.
4. **Tuning calibration is divisive**: better on 4 excerpts (e.g. vocadito 37: 0.69 → 0.78, singer visibly between two notes), worse on 7 (e.g. vocadito 24: 0.66 → 0.44). On average it costs, hence the "as sung" default and the option.
5. **Real overfitting**: before the tuning/test split, several steps seemed useful on the 40 excerpts but did *worse* than the old algorithm on the 10 held-out excerpts. Any new idea must be validated on TEST.
6. **The pad fixes segmentation, not pitch**: with it, almost no more missed or merged notes, but semitone errors become the first cause of failure (13 %).
7. **What vocadito cannot measure**: intention ("beginner's wrong note", a singer who wants one note but sings another). The annotation records what is sung. "Query by humming" datasets (reference = score) would be the ideal tool: MTG-QBH (CC BY 4.0) does not have the songs' notes, and MIR-QBSH can no longer be downloaded (official link returned 404 in October 2026). What remains is the user's own voice, through import.

### 5.5 The author's real takes (`MesPrisesTest`)

Takes on the tablet, in a noisy room, with the pad, on well-known songs: 2 × "Au clair de la lune", "Happy Birthday", "Frère Jacques" (45 notes). Only the measurements (YIN frames, presses) are in the repository (`app/src/test/resources/prises`), not the sound. A note is correct if the *melody* is: alignment (longest common subsequence) with the expected melody, up to the best transposition. This is the only measure of intention available.

| Setting | Correct notes |
|---|---|
| As sung (default) | 26 / 45 |
| "Make it more in tune" | 29 / 45 |
| Scale imposed = the one the voice sings in (worse of the 2 plausible tonics) | 32 / 45 |
| Best of the 12 major scales, chosen afterwards (upper bound, not achievable) | 39 / 45 |

What it teaches:

1. The author's voice lands ±20–50 cents from the notes, **with no regular offset** (circular concentration 0.1 to 0.3): no global re-alignment can fix that.
2. **The scale helps, but only halfway**: some notes are clearly sung a semitone off, on a note that is *also* in the scale (e.g. the "fa" of Frère Jacques sung almost on "mi").
3. **Guessing the scale from the voice alone** is hard when every note is this uncertain: several scales fit equally well.
4. Noise loses notes (presses where the voice is detected only 5 to 30 % of the time).
5. Contradiction with vocadito (where "Make it more in tune" costs 3 points): on these takes it gains 3 notes. vocadito records what is sung, these takes what was intended. Only 4 takes: indicative.

## 6. Known limits and open problems

- **Semitone errors in pad mode** (14 % of notes): first remaining cause of error. Leads: note edges still included in the median, notes actually sung between two semitones, annotation disagreement.
- **Note onsets**: 7 to 10 % of notes at the right pitch but shifted by 100 to 250 ms; in pad mode, onsets are on average 17 ms too early.
- **Segmenting legato singing without the pad**: long notes sometimes split, fast notes sometimes merged (vocadito 2: 53 %).
- **YIN**: octave errors (~1 %), no multiple candidates like pYIN.
- **Audio feedback and editing**: you can listen to the result on the piano and correct a note (pitch, and since then position, length and velocity in the zoom view), but you cannot yet replay your own voice.
- **Composition**: since 24 November, projects have a shared tempo (see section 10). Still missing: exporting the whole project as one MIDI file, per-track instrument or volume.
- **Analysis only after stopping**: real time is used for display only.
- **First tests on the author's real voice** (Samsung tablet, "Au clair de la lune" with the pad): after fixing the microphone and press timing, 10 correct notes out of 10 presses (the 11th note had no press). Typical remaining error: a note sung ~40 cents sharp that tips over to the neighbouring note, also in the scale (undecidable automatically).
- **Minor keys**: only natural minor is modelled.

## 7. Next steps (to be validated on DEV **and** TEST)

1. **More takes by the author on well-known melodies**, in quiet conditions and with the metronome (5.5 has only 4, in noise). To be added to `MesPrisesTest`.
2. **Automatic choice of calibration, take by take**: detect when a voice stays consistently near ±50 cents (the case where calibration helps, e.g. vocadito 37) and enable it only then.
3. **Semitone errors in pad mode**: analyse the cases (where the median falls, what share of the note is a glide), try a more centred median window, or Viterbi constrained to a single note per press.
4. **HMM with durations** (attack → stable sub-states, like pYIN-notes) and emission weighted by pitch stability (fewer false D's in a C→E glide).
5. **YIN with multiple candidates** fed to Viterbi, or a light neural model (PESTO, CREPE, FCPE, Basic Pitch; licences and sizes to check) via ONNX Runtime, first evaluated in the PC benchmark.
6. **Interface for undecidable errors**: playback and wheel correction exist; what remains is highlighting uncertain notes (HMM posterior probabilities) and offering the alternative in one tap ("E or F?").
7. **Pad presses as a clue in the HMM** rather than imposed segmentation (a forgotten or doubled press would no longer break everything). Big job.
8. **Non-linear drift** (Kalman filter): to be validated on long takes, impossible on vocadito.
9. **Guessing the tempo without a metronome** to snap notes to the beats: jointly search for tempo and beat positions from note onsets, follow a varying tempo, convert to musical time then write at the project BPM. The ×2 / ÷2 ambiguity to be resolved by the user. The old `estimateGridMs` (median of gaps, without beat positions) is still in `Quantizer.kt` but no longer used.

## 8. Environment and practical pitfalls

- Windows 11, Android Studio, Kotlin 2.2, AGP 9.4, compileSdk/targetSdk 37, minSdk 24, Jetpack Compose.
- On the command line, `JAVA_HOME` must point to Android Studio's JDK (`C:\Program Files\Android\Android Studio\jbr`).
- The current emulator is a tablet running Android 12. To put a file on it (iPhone take, etc.): drag it onto the emulator window (it lands in Downloads), or `adb push`. Under Git Bash, prefix with `MSYS_NO_PATHCONV=1`, otherwise `/sdcard/...` is rewritten as a Windows path.
- **Old Android 17 emulator (API 37, preview)**: a kernel process would hang (`kworker … cgroup_release` in state D), and stopping apps froze. Result in Android Studio: "Couldn't terminate previous instance of app". Workaround: `adb shell run-as com.example.voicetomidi kill -9 <pid>`. Real fix: an API 35 or 36 emulator.
- Number formatting: the machine uses a French locale. Any text meant for a machine (SVG, CSV, JSON) must use `Locale.ROOT` or `Locale.US`, otherwise decimals come out with a comma.
- To retrieve an exported MIDI from the emulator: Android Studio → View → Tool Windows → Device Explorer → `sdcard/Download`.

## 9. Open questions for an agent who would like to help

- Which pitch detection model that can be embedded on Android (size, latency, licence) would give the best gain on vocadito compared with YIN?
- How can legato singing be segmented more reliably without the pad (soft attacks, voiced consonants such as "l", "m", "n")?
- Is there a reliable way to tell an octave error from an intended octave leap (harmonics, timbre, context)?
- Which metric would best reflect "this MIDI is usable as is in FL Studio"?
- For the "beginner's wrong note", should there be automatic correction, or rather help with manual correction?

---

## 10. Update of 24 November 2026 — project tempo

- Each project stores a `bpm` (40–300, 120 by default). The last BPM chosen is kept in `projets.json` (`lastBpm`) and offered for new projects and takes.
- A "Project tempo" card, in Project and Melody, reuses the existing theme: compact 72 dp wheel (vertical drag, 3 dp per BPM) and an "Adjust to the chosen tempo" button next to it. The BPM can be changed during playback; during capture/analysis the setting is disabled to keep a consistent take clock.
- The button snaps the notes to a sixteenth-note grid. In Melody, it enables snapping for playback, export and sending; in Project, it snaps the saved tracks. It does not automatically detect the tempo of freely sung voice.
- Each track keeps `sourceBpm` with its source notes. `notesAtTempo(bpm)` computes the displayed/played times without distorting the sources at every change. Old JSON files remain readable: BPM and source tempo default to 120 when the new fields are missing (times unchanged).
- Melody opened from a project takes its BPM; new takes get the matching count-in. The tempo at the start of the take remains the reference for slowing down/speeding up afterwards. Sending specifies the source tempo to the target project.
- `TempoRenderer` (pure Kotlin) synthesises a soft polyphonic keyboard; `TempoPlayer` streams it through `AudioTrack`. One shared clock drives the notes, another the oscillators: the BPM changes without transposition and without reloading a file. The cursor accounts for the samples actually played by the output. The pitch bend of the Melody preview is kept.
- The preview now uses this synthetic keyboard; the export is still a MIDI file, whose timbre depends on the instrument chosen in the DAW. Listening to a single note in the wheel kept Android's MIDI synthesizer at that time (replaced by the sampled piano since, see below).
- Tests added: preservation of musical times and pitches, JSON migration, saving tempos, snapping after a BPM change, clock continuity, 440 Hz frequency unchanged, seek and silence; Android Compose test of BPM during playback, snapping and re-reading projects.
- Transcription accuracy and automatic tempo detection are unchanged. The sound rendering remains to be validated by ear on a real device.

- Tap tempo: compact button next to the wheel, BPM computed from the second tap then stabilised over the last six intervals. Double taps that are too fast are ignored; a pause of more than 1.5 s or a manual setting resets the series. The BPM goes through the same update and save path as the wheel.

- The Tap tempo button now opens a compact floating panel (maximum width 320 dp) with a 180 dp tall tap target and the live BPM. Opening does not count as a tap; closing the panel keeps the chosen BPM.

## 11. Update of 30 November 2026 — playable drum kit

The Drums mode replaces the "Coming soon" screen. It shows a four-row grid (Crash, Hi-hat, Snare, Kick), then a drum kit drawn in Canvas: the theme's matte red, drop shadows, two cymbals and two drums. No external asset, no dependency added.

- `DrumInstrument` defines GM notes 36 (kick), 38 (snare), 42 (closed hi-hat), 46 (open hi-hat), 49 (crash). Opening is an articulation of the hi-hat, not a fifth element.
- The first touch plays immediately and starts the take. Holding the hi-hat for 350 ms replaces the recorded hit with an open one, with no duplicate; the sound opens while held. A new closed hi-hat cuts the previous tail. The four elements can be played with several fingers.
- Originally, `DrumSynth` generated deterministic PCM samples (since replaced by `DrumSampleBank`, see "Provided sounds"). `DrumSoundPlayer` preloads them into SoundPool off the UI thread: taps do not prepare a MediaPlayer. The first preparation shows a waiting state and disables the elements until loaded.
- `DrumsViewModel` keeps the take in memory within the activity: record/stop, playback, confirmed clearing, BPM and snapping. The source tempo is kept and resuming after a BPM change re-times the source dates. `quantizeDrums` preserves polyphony and cymbal durations (the monophonic cleaner of Melody must not be used).
- Playback and projects use `TempoPlayer`/`TempoRenderer` with a separate `drumNotes` parameter from melodic notes: a single clock and drum sounds, without turning GM numbers into piano notes. Sounds keep their timbre when the tempo changes.
- MIDI export via `MidiFileWriter.writeDrums` on channel 10 (index 9). `writeTogether` keeps its melodic contract; it is not used to play mixed projects.
- Sending to an existing or new project via the usual sheet; "Add drums" is active in a project and takes its BPM. `DRUMS` tracks and notes already existed in the JSON: no format change needed. Drum strips use the instrument rows.
- Navigation: `drumsTargetId` follows the same model as `melodyTargetId`. Returning to the project and the transitions respect depth; leaving the screen or putting the app in the background stops sounds and the take.

Tests added: polyphony of snapping, MIDI channel, WAV validity, sound differentiation, hi-hat conversion, end of mixed playback; Android test of the four hits, holding, and sending/saving. The sound remains to be validated by ear on a physical device.

### Provided sounds — 30 November 2026

The synthetic sounds are replaced by the five WAV files provided by the user in `Untitled_Message.zip`: kick "stare", snare "hidden", closed hi-hat "broken", open hi-hat "SHADY" and crash "18 in crash4". The files are embedded in `app/src/main/resources/drums/`, with the source names and checksums in `sources.json`.

The originals (four stereo floating-point WAVs, one Vorbis crash wrapped in an FL Studio WAV) are converted outside the app to 16-bit mono PCM 44.1 kHz, without volume normalisation or trimming of the end. The crash lasts about 8 seconds. `DrumSampleBank` reads the embedded WAVs: the same bank serves SoundPool and TempoRenderer, including for saved projects. The audio cache includes the WAV checksum so the old synthetic sounds are never reused. The duration of percussion notes and of the project follows the real samples; changing the BPM does not cut their resonance. The MIDI still contains GM notes, not the audio files.

## 12. Beatbox → MIDI — 30 November 2026

In Drums, the "Drum kit" and "Beatbox" tabs share the same notes, samples, tempo, export and sending to the composition. Beatbox offers the microphone, audio import, a level meter, personal training and correction of a hit by touching the grid. The final analysis happens after stopping, like the Melody version. The instrument sound is not played back during microphone capture to avoid acoustic feedback.

Architecture:
- `BeatboxPipeline` reuses `AudioSource`, `AudioCaptureManager` (VOICE_RECOGNITION then MIC), `toAnalysisWindows` and the 2048/512 constants of `VoiceToMidiPipeline`. Capture limited to 3 minutes; PCM kept in memory only; stops on back/background.
- `BeatboxAnalyzer` measures RMS, estimates noise, detects attacks from energy rises and spectral flux, with a 60 ms refractory period and a cut after silence. Events are timed within the audio, never at the moment the analysis ends. The first event of a new phrase is moved back to the start of that phrase.
- `BeatboxFeatures` computes an FFT/Hann spectrum, MFCCs of the attack and of the sound, duration, centroid, flatness, low/high ratios, zero crossings and decay. YIN, already used for Melody, provides a voicing cue; its pitch alone cannot identify non-harmonic percussion.
- `BeatboxClassifier` uses nearest neighbours, normalised per dimension. The generic model contains 1008 voice examples (descriptors only), from 21 AVP participants. The 7 participants whose id is divisible by 4 are excluded from training.
- "Learn my sounds" records at least three isolated examples per instrument. When all five classes are learned, personal examples replace generic ones. Each manual correction also labels the corresponding descriptor. `BeatboxProfile` saves the descriptors locally in `beatbox_profile.json`, without keeping the recorded voice. *(Later superseded: ten examples, four classes, see below.)*
- Uncertain decisions are flagged "to check". The generic corpus does NOT annotate a vocal crash: the generic crash proposal is a low-confidence heuristic, not a model validated on vocal crashes.
- Explicit mapping requested: kick C1 = 36; snare D1 = 38; hi-hat F#1 = 42; open hat A#1 = 46; crash C#2 = 49. Octave names here follow the C1=36 convention; the numbers and MIDI channel 10 do not depend on how the DAW displays them.

Initial measurement on the AVP Personal subset (isolated sounds): 787 TEST reference events, 886 proposed attacks, 750 matched within ±50 ms. Attack F1 0.897; class accuracy on matched attacks 0.527; class + attack F1 0.472. These generic results are insufficient to promise reliable transcription of any voice.

A trial with the first three examples of each class from each TEST person, then classifying the other examples with only these personal examples, gives 579/666 = 0.869 over four classes. This uses the start of the same repetition recordings, without vocal crash and without a change of session: it is not a guarantee on the user's voice nor a measurement validating five classes.

Reproduction: provide `BEATBOX_CORPUS` (root of AVP Personal), optionally `BEATBOX_MODEL_OUTPUT` and `BEATBOX_REPORT`, then `gradlew testDebugUnitTest --tests '*BeatboxCorpusBenchmark*'`. The benchmark is skipped without the corpus. Stop the Gradle daemon after a run with the corpus variables.

Sources: AVP-LVT corpus, Alejandro Delgado Luezas, CC BY 4.0, https://doi.org/10.5281/zenodo.5578744; personal training method inspired by BeatBox (AVI 2014), https://homes.cs.washington.edu/~jfogarty/publications/avi2014.pdf. Credits and the training/test split are embedded in `resources/beatbox/NOTICE.txt`.

### Automatic beatbox snapping

After a Beatbox capture or import, snapping is enabled automatically on a sixteenth-note grid (four subdivisions per beat) at the chosen BPM. Hits slightly early or late join the nearest subdivision. The same result feeds the grid, playback, MIDI and sending to the project. Raw times are kept in memory and snapping is recomputed after a BPM change; velocities, instruments, polyphony and real sample durations are preserved. Voice training remains based on raw attacks. The tempo must be chosen to match the rhythm played: snapping does not guess a change of rhythmic intention.

### Voice training and replay

The compact "My sounds" button, next to the Beatbox choice, opens a dedicated bottom panel. Each percussion offers a model sound (drum sample), a recording of ten spaced repetitions, replay of the last validated take and independent retraining. A take with fewer than ten attacks keeps the old examples and the previous audio. A valid take replaces the examples of that percussion only with ten descriptors. Historical three-example profiles remain readable.

To allow the requested replay, the validated training take is now saved locally in the app's private storage (`beatbox_KICK.wav`, etc., 16-bit mono PCM at the capture rate). This replaces the previous rule "descriptors only, no voice kept" for training only. Ordinary rhythm takes stay in memory. MediaPlayer replay is stopped before any capture and when leaving the screen or the app. The panel indicates this local storage.

### Reducing confusion between percussion sounds

Personalised classification now replaces generic examples class by class as soon as a sound is learned: a partial profile must no longer mix its examples of one class with hundreds of other voices of that same class. A balanced score per percussion combines the closest personal neighbour and the centre of its examples, rather than a global vote sensitive to the number of examples.

`PersonalBeatboxMetric` standardises the 34 features then learns their within-class covariance to reduce the weight of vocal variations and correlated dimensions. Regularisation: 80 % within-class covariance + 20 % identity if each learned class has at least eight examples; regularised diagonal fallback for small profiles. Solved by Cholesky in pure Kotlin, without a new Android dependency. The descriptor format and already saved training remain compatible.

Confidence compares the best score with the competitor from another percussion, and penalises sounds far from the profile's range. The generic model keeps its previous decisions but its confidence is also limited by the competitor's proximity. Ambiguous cases are still proposed on the grid and flagged "to check". The My sounds panel reports repeated confusion between classes through an internal leave-one-out check; this is retraining advice, not an independent measurement. This check runs off the UI thread.

Measurement on the seven AVP TEST participants excluded from parameter selection (the 21 other participants were used to compare variants): with three personal examples per class, 600/666 = 90.1 % vs 579/666 = 86.9 % before; with ten examples per class, 452/470 = 96.2 % vs 449/470 = 95.5 % before. Of the 367 proposals not flagged "to check", 366 are correct; 103/470 remain flagged, decisions are not removed. Calibration and evaluation repetitions come from the same files of isolated sounds, with four classes, without crash: this result is not a guarantee of performance in another session, a fast phrase, a different microphone or the user's voice. The generic model keeps 52.7 % on matched attacks of the same TEST.

The benchmark compares the previous reference, frozen in `benchmark/LegacyBeatboxClassifier.kt`, with the new classification, on exactly the same examples. Regression tests cover partial profiles, two acoustically identical classes, sounds far from the profile, generic confidence and the five MIDI notes.

### Crash removed from voice detection

At the user's request, Beatbox recognises and learns only kick, snare, closed hi-hat and open hi-hat. The crash is excluded from personal, generic, metric and heuristic examples, even if it appears in an old profile. The My sounds panel hides it. Old profiles and voice files are kept, and their four other classes remain usable. The crash can still be played on the kit, exported in MIDI as 49/C#2 and selected by manual correction. The previous corpus results document the earlier class policy.

### A snare must not produce several notes

The problem confirmed by the user is a re-triggering of the attack on the noisy tail of the same snare. `BeatboxAnalyzer` now keeps the envelope of the previous event: after the 60 ms refractory period, a new attack requires either three windows of silence (~35 ms), or a dip below 40 % of the lower of the two peaks and a new peak reaching at least 55 % of the previous one. The continuous fluctuations of a "psh" therefore stay in the same segment before timbre extraction and classification. Dips/silences are tracked in linear time, without rebuilding lists per candidate. The maximum volume of a segment is also limited to its true end, not to the next distant event.

Regression tests: a snare with irregular breath gives one hit; five separate snares give five hits; two hi-hats and two snares 100 ms apart remain distinct. The generic model is recomputed with this segmentation on the same 21 AVP TRAIN participants (1008 examples), still excluding the seven TEST participants.

Attack measurement on the 787 AVP TEST references: before, 886 proposals / 750 matched / 136 false attacks; after, 758 / 731 / 27. Precision 96.4 %, recall 92.9 %, F1 94.6 % (89.7 % F1 before). Grouping therefore removes 109 additional false attacks, at the cost of 19 fewer matched reference attacks. This measurement concerns isolated sounds from the corpus, not the hits actually made by the user. Generic class accuracy on matched attacks: 56.8 %; after ten personal examples per class: 433/451 = 96.0 % on the remaining repetitions of the same files, without another session or crash.

Existing personal profiles remain readable. Training done with snare sub-fragments can be redone with the Restart button in My sounds to learn complete segments. Personal WAV files are never included in deliverables. `BeatboxPersonalRecordingBenchmark` allows an optional local diagnosis via BEATBOX_PERSONAL_FOLDER and BEATBOX_PERSONAL_REPORT; it is skipped without these variables.

### Beatbox "One by one"

In Beatbox, the Free / One by one choice adds a guided path Snare → Kick → Hi-hat. The user can also directly choose one of these percussion sounds or the open hi-hat; the crash remains excluded. Each take is a separate attempt: listen to the take alone, Redo (discards only the attempt) or Validate (replaces only the layer of that percussion). Other validated layers are kept. Mode and percussion changes are disabled while an attempt awaits a decision; the draft cannot be exported. The BPM can change during replay and before validation.

Guided capture reuses a four-beat count-in from Metronome, like Melody, but without clicks while playing. The audio origin is placed in the microphone timeline via `AudioSource.audioPositionMsAt`; a test source uses four beats in its own samples. The count-in is cut before segmentation. Each layer starts at the same zero after the count-in, and initial silences are preserved (a snare on the second beat is not moved to the first). Onsets are snapped to the BPM grid and playback uses the existing samples.

`BeatboxClassifier.classifyForInstrument` looks for proximity to the examples of the chosen percussion, personal or generic, and widens its timbre tolerance. Accepted attacks necessarily keep that percussion even if free classification would prefer another class. This mode does not generate a note for every noise: segmentation with silence, RMS threshold, re-trigger protection and rejection of very distant timbres remain active. Validating a take does not add it automatically to the voice profile, so as not to train the free mode on tolerated but mislabelled sounds. The thresholds of the guided mode remain to be validated on the user's voice.

Sending a guided rhythm uses `ProjectsViewModel.addDrumLayers`: one track per percussion (Snare, Kick, Hi-hat, etc.), common start, source BPM kept, unique names and the usual JSON storage with no format change. The MIDI export of the complete take keeps channel 10. Layers and the attempt stay in memory in the ViewModel during navigation, like the usual take.

### Replaying the guided line

A full-width "Listen to the [percussion] line" button lets you listen to the attempt, then remains available after validation to replay the line just made. Selecting an already validated percussion lets you listen to that line alone. The bottom button is active from the first attempt; it plays the attempt line, then becomes "Play all" for the validated layers. `playingLine` distinguishes isolated playback from full playback; switching from one to the other starts the new playback directly. What you hear is the transcribed drum line, at the chosen BPM.

### Higher microphone sound threshold

Beatbox captures (free, One by one and training) use an RMS attack threshold of 0.03, ten times the 0.003 floor used before, with a minimum peak of 0.0375. Background noise can raise this threshold further. Sound tails are still segmented with the lower closing threshold, to preserve timbre and resonance. Imports and benchmarks keep their previous sensitivity via the `minimumRms` parameter of `BeatboxAnalyzer`. Insufficient sound triggers a message asking the user to move closer to the microphone. The filter measures the received level, not the distance: a very loud distant noise can still exceed the threshold. The corpus figures describe file analysis, not this new close-capture filtering.

### Audible metronome and filtering of its pickup

Beatbox offers "Listen to the tempo · [BPM]" before the take and "Mute the metronome" to stop this preview. Changing the BPM restarts the preview at the chosen tempo. Free and One by one takes now play a continuous click at the capture BPM; One by one keeps its four count-in beats. Voice training remains without automatic audible click. Playing a line, recording a new take, model sounds and leaving the screen stop the isolated preview. Stopping a take cuts its metronome. The BPM stays locked during capture, as before.

The Melody metronome keeps its existing noise click. `Metronome(beatboxTone=true)` uses a 6 kHz sine with a 30 ms sin² envelope, gain 0.25 on the accented beat then 0.15. `BeatboxClickFilter` applies two notch filters (Q=8) at this frequency, and one notch on the second and third harmonics present below Nyquist. Filter states are kept from one microphone block to the next. Filtering takes place in `BeatboxPipeline` before level measurement, PCM storage and segmentation, in every capture (including training and controlled sources). Imports are unchanged. The high minimum volume requested earlier remains active.

This rejection acts on narrow frequencies, never by removing the windows around the beats: hits played exactly on the metronome are still analysed. Features of old profiles remain compatible, but very narrow timbres near the removed frequencies may be attenuated. The filtering is not full acoustic echo cancellation: distortion, speaker volume and real room acoustics remain to be tested on the user's device.

Tests added: loud clicks with echo and no detected note, real percussion overlapping the clicks preserved, ±40 Hz frequency drift and exact continuity between blocks. The guided Android test also checks the tempo preview, its BPM update and its stopping. Earlier corpus measurements remain file-analysis measurements; they do not validate complete acoustic isolation on a phone.

### Sensitivity adapted to a headset microphone

After the user switched to earphones with a microphone, the floor of Beatbox captures goes from RMS 0.03 to 0.008 (minimum peak 0.01 instead of 0.0375). This applies to free mode, One by one and training. The adaptive noise threshold, metronome filtering and double-trigger protection are kept. Imports keep the previous threshold. A test checks that a weak snare previously rejected now passes, while an even weaker hit is still filtered out. Real behaviour depends on the level delivered by the earphone microphone.

The click filter moves to three stages of notch rejection on the fundamental (Q=8), with its harmonic notches unchanged. This adaptation goes with the 0.008 floor: in the controlled test of a loud click detuned by ±40 Hz, the maximum residual RMS goes from about 0.0100 to 0.0018, below the lowered opening threshold.

### Shared rhythmic grid — Melody and Drums

The graphs use a 4/4 grid with sixteenth notes: bar starts in thick red, main beats thicker, finer subdivisions. A 20 dp ruler shows bar.beat markers (1.1, 1.2… 2.1) in bold; markers are spaced automatically to stay readable on long takes. The grid is also visible before the first note and in the note-editing zoom view. The compact composition strips keep the lines, without a numbered ruler.

`BeatGrid` computes positions from a fixed origin and the BPM without accumulating rounding errors; `TimeGrid` shares the drawing and density handling. Drums uses its current time and BPM. Melody keeps the time reference of the take, like its notes and curve: `gridBpm` and `gridOriginMs` follow the source tempo and the origin of the first beat after the count-in. This origin is updated with the microphone clock during capture. Changing the playback tempo keeps the musical positions of the markers. Note and cursor gestures stay expressed in their usual reference; the four Drums touch zones are shifted by the height of the ruler.

The grid is visual: this change adds neither automatic quantisation nor changes to pitches, durations or velocities. The chords and note editor of the merged version are kept. Tests of sixteenth/beat/bar positions, count-in and a scrolling window, absence of drift at 93 BPM; Android check of Drums notes and of moving a note in the zoom view.

### Shared automatic snapping of notes and percussion

Snapping is now active by default for Melody, the drum pads and Beatbox (free and One by one). Raw times remain available; display, playback, MIDI export and sending use the snapped times. Melody can still disable snapping in its settings; without a project tempo, it uses the source BPM and the zero of the take, without inventing a count-in.

`snapToBeatGrid` chooses between the two neighbouring sixteenth notes. Distance dominates; a small penalty of 0.04 step for eighth notes and 0.08 step for sixteenth notes favours the main beats only in almost equidistant situations. A position already on the grid is kept. This choice is a local rhythmic heuristic, not a certain recognition of intention nor a BPM detector. Pitches, classes and velocities are preserved. Melodic note ends are also snapped, with positive duration; notes brought to the same attack stay distinct. Percussion keeps the exact duration of its sample and its polyphony.

Tests: ambiguous times, exact syncopations, BPM 40/93/120/300, origin with count-in, absence of drift and idempotence, preservation of close notes and cymbal resonances.

### Transposing the melody by octave

Under the piano roll, the "−1 octave" and "+1 octave" buttons shift all notes by twelve semitones per press, as a global manual correction. Chords follow their roots; rhythm, tempo and velocities are preserved. The drawing, playback, MIDI and sending to the project use these same corrected notes. Ongoing playback resumes at the cursor after the change. The controls appear after the take and are disabled if the melody with its chords would leave the MIDI range 0–127, without clipping intervals. Drums are unchanged.

### Soft sampled piano and chords

The preview piano is replaced by an adaptation of Alexander Holm's Salamander Grand Piano V3 (CC BY 3.0). Thirty samples from the soft v4 layer, spaced three semitones apart from A0 to C8, are embedded in `resources/piano`. Conversion to mono PCM16 44.1 kHz, offsets and "retuned" tuning correction from the SFZ, gentle 6.5 kHz filter, eight seconds maximum and fades; no artificial sustain loop. MIDI extremes are transposed from the nearest sample. `sources.json` keeps the checksums, the source revision and the transformations; `LICENSE.txt` and `NOTICE.txt` are embedded and an attribution appears in the Melody settings. The script `tools/prepare_soft_piano.py` reproduces the files with standard Python and ffmpeg; no new Android dependency. This piano does not come from LABS.

`PianoSampleBank` is preloaded by the audio thread before starting AudioTrack, with no file read when a chord is triggered. `TempoRenderer` reads the samples with linear interpolation and applies pitch bends; the musical clock remains independent of pitch. 160 ms release, piano gain adjusted progressively to polyphony (1/square root of the number of voices), without changing the drum gain. The mixer loops avoid allocating iterators for every sample. The drum WAVs and their rendering are kept.

The note wheel, chord preview, takes and projects now all use the same `TempoPlayer`; note/chord previews no longer go through Android's MIDI synthesizer or temporary files. A new audition replaces the previous one and stops full playback; leaving the screen and a new take stop auditions. Exported files remain MIDI with the same notes: the sounds heard in a DAW depend on its instrument.

Checks: fundamentals of six simultaneous notes, headroom before clipping, end of notes and samples, pitch stability after a BPM change, pitch bend, seek, project/drum tests and a WAV preview produced by the app's engine. Real listening on the tablet remains to be validated by the user.

### Floating player restored after merging versions

The floating player, missing from the base merged version, is reintegrated at the root of `MainActivity`. It appears as soon as a project exists, on Home, Composition, Melody and Drums. A draggable 128 dp square: project choice, play/pause, opening its composition, and BPM/progress. Its relative position is remembered and bounded to the visible area; the selected project is kept in `projets.json`, with fallback to the last project if it is deleted or the file is old. The settings of the new grid, automatic snapping, octave and sampled piano are kept.

Internal navigation neither stops nor resets the project being played. Putting the app in the background pauses it. During capture/analysis, the player stays visible but its controls are locked to keep a fixed clock. A take started over the playing project takes its BPM and the position actually heard (`BackingTake` + microphone clock), without a new count-in; Melody and Drums keep this placement when sending to the project. The time reference of the Melody grid is also updated during the overlaid take.

The Android test `FloatingProjectPlayerTest` covers dragging, the menu, Project → Drums navigation without interruption, pad and guided Beatbox capture over playback, a demo melody overlaid, saved selection and deletion of the selected project. `BackingTakeTest` tests check compensation for the delayed microphone start.

### Loop playback — four fixed bars

Melody, Drums and the full project offer the same selectable "Loop · 4 bars" button. The section played is always [0, 16 beats[ (four 4/4 bars) at the chosen BPM: 8 s at 120 BPM, 3.2 s at 300 BPM. A shorter take waits in silence until the end of the four bars; attacks located after this section are not played while the loop is active. Takes, tracks and MIDI exports remain complete and unchanged. Enabling it during playback restarts from the beginning; disabling it returns to normal playback. Melody/Drums keep the choice in memory; the project stores `loopEnabled` in its JSON (`optBoolean` false for old files), and the floating player uses this choice.

The repetition is done in `TempoRenderer`, in the existing AudioTrack stream, without recreating the player between laps. The reference clock remains monotonic; only the scheduling phase of notes and cursor returns to zero every 8000 ms at the reference tempo. Fractional overruns are kept to avoid rounding drift; BPM changes keep the musical duration of sixteen beats. Pitch bends restart from their initial state. Long notes are released at the boundary, with their usual fade, and cymbal tails continue without being cut. Composition shows a four-bar duration and strips when the loop is active. The controls are disabled during capture/analysis.

Tests: short take with silence until the return, attacks outside the section excluded, crash tail crossing the boundary intact, pitch and pitch bend on the next lap, variable BPM and JSON migration. The Android flow checks the three buttons, their active/inactive state, the cursor returning after four bars and the preservation of data/export.
