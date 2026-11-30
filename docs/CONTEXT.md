# CONTEXT — everything you need to know to develop the Drums part of VoiceToMidi

*English translation of [`CONTEXTE.md`](../CONTEXTE.md). Written on 27 October 2026 for the AI agent (and the developer) taking over the **Drums** part. Read it in full before touching the code. The details of the Melody algorithms are in [`PROJECT_STATUS.md`](PROJECT_STATUS.md); this file focuses on what is needed to build the Drums and connect them to the rest.*

> **Update of 1 December 2026.** The Drums part is now done (playable kit, Beatbox, sending to projects). Sections 1 to 12 give the original context; what exists today is described in the dated sections of [`PROJECT_STATUS.md`](PROJECT_STATUS.md) (section 10 onwards: project tempo, drum kit, provided sounds, Beatbox, time grid, automatic snapping, octave, sampled piano, floating player, 4-bar loop), which take precedence in case of contradiction. The drum sounds come from the provided WAV files (`DrumSampleBank`); the old `DrumSynth` no longer exists. Today: **169 JUnit tests on PC**, 7 of which are skipped on purpose.

---

## 1. The project in one minute

VoiceToMidi is an **Android** app (Kotlin, Jetpack Compose) that turns a **sung** melody into a **MIDI** file, to be imported into music software (FL Studio for the author, Eliott).

The vision: **a small pocket studio for someone who doesn't know music**.

```
Home
├── Melody       you sing → the app writes the notes            (done)
├── Drums        you create a rhythm (kit, beatbox)              (done)
└── Composition  projects; a project = tracks (melodies + drums) that play together
                 → eventually, a complete exportable production
```

The intended flow: make a melody → send it to a project; make drums → send them to a project; in the project, listen to everything together, mute tracks, export.

## 2. What the author expects (must be respected)

- **Simple, clear, playful.** "Like an Apple app": one main action per screen, short sentences that say what to do, no jargon. Clarity comes before colour.
- **No musical knowledge required.** No technical terms on screen without explanation (write "Snap the notes to the tempo", not "quantize").
- **For beginners and experienced users**: beginners must succeed without any setting; experienced users find their DAW landmarks (BPM, mute, MIDI).
- **The result must be usable in FL Studio**: clean MIDI export, at the right tempo.
- **Language: French everywhere** (interface, comments, commit messages, docs). The interface addresses the user informally ("tu": "Touche le bouton rouge et chante ta mélodie"). *(English translations of the docs were added for the course assessment.)*
- **What you create can always be exported** to MIDI and sent to the composition.
- The author tests on a **Samsung Galaxy Tab A8 (SM-X200, Android 13)**, in an often noisy room, and on the emulator.

At the time of writing, the author had not yet decided **how** a rhythm is created in Drums mode (see § 9: ideas, to be validated with him).

## 3. Install, build, test

- **Android Studio** (latest version). Java and Gradle are downloaded automatically (`gradle/gradle-daemon-jvm.properties`: JDK 25 via foojay).
- Versions: AGP **9.4.1**, Gradle **9.6.0**, Kotlin **2.2.10**, Compose BOM **2026.02.01** (Material 3), **compileSdk/targetSdk 37**, **minSdk 24**. Libraries in `gradle/libs.versions.toml`.
- Tests on PC: `./gradlew testDebugUnitTest` (90 tests at the time of writing, 169 today, some skipped on purpose: measurements on the vocadito dataset, enabled by the `VOCADITO_DIR` variable).
  - On Windows from the command line: `set JAVA_HOME=C:\Program Files\Android\Android Studio\jbr` first.
  - After a run with `VOCADITO_DIR`, run `./gradlew --stop` (the daemon keeps the variable).
