# VoiceToMidi

*[Version française](README.fr.md)*

An Android app that **turns a sung melody into a MIDI file**, which you can then open in FL Studio (or any other music software).

You sing, you stop, you get your notes. No knowledge of music theory is needed.

The app was built for the MITŘ course (VSB – Technical University of Ostrava), **variant 1, complex sensors**: it uses the **microphone** (recording and analysing the voice) and the **speaker** (metronome, playback). The user interface is in French.

## What the app does

The home screen offers three modes:

- **Melody** (*Mélodie*): you sing, the app writes down the notes.
  - Microphone recording, with a live pitch curve of the voice.
  - **"Hold during the note"** pad (optional): press at the start of each note and release at the end. The result is noticeably more accurate.
  - **Audio file import** (iPhone Voice Memos m4a, mp3, wav…).
  - At the end, the whole melody is shown as a piano roll, on a numbered time grid (1.1, 1.2…). You can **listen to it on a piano** (a real sampled piano) from any point (by dragging the cursor), and **correct a note** by touching it: a wheel scrolls through the notes, playing each one on the piano; the zoom view also lets you move or lengthen the note and set its velocity.
  - **Add chords** under the melody, and **shift the whole melody by an octave** (−1 / +1 octave).
  - Notes are **snapped to the tempo** by default (can be turned off in the settings).
  - **4-bar loop**: loops the first four bars during playback.
  - **MIDI export** at your project's BPM, or **send to the composition**.
  - **Demo mode** without a microphone: synthetic voices, including the French children's song "Au clair de la lune".
- **Composition**: projects, each with its own tempo, that gather melodies and drums. All tracks play together, any track can be muted, and the first four bars can be looped.
  - A **floating player**, which can be dragged with a finger, stays visible on every screen: it plays the selected project while you navigate, and a new take (melody or drums) started during playback is aligned with what you hear. To record over the project, headphones are recommended (otherwise the microphone also picks up the speaker).
- **Drums**: a playable matte red drum kit (kick, snare, hi-hat and crash).
  - Hits appear on a four-row grid.
  - Holding the hi-hat opens it; a short tap plays it closed.
  - Recording, playback, tempo, automatic snapping to the tempo, 4-bar loop, MIDI export and sending to a project.
  - **Beatbox**: microphone recording or audio import; when you stop, the attacks are converted into MIDI percussion and automatically snapped to the grid of the chosen tempo.
  - **My sounds** (*Mes sons*): ten examples for each of the four detectable percussion sounds (kick, snare, closed and open hi-hat). The crash can still be played on the pad but is excluded from voice recognition. Generic recognition (without personal examples) remains approximate.
  - Touching a hit in the grid lets you change its instrument or delete it.

## Install the project on your computer

### 1. Install Android Studio

Download the **latest version** of Android Studio (free, Windows / Mac / Linux): https://developer.android.com/studio

Install it with the default options. Nothing else is needed: Java, Gradle and the Android tools are downloaded automatically.

### 2. Get the project

The easiest way, directly from Android Studio:

1. On the Android Studio welcome screen: **Clone Repository** (or, if a project is already open: **File → New → Project from Version Control**).
2. Paste the URL: `https://github.com/EliottMnz/VoiceToMidi.git`
3. **Clone**, then **Trust Project** if Android Studio asks.

Without Git: on the GitHub page, green button **Code → Download ZIP**, unzip it, then in Android Studio **File → Open** and choose the `VoiceToMidi` folder.

### 3. Wait for the sync

The first opening downloads everything needed (progress bar at the bottom, **allow 5 to 15 minutes**). If Android Studio offers to install a missing component (SDK, "platform"…), accept.

### 4. Run the app

**On your Android phone or tablet** (best option: the microphone really works):

1. Enable developer mode: **Settings → About phone → Software information**, then tap **"Build number" 7 times**.
2. In **Settings → Developer options**, enable **USB debugging**.
3. Plug the device in via USB and accept the **"Allow USB debugging?"** dialog.
4. Select your device at the top of Android Studio, then click ▶.

**On the emulator** (no phone): **Tools → Device Manager → +** to create a virtual device, then ▶. **Demo mode** works without a microphone. To sing into the emulator, connect the PC microphone: emulator **⋯** button → **Microphone** → **"Virtual microphone uses host audio input"** (to be re-enabled every time the emulator starts).

Android 7.0 or newer is required. The app was tested on a Samsung Galaxy Tab A8 (Android 13) and on the emulator.

## Get the exported MIDI files

- On a phone: the app asks where to save the file (Downloads, for example).
- On the emulator: in Android Studio, **View → Tool Windows → Device Explorer → `sdcard/Download`**, right-click → **Save As**.

To test your voice without an Android phone: record yourself with the iPhone Voice Memos app, drag the file onto the emulator window (it lands in Downloads), then use **Import** (*Importer*) in Melody mode.

## Run the tests

In Android Studio: right-click the `app/src/test` folder → **Run 'Tests in…'**.

From the command line:

```
./gradlew testDebugUnitTest
```

On Windows, first point to the Java bundled with Android Studio:

```
set JAVA_HOME=C:\Program Files\Android\Android Studio\jbr
gradlew.bat testDebugUnitTest
```

There are currently **169 unit tests**, 7 of which are skipped on purpose: the measurements on real voices (the [vocadito](https://zenodo.org/records/5578807) dataset) and on the beatbox corpus only run when the datasets are provided. See [`docs/PROJECT_STATUS.md`](docs/PROJECT_STATUS.md), section 5.

## Code organisation

```
app/src/main/java/com/example/voicetomidi/
├── audio/      microphone, file import, demo voices, metronome, playback engine (piano, drums)
├── pitch/      voice pitch detection (YIN)
├── pipeline/   microphone → pitch + volume, frame by frame
├── notes/      the musical algorithm: note segmentation, tuning, key, chords, rhythm grid
├── midi/       MIDI file writing
├── drums/      drum kit and beatbox recognition
├── project/    Composition projects and their storage
└── ui/         screens (Jetpack Compose): home, melody, drums, composition
```

The project uses Kotlin and Jetpack Compose, with no external library beyond the standard Android/Compose ones.

## Going further

**[`docs/PROJECT_STATUS.md`](docs/PROJECT_STATUS.md)** explains everything in detail: how the algorithms work, the measured results, the known limits and the next steps.

**[`docs/CONTEXT.md`](docs/CONTEXT.md)**: everything you need to know to develop part of the app (expectations, architecture, design, Composition, Drums and Beatbox). Written to be handed to a developer or an AI coding agent.

The original French versions are [`README.fr.md`](README.fr.md), [`docs/ETAT_DU_PROJET.md`](docs/ETAT_DU_PROJET.md) and [`CONTEXTE.md`](CONTEXTE.md).

In Beatbox, the small **My sounds** button opens the training panel: listen to the model sound, ten repetitions per instrument, replay your take and retrain each sound separately. Validated takes are kept only on the device, for replay.

**Beatbox → One by one** (*Un par un*): record the snare, the kick then the hi-hat separately (or choose the percussion), after a four-beat count-in. Listen to each take, validate or redo it. Recognition is more tolerant and keeps the chosen percussion; the layers are stacked and sent as separate tracks to the composition.

The **Listen to the tempo** button plays the BPM before you start. The metronome accompanies free and guided Beatbox takes; its dedicated click is filtered out of the analysed signal to avoid spurious hits, including on the beats you play.