- On-device tests: `./gradlew connectedDebugAndroidTest`.
- Run: Android Studio's ▶ button (phone in USB debugging or emulator).
- **Emulator microphone**: disabled by default, it only delivers silence (the microphone indicator still lights up). Emulator **⋯** button → **Microphone** → "Virtual microphone uses host audio input", to be re-enabled at every start.
- Pitfalls: the author's machine uses a **French locale** (any text for a machine — JSON, CSV, SVG — must use `Locale.ROOT`, otherwise decimals come out with a comma). Under Git Bash, prefix `adb` with `MSYS_NO_PATHCONV=1` for `/sdcard/...` paths. More pitfalls: `PROJECT_STATUS.md` § 8.

## 4. Code organisation

```
app/src/main/java/com/example/voicetomidi/
├── MainActivity.kt   navigation between screens (see § 6)
├── audio/            microphone (AudioCaptureManager), file import (AudioFileDecoder),
│                     demo voices (SyntheticVoiceSource, DemoScenario), Metronome,
│                     take diagnostics (TakeDiagnostics)
├── pitch/            YIN pitch detection
├── pipeline/         microphone → windows → pitch + volume, frame by frame
├── notes/            the whole musical algorithm of the melody (MelodyAnalyzer, Viterbi,
│                     tuning, key, Quantizer, PitchBend, NoteEvent...)
├── midi/             MidiFileWriter (hand-written SMF)
├── project/          Project, ProjectTrack, TrackKind, ProjectJson (model + storage)
└── ui/
    ├── HomeScreen.kt          home (3 cards) + Destination enum
    ├── RecordingScreen.kt     Melody mode (screen)        ┐ Melody part:
    ├── RecordingViewModel.kt  Melody mode (logic)         │ avoid touching it without
    ├── SingingWidgets.kt      piano roll, pad, button     ┘ telling Eliott
    ├── CompositionScreen.kt   project list, project screen, "Send to…"
    ├── ProjectsViewModel.kt   projects: storage, mute, synchronised playback
    └── theme/                 colours, typography, shapes, reusable components

app/src/test/java/...          JUnit tests on PC (same packages)
app/src/test/resources/prises  measurements of the author's real takes (not the sound)
```

Since then: `drums/` (kit and Beatbox), `ui/DrumsScreen.kt`, `ui/DrumsViewModel.kt`, `ui/FloatingProjectPlayer.kt`, `ui/TimeGrid.kt` and others; see the README.

## 5. The design system (reuse as is)

Single dark theme (`ui/theme/`):

- **Colours** (`Color.kt`): background `EmoBackground` #0D0B0E, cards `EmoSurface` #17141A, secondary elements `EmoSurfaceVariant` #241E27, **red accent** `EmoAccent` #D12442, text #F7F2F3, muted text `EmoTextMuted` #9E959B, separators `EmoSeparator`. Always go through `MaterialTheme.colorScheme` (`primary` = red, `surface`, `surfaceVariant`, `onSurfaceVariant`, `outline`).
- **Typography** (`Type.kt`): system font only. `displayMedium` (52 sp bold) = large status text in the centre; `headlineSmall` = home title; `titleLarge`/`titleMedium` = card titles; `bodyLarge/Medium/Small` = text; `labelLarge` = buttons. Sentence case, no CAPITALS (except small titles of settings sections).
- **Shapes** (`Theme.kt`): rounded corners — `small` 12 dp, `medium` 16, `large` 22 (cards), `extraLarge` 28.
- **Components** (`EmoComponents.kt`):
  - `EmoButton`: filled red button, **the main action** (only one per screen).
  - `EmoOutlinedButton`: grey button with red text, secondary actions.
  - `EmoCard`: rounded card grouping a block.
  - `ScreenHeader(title, onBack, backLabel = "Accueil", action)`: top bar "‹ Home · Title · action".
  - `SettingsSection`, `SettingsSwitchRow`, `SettingsDivider`: iOS-style settings (titled group + switch rows with a short explanation).
- **Icons**: no icon library in the project. Icons are **drawn in `Canvas`** (examples: `drawDrumsIcon`, `drawMelodyIcon` in `HomeScreen.kt`; speaker `MuteButton` and play/pause `Transport` in `CompositionScreen.kt`; record button `RecordButton` in `SingingWidgets.kt`).
- **Interface habits**: options in a **sheet that slides up from the bottom** (`ModalBottomSheet`, see `SettingsSheet`, `NotePickerSheet`, `SendToProjectSheet`); confirmation (`AlertDialog`) before any permanent deletion; a short `Toast` after sending ("« Mélodie 2 » ajoutée à « Projet 1 »"); a help sentence under an interactive element ("Touch a note to change it · drag to choose where to listen"); 20 dp side margins.

## 6. Navigation

No navigation library: `MainActivity` keeps the current screen (`Destination`, defined in `HomeScreen.kt`: `HOME, COMPOSITION, PROJECT, MELODY, DRUMS`) in a `rememberSaveable`, plus two ids:

- `openProjectId`: project open in the `PROJECT` screen;
- `melodyTargetId`: project that launched Melody mode via "Add a melody". In that case Melody mode shows "‹ Projet 1" as the back label and an "Add to « Projet 1 »" button that sends directly then returns to the project.

Transitions (`AnimatedContent`) slide according to a **depth** (`depth()`: HOME 0, COMPOSITION/DRUMS 1, PROJECT 2, MELODY 1 or 3 if it comes from a project). Android back (`BackHandler`) follows the same logic (`back`).

**For the Drums** (now done): do as for Melody — add a `drumsTargetId` (Drums launched from a project → direct sending + return to the project), give DRUMS a depth when it comes from a project, and replace the placeholder `DrumsScreen` with the real screen, in its own file.

`ProjectsViewModel` is **unique for the whole activity** (`viewModel()` in `MainActivity`) and passed to the screens; it is connected to storage by `projects.attach(filesDir, cacheDir)`. `RecordingViewModel` is also activity-scoped (the current take survives navigation). `DrumsViewModel` follows the same model.

## 7. Composition: model, storage, playback

### Model (`project/Project.kt`)

```kotlin
enum class TrackKind { MELODY, DRUMS }

data class ProjectTrack(
    val id: Long, val name: String, val kind: TrackKind,
    val notes: List<NoteEvent>,                 // from 0 ms
    val muted: Boolean = false
)

data class Project(val id: Long, val name: String, val tracks: List<ProjectTrack> = emptyList())
// Project.nextMelodyName() → "Mélodie 1", "Mélodie 2"... without duplicates (even after a removal)

data class NoteEvent(val midiNote: Int, val startTimeMs: Long, val endTimeMs: Long, val velocity: Int)
```

(Since then, `Project` also has `bpm` and `loopEnabled`, and tracks have `sourceBpm`.)

**Times are in milliseconds, not musical time**, and **all tracks of a project start at 0 ms**. A melody sent without a project tempo is shifted to start at its first note (`RecordingViewModel.melodyForComposition()`); with a tempo given before the take, it starts on the first beat after the count-in.

### Storage (`ProjectJson`)

A single `projets.json` file in `filesDir`, rewritten on every change (written to a `.tmp` file then renamed). Format **version 1**:

```json
{"version":1,"projects":[{"id":1,"name":"Projet 1","tracks":[
  {"id":3,"name":"Mélodie 1","kind":"MELODY","muted":false,
   "notes":[[60,0,450,90],[62,500,1200,70]]}]}]}
```

A note = `[MIDI pitch, start ms, end ms, velocity]`. To add data (drum pattern, project tempo...): **add fields read with `opt...` and a default value**, so that already saved projects can still be read; bump `version` if the meaning of a field changes. An unreadable file is renamed `projets.json.illisible`, never overwritten. Test: `ProjectJsonTest` (the real `org.json` library is added **for tests only**; Android's is just an empty shell on PC).

### What `ProjectsViewModel` offers

`createProject(name)`, `renameProject`, `deleteProject`, `addMelody(projectId, notes): String` (returns the track name), `toggleMute`, `removeTrack`, `togglePlay(projectId)` (play/pause, position kept), `seek`, `resetPosition`, `stop`, `suggestedProjectName()`, `project(id)`. State: `ProjectsUiState(projects, playingProjectId, positionMs)`. (Since then: `addDrums`, `addDrumLayers`, `selectProject`, `toggleLoop`, `recordingAnchor`.)

### Synchronised playback and MIDI channels

At the time of writing, `ProjectsViewModel.play()` wrote **all non-muted tracks into a single MIDI file** (`MidiFileWriter().writeTogether(...)`) and played it with `MediaPlayer` (Android's built-in General MIDI synthesizer, "Sonivox"). One file = one clock: synchronisation is guaranteed. Playback now goes through `TempoPlayer`/`TempoRenderer` (see `PROJECT_STATUS.md`, section 10 onwards).

`writeTogether` puts track number i on channel `MELODIC_CHANNELS[i]`, which **deliberately skips channel 10 (index 9)**, reserved for percussion in General MIDI. **Drums must be written on channel 10 (index 9)**, where each MIDI pitch is a drum instrument (done with `MidiFileWriter.writeDrums`).

General MIDI landmarks (channel 10): 35/36 bass drum, 37 rimshot (side stick), 38/40 snare, 39 clap, 42 closed hi-hat, 44 pedal hi-hat, 46 open hi-hat, 41/43/45/47/48/50 toms, 49/57 crash, 51/59 ride, 54 tambourine, 56 cowbell.

`MidiFileWriter` (`midi/`): `MidiFileWriter(ticksPerQuarterNote = 480, beatsPerMinute = 120)`, `write(notes, pitchBends)` (one track, channel 0), `writeTogether(parts)`. Times in ms are converted to ticks at the given tempo: a file written at 120 BPM keeps the right instants, but for it to land on the FL Studio grid it must be written **at the user's project tempo** (which is what the Melody export does, by asking for the BPM).

### Displaying a track

`CompositionScreen.kt`: `TrackRow` (mute button, name, "34 notes" or "muted", note strip, "•••" menu → "Remove from project") and `NoteStrip` (notes as bars on a timeline shared by the whole project, ordered by pitch; touching = listen from here). **For drums, a strip ordered by pitch is meaningless**: display per instrument (one row for kick, one for snare, one for hi-hat) — this is what was done.

## 8. What already existed and could serve the drums

- **Tempo and clock**: `audio/Metronome.kt` plays a count-in and continuous clicks in a pre-written `AudioTrack` stream; `beatNanoTime(beat)` and `beatAt(nanoTime)` give the instant **actually heard** for each beat (speaker clock, latency included). The click is a **short synthesised noise** (`metronomeClick()`, no sound file).
- **Project tempo**: originally a setting of Melody mode only (`RecordingUiState.projectBpm`, 40–300 BPM, 4 count-in clicks, take aligned on the first beat via `beatOriginMs`). Since 24 November, each project has its own tempo.
- **Quantisation**: `notes/Quantizer.kt` — `quantize(notes, gridMs)` snaps starts and ends to a grid. (Since then, `RhythmSnap.kt` is used.)
- **Playing a MIDI file**: `MediaPlayer` on a `.mid` written to `cacheDir`. **Noticeable start-up latency** (a fraction of a second): fine for listening to a song, **too slow for pads tapped in rhythm**. For live playing, use `SoundPool` (short samples) or a streaming `AudioTrack` with synthesised sounds (this is what the kit does).
- **Microphone and analysis**: if drums are made by beatboxing, the whole microphone pipeline exists (`AudioCaptureManager`, `VoiceToMidiPipeline`: 2048-sample windows, 512 hop at 44.1 kHz, RMS volume and YIN pitch per frame). Hit detection and classification were written since (`drums/beatbox/`).

## 9. Ideas for the Drums mode (at the time: **to be validated with Eliott**)

Three directions were considered, from simplest to most ambitious:

1. **Step sequencer**: 16 steps per bar × a few instruments; touch a step to turn it on; a loop runs at the chosen tempo. Very readable, always in time. Ready-made patterns to start in one tap.
2. **Pads to tap**: 4 to 8 large pads, record what you tap over a metronome, then snap to the grid. Requires low-latency sounds (§ 8). → **done** (playable kit).
3. **Beatbox → drums**: say "boom tchak" into the microphone, the app recognises the hits and turns them into drums. The most magical, the hardest (and to be measured, like the melody). → **done** (Beatbox, with personal training).

What makes the composition coherent in every case: **one tempo per project** → **done** on 24 November.

Other expectations already expressed for Composition: per-track mute (done), play everything together in sync (done), later export the whole project as one MIDI, one sound per track, shift a track, volume, solo.

## 10. Code conventions

- **Idiomatic Kotlin, comments in French**, with a comment density like the existing code: a short KDoc above each public class/function saying *why*, and a comment on non-obvious choices ("the click is a noise, not a beep, otherwise YIN would see a note in it"). No comment that repeats the code.
- English names for the code (`ProjectsViewModel`, `togglePlay`), French texts and comments.
- Screen state: `data class ...UiState` + `MutableStateFlow` in a `ViewModel`, exposed as `StateFlow`, read with `collectAsState()`.
- Named constants at the top or bottom of the file, with a comment (`private const val PREVIEW_LEAD_IN_MS = 150L`).
- **No new dependency without a strong reason** (the project doesn't even have an icon or navigation library). Versions go in `gradle/libs.versions.toml`.
- **JUnit tests on PC for all logic** (model, MIDI, algorithms). Logic must not depend on Android to be testable (like `notes/`, `midi/`, `project/`).
- Every algorithm idea is **measured** before being kept (see how the Melody part separates tuning and testing in `PROJECT_STATUS.md` § 5): the author prefers "we measured it, it does better" to "it looks better".

## 11. Git and working as a team

- Repository: https://github.com/EliottMnz/VoiceToMidi (public), main branch `main`.
- **Work on a branch** (e.g. `drums`) and open a pull request to `main`, so as not to step on each other's toes.
- Shared files touched by the Drums (modify carefully, and warn the others): `MainActivity.kt` (navigation), `HomeScreen.kt` (Drums card, `Destination`), `CompositionScreen.kt` ("Add drums" button, drum track display), `ProjectsViewModel.kt` (`addDrums`, playback), `project/Project.kt` (model, JSON), `midi/MidiFileWriter.kt` (channel 10). The rest of the Drums mode goes in **new files** (`ui/DrumsScreen.kt`, `ui/DrumsViewModel.kt`, a `drums/` package for testable logic).
- **Commit messages in French**, present tense, third person singular, short title saying what it brings, then a dashed list explaining what and why.
- Never commit: `local.properties`, `.idea/`, `build/`, `.apk` files, signing keys (already in `.gitignore`).

## 12. Before considering a feature finished

1. `./gradlew testDebugUnitTest` passes.
2. Run in the emulator or on a phone, gone through by hand, including: Android back, app put in the background (sound must stop), closing then reopening (projects must be intact).
3. Sound checked **by ear on a real device** (an agent cannot hear it: say so clearly rather than assume).
4. `PROJECT_STATUS.md` and this file updated if the architecture or data model changes.

## Updates since 27 October

The dated update sections of the French `CONTEXTE.md` (project tempo, playable drum kit, provided sounds, Beatbox → MIDI, time grid, automatic snapping, octave transposition, sampled piano, floating player, 4-bar loop) are identical to those of the status document: see [`PROJECT_STATUS.md`](PROJECT_STATUS.md), section 10 onwards.
