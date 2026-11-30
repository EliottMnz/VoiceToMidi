# CONTEXTE — tout savoir pour développer la partie Drums de VoiceToMidi

*[English version](docs/CONTEXT.md)*

*Écrit le 27 octobre 2026 pour l'agent IA (et le développeur) qui reprend la partie **Drums**. À lire en entier avant de toucher au code. Le détail des algorithmes de la partie Mélodie est dans [`docs/ETAT_DU_PROJET.md`](docs/ETAT_DU_PROJET.md) ; ce fichier-ci se concentre sur ce qu'il faut savoir pour construire les Drums et les brancher sur le reste.*

> **Mise à jour du 1er décembre 2026.** La partie Drums est maintenant faite (batterie jouable, Beatbox, envoi dans les projets) : les sections 1 à 12 donnent le contexte d'origine, les sections datées en bas décrivent ce qui existe aujourd'hui et l'emportent en cas de contradiction. Les sons de batterie viennent des WAV fournis (`DrumSampleBank`) ; l'ancien `DrumSynth` n'existe plus. Aujourd'hui : **169 tests JUnit sur PC**, dont 7 ignorés exprès.

---

## 1. Le projet en une minute

VoiceToMidi est une appli **Android** (Kotlin, Jetpack Compose) qui transforme une mélodie **chantée** en fichier **MIDI**, à importer dans un logiciel de musique (FL Studio pour l'auteur, Eliott).

La vision : un **petit studio de poche pour quelqu'un qui ne connaît pas la musique**.

```
Accueil
├── Mélodie      on chante → l'appli écrit les notes          (fait)
├── Drums        on crée un rythme (batterie, beatbox)          (fait)
└── Composition  des projets ; un projet = des pistes (mélodies + drums) qui jouent ensemble
                 → à terme, une production complète exportable
```

Le flux voulu : faire une mélodie → l'envoyer dans un projet ; faire des drums → les envoyer dans un projet ; dans le projet, tout écouter ensemble, couper (mute) des pistes, exporter.

## 2. Ce que l'auteur attend (à respecter absolument)

- **Simple, clair, ludique.** « Comme une appli Apple » : une action principale par écran, des phrases courtes qui disent quoi faire, pas de jargon. La clarté passe avant la couleur.
- **Aucune connaissance musicale requise.** Pas de termes techniques à l'écran sans explication (on écrit « Caler les notes sur le tempo », pas « quantize »).
- **Pour débutants comme confirmés** : les débutants doivent réussir sans réglage ; les confirmés retrouvent leurs repères de DAW (BPM, mute, MIDI).
- **Le résultat doit être utilisable dans FL Studio** : export MIDI propre, au bon tempo.
- **Langue : français partout** (interface, commentaires, messages de commit, docs). L'interface **tutoie** l'utilisateur (« Touche le bouton rouge et chante ta mélodie »).
- **On peut toujours exporter** ce qu'on a créé en MIDI, et l'envoyer dans la composition.
- L'auteur teste sur une **Samsung Galaxy Tab A8 (SM-X200, Android 13)**, dans une pièce souvent bruyante, et sur l'émulateur.

L'auteur n'a pas encore décidé **comment** on crée un rythme dans le mode Drums (voir § 9 : idées, à valider avec lui).

## 3. Installer, compiler, tester

- **Android Studio** (dernière version). Java et Gradle se téléchargent tout seuls (`gradle/gradle-daemon-jvm.properties` : JDK 25 via foojay).
- Versions : AGP **9.4.1**, Gradle **9.6.0**, Kotlin **2.2.10**, Compose BOM **2026.02.01** (Material 3), **compileSdk/targetSdk 37**, **minSdk 24**. Bibliothèques dans `gradle/libs.versions.toml`.
- Tests sur PC : `./gradlew testDebugUnitTest` (**90 tests**, dont 5 ignorés exprès : mesures sur le jeu de données vocadito, activées par la variable `VOCADITO_DIR`).
  - Sous Windows en ligne de commande : `set JAVA_HOME=C:\Program Files\Android\Android Studio\jbr` d'abord.
  - Après un lancement avec `VOCADITO_DIR`, faire `./gradlew --stop` (le démon garde la variable).
- Tests sur l'appareil : `./gradlew connectedDebugAndroidTest`.
- Lancer : bouton ▶ d'Android Studio (téléphone en débogage USB ou émulateur).
- **Micro de l'émulateur** : désactivé par défaut, il ne livre que du silence (le voyant micro s'allume quand même). Bouton **⋯** de l'émulateur → **Microphone** → « Virtual microphone uses host audio input », à réactiver à chaque démarrage.
- Pièges : la machine de l'auteur est en **locale française** (tout texte pour une machine — JSON, CSV, SVG — doit utiliser `Locale.ROOT`, sinon les décimales sortent avec une virgule). Sous Git Bash, préfixer `adb` par `MSYS_NO_PATHCONV=1` pour les chemins `/sdcard/...`. Plus de pièges : `docs/ETAT_DU_PROJET.md` § 8.

## 4. Organisation du code

```
app/src/main/java/com/example/voicetomidi/
├── MainActivity.kt   navigation entre les écrans (voir § 6)
├── audio/            micro (AudioCaptureManager), import de fichiers (AudioFileDecoder),
│                     voix de démo (SyntheticVoiceSource, DemoScenario), Metronome,
│                     diagnostic des prises (TakeDiagnostics)
├── pitch/            détection de hauteur YIN
├── pipeline/         micro → fenêtres → hauteur + volume, frame par frame
├── notes/            tout l'algorithme musical de la mélodie (MelodyAnalyzer, Viterbi,
│                     justesse, tonalité, Quantizer, PitchBend, NoteEvent...)
├── midi/             MidiFileWriter (écriture SMF à la main)
├── project/          Project, ProjectTrack, TrackKind, ProjectJson (modèle + sauvegarde)
└── ui/
    ├── HomeScreen.kt          accueil (3 cartes) + enum Destination + DrumsScreen (vide)
    ├── RecordingScreen.kt     mode Mélodie (écran)        ┐ partie Mélodie :
    ├── RecordingViewModel.kt  mode Mélodie (logique)      │ éviter d'y toucher sans
    ├── SingingWidgets.kt      piano roll, pavé, bouton    ┘ prévenir Eliott
    ├── CompositionScreen.kt   liste des projets, écran d'un projet, « Envoyer dans… »
    ├── ProjectsViewModel.kt   projets : sauvegarde, mute, lecture synchro
    └── theme/                 couleurs, typo, formes, composants réutilisables

app/src/test/java/...          tests JUnit sur PC (mêmes paquets)
app/src/test/resources/prises  mesures de vraies prises de l'auteur (pas le son)
```

## 5. Le design system (à réutiliser tel quel)

Thème sombre unique (`ui/theme/`) :

- **Couleurs** (`Color.kt`) : fond `EmoBackground` #0D0B0E, cartes `EmoSurface` #17141A, éléments secondaires `EmoSurfaceVariant` #241E27, **accent rouge** `EmoAccent` #D12442, texte #F7F2F3, texte discret `EmoTextMuted` #9E959B, séparateurs `EmoSeparator`. Toujours passer par `MaterialTheme.colorScheme` (`primary` = rouge, `surface`, `surfaceVariant`, `onSurfaceVariant`, `outline`).
- **Typo** (`Type.kt`) : police système uniquement. `displayMedium` (52 sp gras) = grand texte d'état au centre ; `headlineSmall` = titre d'accueil ; `titleLarge`/`titleMedium` = titres de cartes ; `bodyLarge/Medium/Small` = texte ; `labelLarge` = boutons. Phrases en casse normale, pas de MAJUSCULES (sauf petits titres de sections de réglages).
- **Formes** (`Theme.kt`) : coins arrondis — `small` 12 dp, `medium` 16, `large` 22 (cartes), `extraLarge` 28.
- **Composants** (`EmoComponents.kt`) :
  - `EmoButton` : bouton rouge plein, **l'action principale** (une seule par écran).
  - `EmoOutlinedButton` : bouton gris à texte rouge, actions secondaires.
  - `EmoCard` : carte arrondie qui regroupe un bloc.
  - `ScreenHeader(title, onBack, backLabel = "Accueil", action)` : barre du haut « ‹ Accueil · Titre · action ».
  - `SettingsSection`, `SettingsSwitchRow`, `SettingsDivider` : réglages façon iOS (groupe titré + lignes à interrupteur avec une explication courte).
- **Icônes** : pas de bibliothèque d'icônes dans le projet. Les icônes sont **dessinées en `Canvas`** (exemples : `drawDrumsIcon`, `drawMelodyIcon` dans `HomeScreen.kt` ; haut-parleur `MuteButton` et lecture/pause `Transport` dans `CompositionScreen.kt` ; bouton d'enregistrement `RecordButton` dans `SingingWidgets.kt`).
- **Habitudes d'interface** : options dans un **panneau qui monte du bas** (`ModalBottomSheet`, voir `SettingsSheet`, `NotePickerSheet`, `SendToProjectSheet`) ; confirmation (`AlertDialog`) avant toute suppression définitive ; un `Toast` court après un envoi (« « Mélodie 2 » ajoutée à « Projet 1 » ») ; une phrase d'aide sous un élément interactif (« Touche une note pour la changer · glisse pour choisir où écouter ») ; marges de 20 dp sur les côtés.

## 6. Navigation

Pas de bibliothèque de navigation : `MainActivity` garde l'écran courant (`Destination`, défini dans `HomeScreen.kt` : `HOME, COMPOSITION, PROJECT, MELODY, DRUMS`) dans un `rememberSaveable`, plus deux ids :

- `openProjectId` : projet ouvert dans l'écran `PROJECT` ;
- `melodyTargetId` : projet qui a lancé le mode Mélodie via « Ajouter une mélodie ». Dans ce cas le mode Mélodie affiche « ‹ Projet 1 » en retour et un bouton « Ajouter à « Projet 1 » » qui envoie directement puis revient au projet.

Les transitions (`AnimatedContent`) glissent selon une **profondeur** (`depth()` : HOME 0, COMPOSITION/DRUMS 1, PROJECT 2, MELODY 1 ou 3 s'il vient d'un projet). Le retour Android (`BackHandler`) suit la même logique (`back`).

**Pour les Drums**, il faudra faire comme la Mélodie : ajouter un `drumsTargetId` (Drums lancé depuis un projet → envoi direct + retour au projet), donner une profondeur à DRUMS quand il vient d'un projet, et remplacer `DrumsScreen` (aujourd'hui un simple « Bientôt » dans `HomeScreen.kt`) par le vrai écran, dans son propre fichier.

`ProjectsViewModel` est **unique pour toute l'activité** (`viewModel()` dans `MainActivity`) et passé aux écrans ; il est branché au stockage par `projects.attach(filesDir, cacheDir)`. `RecordingViewModel` est lui aussi à l'échelle de l'activité (la prise en cours survit aux allers-retours). Le futur `DrumsViewModel` devrait suivre le même modèle.

## 7. La Composition : modèle, sauvegarde, lecture

### Modèle (`project/Project.kt`)

```kotlin
enum class TrackKind { MELODY, DRUMS }          // DRUMS existe déjà, inutilisé

data class ProjectTrack(
    val id: Long, val name: String, val kind: TrackKind,
    val notes: List<NoteEvent>,                 // à partir de 0 ms
    val muted: Boolean = false
)

data class Project(val id: Long, val name: String, val tracks: List<ProjectTrack> = emptyList())
// Project.nextMelodyName() → "Mélodie 1", "Mélodie 2"... sans doublon (même après un retrait)

data class NoteEvent(val midiNote: Int, val startTimeMs: Long, val endTimeMs: Long, val velocity: Int)
```

**Les temps sont en millisecondes, pas en temps musicaux**, et **toutes les pistes d'un projet commencent à 0 ms**. Une mélodie envoyée sans tempo de projet est décalée pour commencer à sa 1re note (`RecordingViewModel.melodyForComposition()`) ; avec un tempo donné avant la prise, elle commence au 1er temps après le décompte.

### Sauvegarde (`ProjectJson`)

Un seul fichier `projets.json` dans `filesDir`, réécrit à chaque changement (écriture dans un `.tmp` puis renommage). Format **version 1** :

```json
{"version":1,"projects":[{"id":1,"name":"Projet 1","tracks":[
  {"id":3,"name":"Mélodie 1","kind":"MELODY","muted":false,
   "notes":[[60,0,450,90],[62,500,1200,70]]}]}]}
```

Une note = `[hauteur MIDI, début ms, fin ms, vélocité]`. Pour ajouter des données (motif de drums, tempo du projet...) : **ajouter des champs lus avec `opt...` et une valeur par défaut**, pour que les projets déjà sauvegardés se relisent ; monter `version` si le sens d'un champ change. Un fichier illisible est renommé `projets.json.illisible`, jamais écrasé. Test : `ProjectJsonTest` (la vraie bibliothèque `org.json` est ajoutée **pour les tests seulement**, celle d'Android n'est qu'une coquille vide sur PC).

### Ce que propose `ProjectsViewModel`

`createProject(name)`, `renameProject`, `deleteProject`, `addMelody(projectId, notes): String` (renvoie le nom de la piste), `toggleMute`, `removeTrack`, `togglePlay(projectId)` (lecture/pause, position gardée), `seek`, `resetPosition`, `stop`, `suggestedProjectName()`, `project(id)`. État : `ProjectsUiState(projects, playingProjectId, positionMs)`.

À ajouter pour les drums : un `addDrums(projectId, ...)` sur le modèle d'`addMelody` (nom « Drums 1 », « Drums 2 »... : écrire un `nextDrumsName()` comme `nextMelodyName()`).

### Lecture synchro et canaux MIDI

`ProjectsViewModel.play()` écrit **toutes les pistes non coupées dans un seul fichier MIDI** (`MidiFileWriter().writeTogether(audible.map { it.notes })`) et le joue avec `MediaPlayer` (synthé General MIDI intégré à Android, « Sonivox »). Un seul fichier = une seule horloge : la synchro est garantie. Couper une piste en pleine écoute réécrit le fichier et reprend à la même position.

`writeTogether` met la piste n° i sur le canal `MELODIC_CHANNELS[i]`, qui **saute volontairement le canal 10 (index 9)**, réservé aux percussions en General MIDI. **Pour les drums, il faut l'inverse : les écrire sur le canal 10 (index 9)**, où chaque hauteur MIDI est un instrument de batterie. Il faudra donc faire évoluer `writeTogether` pour qu'il connaisse le type de chaque piste (par exemple `writeTogether(parts: List<Pair<TrackKind, List<NoteEvent>>>)` : mélodies sur les canaux mélodiques, drums sur le canal 9), et adapter `ProjectsViewModel.play()`. Ajouter un test dans `MidiFileWriterTest` (les tests relisent les fichiers avec `javax.sound.midi`, disponible sur PC).

Repères General MIDI (canal 10) : 35/36 grosse caisse, 37 rimshot (side stick), 38/40 caisse claire, 39 clap, 42 charley fermé, 44 charley pédale, 46 charley ouvert, 41/43/45/47/48/50 toms, 49/57 crash, 51/59 ride, 54 tambourin, 56 cloche (cowbell). Le synthé d'Android lit en principe le canal 10 comme une batterie General MIDI ; **ce n'est pas encore vérifié dans ce projet** : à tester sur appareil en premier.

`MidiFileWriter` (`midi/`) : `MidiFileWriter(ticksPerQuarterNote = 480, beatsPerMinute = 120)`, `write(notes, pitchBends)` (une piste, canal 0), `writeTogether(parts)`. Les temps en ms sont convertis en ticks au tempo donné : un fichier écrit à 120 BPM garde les bons instants, mais pour qu'il tombe sur la grille de FL Studio il faut l'écrire **au tempo du projet de l'utilisateur** (c'est ce que fait l'export du mode Mélodie, qui demande le BPM).

### Affichage d'une piste

`CompositionScreen.kt` : `TrackRow` (bouton muet, nom, « 34 notes » ou « coupée », bande de notes, menu « ••• » → « Retirer du projet ») et `NoteStrip` (notes en barres sur une ligne de temps commune à tout le projet, rangées par hauteur ; toucher = écouter d'ici). **Pour les drums, une bande rangée par hauteur ne parle pas** : prévoir un affichage par instrument (une ligne grosse caisse, une ligne caisse claire, une ligne charley), et un résumé adapté (« 4 mesures » plutôt que « 34 notes »). Le bouton « Ajouter des drums · bientôt » (désactivé) de l'écran d'un projet est à activer.

## 8. Ce qui existe déjà et peut servir aux drums

- **Tempo et horloge** : `audio/Metronome.kt` joue un décompte et des clics continus dans un flux `AudioTrack` écrit d'avance ; `beatNanoTime(beat)` et `beatAt(nanoTime)` donnent l'instant **réellement entendu** de chaque temps (horloge du haut-parleur, latence comprise). Le clic est un **bruit court synthétisé** (`metronomeClick()`, aucun fichier son) : même principe possible pour une grosse caisse, une caisse claire ou un charley synthétisés, sans souci de licence.
- **Tempo du projet** (mode Mélodie, réglages) : `RecordingUiState.projectBpm` (40–300 BPM) déclenche 4 clics de décompte ; la prise est alors calée sur le 1er temps (`beatOriginMs`). Ce tempo est **un réglage du mode Mélodie, pas encore du projet**.
- **Quantification** : `notes/Quantizer.kt` — `quantize(notes, gridMs)` cale les débuts et fins sur une grille. `estimateGridMs` / `quantizeAuto` (médiane des écarts) existent mais ne sont plus utilisés.
- **Lecture d'un MIDI** : `MediaPlayer` sur un `.mid` écrit dans `cacheDir` (voir `ProjectsViewModel.play()` et `RecordingViewModel.togglePreview()`). **Latence de démarrage notable** (création + préparation du lecteur, de l'ordre d'une fraction de seconde) : bien pour écouter un morceau, **trop lent pour des pads qu'on tape en rythme**. Pour du jeu en direct, utiliser `SoundPool` (échantillons courts) ou un `AudioTrack` en flux avec des sons synthétisés.
- **Micro et analyse** : si les drums se font au beatbox, tout le pipeline micro existe (`AudioCaptureManager`, `VoiceToMidiPipeline` : fenêtres de 2048 échantillons, pas de 512 à 44,1 kHz, volume RMS et hauteur YIN par frame). La détection de *frappes* (attaques) et leur classement (grave = grosse caisse, bruit aigu = charley...) restent à écrire.

## 9. Pistes pour le mode Drums (idées, **à valider avec Eliott**)

Rien n'est décidé. Quelques directions, de la plus simple à la plus ambitieuse :

1. **Grille de pas (step sequencer)** : 16 cases par mesure × quelques instruments (grosse caisse, caisse claire, charley, clap). On touche une case pour l'allumer ; une boucle tourne au tempo choisi. Très lisible, rien à savoir, résultat toujours en rythme. Des **motifs prêts** (« Boom bap », « Trap », « Pop »...) pour démarrer en un tap.
2. **Pads à taper** : 4 à 8 gros pads, on enregistre ce qu'on tape sur un métronome, puis calage sur la grille. Demande des sons à faible latence (§ 8).
3. **Beatbox → drums** : on fait « boum tchak » au micro, l'appli reconnaît les frappes et les transforme en batterie. Le plus magique, le plus difficile (et à mesurer, comme la mélodie).

Dans tous les cas, ce qui rendra la composition cohérente : **un tempo par projet**. Aujourd'hui chaque piste démarre à 0 ms sans tempo commun ; des drums (forcément au tempo) et une mélodie chantée sans métronome ne tomberont pas ensemble. Proposition faite à Eliott (pas encore tranchée, à coordonner) : le projet porte un BPM ; le mode Mélodie lancé depuis un projet utilise ce BPM (décompte, métronome) ; le mode Drums aussi ; toutes les pistes partent du 1er temps. Le champ serait à ajouter dans `Project` + `ProjectJson` (lu avec une valeur par défaut).

Autres attentes déjà exprimées pour la Composition, qui concernent aussi les drums : mute par piste (fait), tout jouer ensemble et synchro (fait), plus tard export du projet entier en un MIDI, un son par piste, décaler une piste, volume, solo.

## 10. Conventions de code

- **Kotlin idiomatique, commentaires en français**, densité de commentaires comme le code existant : un KDoc court au-dessus de chaque classe/fonction publique qui dit *pourquoi*, et un commentaire sur les choix non évidents (« le clic est un bruit et non un bip, sinon YIN y verrait une note »). Pas de commentaire qui répète le code.
- Noms en anglais pour le code (`ProjectsViewModel`, `togglePlay`), textes et commentaires en français.
- État d'écran : `data class ...UiState` + `MutableStateFlow` dans un `ViewModel`, exposé en `StateFlow`, lu par `collectAsState()`.
- Constantes nommées en haut ou en bas de fichier avec un commentaire (`private const val PREVIEW_LEAD_IN_MS = 150L`).
- **Pas de nouvelle dépendance sans raison forte** (le projet n'a même pas de bibliothèque d'icônes ni de navigation). Les versions vont dans `gradle/libs.versions.toml`.
- **Tests JUnit sur PC pour toute logique** (modèle, MIDI, algorithmes). La logique ne doit pas dépendre d'Android pour être testable (comme `notes/`, `midi/`, `project/`).
- Toute idée d'algorithme se **mesure** avant d'être gardée (voir comment la partie Mélodie sépare réglage et test dans `docs/ETAT_DU_PROJET.md` § 5) : l'auteur préfère « on a mesuré, ça fait mieux » à « ça a l'air mieux ».

## 11. Git et travail à deux

- Dépôt : https://github.com/EliottMnz/VoiceToMidi (public), branche principale `main`.
- **Travailler sur une branche** (ex. `drums`) et proposer une pull request vers `main`, pour ne pas se marcher dessus avec Eliott qui travaille sur la Mélodie et la Composition.
- Fichiers que les Drums vont toucher et qui sont partagés (à modifier avec soin, en prévenant) : `MainActivity.kt` (navigation), `HomeScreen.kt` (carte Drums, `Destination`), `CompositionScreen.kt` (bouton « Ajouter des drums », affichage d'une piste de drums), `ProjectsViewModel.kt` (`addDrums`, lecture), `project/Project.kt` (modèle, JSON), `midi/MidiFileWriter.kt` (canal 10). Le reste du mode Drums dans de **nouveaux fichiers** (`ui/DrumsScreen.kt`, `ui/DrumsViewModel.kt`, un paquet `drums/` pour la logique testable).
- **Messages de commit en français**, au présent, 3e personne du singulier, titre court qui dit ce que ça apporte (« Ajoute l'écoute au piano avant l'export », « Organise la Composition en projets, avec lecture synchro et mute par piste »), puis une liste à tirets qui explique quoi et pourquoi.
- Ne jamais committer : `local.properties`, `.idea/`, `build/`, fichiers `.apk`, clés de signature (déjà dans `.gitignore`).

## 12. Avant de considérer une fonctionnalité finie

1. `./gradlew testDebugUnitTest` passe (90 tests aujourd'hui, + les tiens).
2. Lancée dans l'émulateur ou sur un téléphone, parcourue à la main, y compris : retour Android, appli mise en arrière-plan (le son doit s'arrêter, voir `ON_STOP` dans `RecordingScreen`), fermeture puis réouverture (les projets doivent être intacts).
3. Le son vérifié **à l'oreille sur un vrai appareil** (un agent ne peut pas l'entendre : le dire clairement plutôt que de supposer).
4. `docs/ETAT_DU_PROJET.md` et ce fichier mis à jour si l'architecture ou le modèle de données change.


## Mise à jour du 24 novembre 2026 — tempo des projets

- Chaque projet mémorise un `bpm` (40–300, 120 par défaut). Le dernier BPM choisi est conservé dans `projets.json` (`lastBpm`) et proposé pour les nouveaux projets et prises.
- Une carte « Tempo du projet », dans Projet et Mélodie, réutilise le thème existant : molette compacte de 72 dp (glissement vertical, 3 dp par BPM) et bouton « Ajuster au tempo choisi » à côté. Le BPM se change pendant l'écoute ; pendant la capture/analyse, le réglage est désactivé pour conserver une horloge de prise cohérente.
- Le bouton cale les notes sur une grille de doubles-croches. Dans Mélodie, il active le calage de l'écoute, de l'export et de l'envoi ; dans Projet, il cale les pistes sauvegardées. Il ne détecte pas automatiquement le tempo d'une voix chantée librement.
- Chaque piste conserve `sourceBpm` avec ses notes sources. `notesAtTempo(bpm)` calcule les instants affichés/joués sans déformer les sources à chaque changement. Les anciens JSON restent lisibles : BPM et tempo source valent 120 en l'absence des nouveaux champs (instants inchangés).
- Mélodie ouverte depuis un projet reprend son BPM ; les nouvelles prises ont le décompte correspondant. Le tempo au début de la prise reste la référence pour ralentir/accélérer ensuite. L'envoi précise le tempo source au projet destinataire.
- `TempoRenderer` (Kotlin pur) synthétise un clavier doux polyphonique ; `TempoPlayer` le diffuse via `AudioTrack`. Une horloge commune règle les notes, une autre les oscillateurs : le BPM change sans transposition et sans rechargement de fichier. Le curseur tient compte des échantillons réellement lus par la sortie. Le pitch bend de la préécoute Mélodie est conservé.
- La préécoute utilise désormais ce clavier synthétique ; l'export reste un fichier MIDI, dont le timbre dépend de l'instrument choisi dans le DAW. L'écoute d'une note isolée dans la roue conserve le synthé MIDI Android.
- Tests ajoutés : conservation des temps musicaux et des hauteurs, migration JSON, sauvegarde des tempos, calage après changement de BPM, continuité de l'horloge, fréquence 440 Hz inchangée, seek et silence ; test Android Compose du BPM pendant l'écoute, du calage et de la relecture des projets.
- La justesse de la transcription et la détection automatique de tempo ne sont pas modifiées. Le rendu sonore reste à valider à l'oreille sur un vrai appareil.

- Tap tempo : bouton compact à côté de la molette, BPM calculé dès le deuxième tap puis stabilisé sur les six derniers intervalles. Les doubles taps trop rapides sont ignorés ; une pause de plus de 1,5 s ou un réglage manuel réinitialise la série. Le BPM emprunte le même chemin de mise à jour et de sauvegarde que la molette.

- Le bouton Tap tempo ouvre désormais un panneau flottant compact (largeur maximale 320 dp) avec une cible de frappe de 180 dp de haut et le BPM en direct. Ouvrir ne compte pas comme un tap ; fermer le panneau conserve le BPM choisi.


## Mise à jour du 30 novembre 2026 — batterie jouable

Le mode Drums remplace l'écran « Bientôt ». Il présente une grille à quatre lignes (Crash, Hi-hat, Snare, Kick), puis une batterie dessinée en Canvas : rouge mat du thème, ombres portées, deux cymbales et deux fûts. Aucun asset externe, aucune dépendance ajoutée.

- `DrumInstrument` définit les notes GM 36 (kick), 38 (snare), 42 (hi-hat fermé), 46 (hi-hat ouvert), 49 (crash). L'ouverture est une articulation du hi-hat, pas un cinquième élément.
- Le premier contact joue immédiatement et lance la prise. Maintenir le hi-hat 350 ms remplace la frappe enregistrée par une ouverture, sans doublon ; le son s'ouvre pendant le maintien. Un nouveau hi-hat fermé coupe la queue précédente. Les quatre éléments peuvent être joués avec plusieurs doigts.
- À l'origine, `DrumSynth` générait des échantillons PCM déterministes (remplacé depuis par `DrumSampleBank`, voir « Sons fournis »). `DrumSoundPlayer` les précharge dans SoundPool hors du fil UI : les taps ne préparent pas de MediaPlayer. La première préparation affiche un état d'attente et désactive les éléments jusqu'au chargement.
- `DrumsViewModel` conserve la prise en mémoire dans l'activité : enregistrement/arrêt, écoute, effacement confirmé, BPM et calage. Le tempo source est conservé et une reprise après changement de BPM recale les dates sources. `quantizeDrums` conserve la polyphonie et les durées des cymbales (ne pas utiliser le nettoyeur monophonique de Mélodie).
- L'écoute et les projets utilisent `TempoPlayer`/`TempoRenderer` avec un paramètre `drumNotes` distinct des notes mélodiques : une seule horloge et des sons de batterie, sans transformer les numéros GM en piano. Les sons gardent leur timbre quand le tempo change.
- Export MIDI par `MidiFileWriter.writeDrums` sur le canal 10 (index 9). `writeTogether` conserve son contrat mélodique ; il n'est pas utilisé pour écouter les projets mixtes.
- Envoi à un projet existant ou nouveau via la feuille habituelle ; « Ajouter des drums » est actif dans un projet et reprend son BPM. Les pistes `DRUMS` et les notes existaient déjà dans le JSON : aucun changement de format nécessaire. Les bandes de batterie utilisent les lignes d'instruments.
- Navigation : `drumsTargetId` suit le même modèle que `melodyTargetId`. Le retour au projet et les transitions respectent la profondeur ; quitter l'écran ou mettre l'application en arrière-plan arrête les sons et la prise.

Tests ajoutés : polyphonie du calage, canal MIDI, validité des WAV, différenciation des sons, conversion du hi-hat, fin de lecture mixte ; test Android des quatre frappes, du maintien et de l'envoi/sauvegarde. Le son reste à valider à l'oreille sur un appareil physique.


### Sons fournis — 30 novembre 2026

Les sons synthétiques sont remplacés par les cinq WAV transmis par l'utilisateur dans `Untitled_Message.zip` : kick « stare », snare « hidden », hi-hat fermé « broken », hi-hat ouvert « SHADY » et crash « 18 in crash4 ». Les fichiers sont embarqués dans `app/src/main/resources/drums/`, avec les noms et empreintes sources dans `sources.json`.

Les originaux (quatre WAV flottants stéréo, une crash Vorbis encapsulée dans un WAV FL Studio) sont convertis hors application en PCM 16 bits mono 44,1 kHz, sans normalisation de volume ni coupe de la fin. La crash dure environ 8 secondes. `DrumSampleBank` lit les WAV embarqués : la même banque sert à SoundPool et à TempoRenderer, y compris pour les projets sauvegardés. Le cache audio contient l'empreinte du WAV pour ne jamais réutiliser les anciens sons synthétiques. La durée des notes de percussion et du projet suit les samples réels ; changer de BPM ne coupe pas leur résonance. Le MIDI continue de contenir les notes GM, pas les fichiers audio.


## Beatbox → MIDI — 30 novembre 2026

Dans Drums, les onglets « Batterie » et « Beatbox » partagent les mêmes notes, samples, tempo, export et envoi dans la composition. Beatbox propose le micro, l'import audio, un indicateur de niveau, un apprentissage personnel et la correction d'une frappe en touchant la grille. L'analyse finale se fait après l'arrêt, comme la version Mélodie. Le son instrumental n'est pas rejoué pendant la capture micro pour éviter les réinjections acoustiques.

Architecture :
- `BeatboxPipeline` réutilise `AudioSource`, `AudioCaptureManager` (VOICE_RECOGNITION puis MIC), `toAnalysisWindows` et les constantes 2048/512 de `VoiceToMidiPipeline`. Capture limitée à 3 minutes ; conservation du PCM en mémoire seulement ; arrêt sur retour/arrière-plan.
- `BeatboxAnalyzer` mesure le RMS, estime le bruit, détecte les attaques par hausses d'énergie et flux spectral, avec une réfractarité de 60 ms et une coupure après silence. Les événements sont datés dans l'audio, jamais à l'instant de fin de l'analyse. Le premier événement d'une nouvelle phrase est ramené au début de cette phrase.
- `BeatboxFeatures` calcule un spectre FFT/Hann, des MFCC de l'attaque et du son, la durée, le centroïde, la platitude, les ratios grave/aigu, les passages par zéro et la décroissance. YIN, déjà employé pour Mélodie, fournit un indice de voisement ; sa hauteur seule ne peut pas identifier des percussions non harmoniques.
- `BeatboxClassifier` utilise les voisins les plus proches, normalisés par dimension. Le modèle générique contient 1008 exemples de voix (descripteurs uniquement), issus de 21 participants AVP. Les 7 participants dont l'id est divisible par 4 sont exclus de l'entraînement.
- « Apprendre mes sons » enregistre au moins trois exemples isolés par instrument. Quand les cinq classes sont apprises, les exemples personnels remplacent les exemples génériques. Chaque correction manuelle étiquette aussi le descripteur concerné. `BeatboxProfile` sauvegarde localement les descripteurs dans `beatbox_profile.json`, sans conserver la voix enregistrée.
- Les décisions incertaines sont signalées « à vérifier ». Le corpus générique n'annote PAS de crash vocale : la proposition générique de crash est une heuristique de faible confiance, pas un modèle validé sur des crashs vocales. L'apprentissage des cinq sons est conseillé, en particulier pour distinguer crash et hi-hat ouvert.
- Mapping explicite demandé : kick C1 = 36 ; snare D1 = 38 ; hi-hat F#1 = 42 ; open hat A#1 = 46 ; crash C#2 = 49. Les noms d'octave suivent ici la convention C1=36 ; les numéros et le canal MIDI 10 ne dépendent pas de l'affichage du DAW.

Mesure initiale sur le sous-ensemble AVP Personal (sons isolés) : 787 événements de référence TEST, 886 attaques proposées, 750 appariées à ±50 ms. F1 attaques 0,897 ; exactitude de classe sur les attaques appariées 0,527 ; F1 classe + attaque 0,472. Ces résultats génériques sont insuffisants pour promettre une transcription fiable de toute voix.

Un essai avec les trois premiers exemples de chaque classe de chaque personne TEST, puis classement des autres exemples avec ces seuls exemples personnels, donne 579/666 = 0,869 sur quatre classes. Cela utilise le début des mêmes enregistrements de répétitions, sans crash vocale et sans changement de séance : ce n'est pas une garantie sur la voix de l'utilisateur ni une mesure validant les cinq classes.

Reproduction : fournir `BEATBOX_CORPUS` (racine AVP Personal), éventuellement `BEATBOX_MODEL_OUTPUT` et `BEATBOX_REPORT`, puis `gradlew testDebugUnitTest --tests '*BeatboxCorpusBenchmark*'`. Le benchmark est ignoré sans le corpus. Arrêter le démon Gradle après une exécution avec les variables de corpus.

Sources : corpus AVP-LVT, Alejandro Delgado Luezas, CC BY 4.0, https://doi.org/10.5281/zenodo.5578744 ; méthode d'apprentissage personnel inspirée de BeatBox (AVI 2014), https://homes.cs.washington.edu/~jfogarty/publications/avi2014.pdf. Les crédits et la séparation entraînement/test sont embarqués dans `resources/beatbox/NOTICE.txt`.

### Calage automatique du beatbox

Après une capture ou un import Beatbox, le calage est activé automatiquement sur une grille de doubles-croches (quatre subdivisions par temps) au BPM choisi. Les frappes légèrement en avance ou en retard rejoignent la subdivision la plus proche. Le même résultat sert à la grille, à l'écoute, au MIDI et à l'envoi au projet. Les dates brutes sont conservées en mémoire, le calage est recalculé après changement de BPM ; vélocités, instruments, polyphonie et durées réelles des samples sont préservés. L'apprentissage vocal reste fondé sur les attaques brutes. Le tempo doit être choisi en accord avec le rythme joué : le calage ne devine pas un changement d'intention rythmique.

### Apprentissage vocal et réécoute

Le bouton compact « Mes sons », à côté du choix Beatbox, ouvre un panneau inférieur dédié. Chaque percussion propose un modèle sonore (sample de batterie), un enregistrement de dix répétitions espacées, une réécoute de la dernière prise validée et un réapprentissage indépendant. Une prise de moins de dix attaques conserve les anciens exemples et le précédent audio. Une prise valide remplace les exemples de cette seule percussion par dix descripteurs. Les profils historiques à trois exemples restent lisibles.

Pour permettre la réécoute demandée, la prise d'apprentissage validée est désormais sauvegardée localement dans le stockage privé de l'application (`beatbox_KICK.wav`, etc., PCM mono 16 bits au taux de capture). Cela remplace la règle précédente « descripteurs seuls, aucune voix conservée » pour l'apprentissage uniquement. Les prises de rythme ordinaires restent en mémoire. La réécoute MediaPlayer est interrompue avant toute capture et en quittant l'écran ou l'application. Le panneau affiche cette conservation locale.

### Réduction des confusions entre percussions

Le classement personnalisé remplace maintenant les exemples génériques classe par classe dès qu'un son est appris : un profil partiel ne doit plus mélanger ses exemples d'une classe avec des centaines d'autres voix de cette même classe. Un score équilibré par percussion combine le voisin personnel le plus proche et le centre de ses exemples, plutôt qu'un vote global sensible au nombre d'exemples.

`PersonalBeatboxMetric` standardise les 34 caractéristiques puis apprend leur covariance à l'intérieur des classes pour réduire le poids des variations vocales et des dimensions corrélées. Régularisation : 80 % de covariance interne + 20 % d'identité si chaque classe apprise possède au moins huit exemples ; repli diagonal régularisé pour les petits profils. Résolution par Cholesky en Kotlin pur, sans nouvelle dépendance Android. Le format des descripteurs et les apprentissages déjà enregistrés restent compatibles.

La confiance compare le meilleur score au concurrent d'une autre percussion, et pénalise les sons éloignés de l'étendue du profil. Le générique garde ses décisions précédentes mais sa confiance est aussi limitée par la proximité du concurrent. Les cas ambigus restent proposés sur la grille et signalés « à vérifier ». Le panneau Mes sons signale les confusions répétées entre classes par un contrôle interne qui retire successivement chaque exemple de sa classe ; c'est un conseil de réapprentissage, pas une mesure indépendante. Ce contrôle se calcule hors du fil UI.

Mesure sur les sept participants AVP TEST exclus de la sélection des paramètres (21 autres participants utilisés pour comparer les variantes) : avec trois exemples personnels/classe, 600/666 = 90,1 % contre 579/666 = 86,9 % avant ; avec dix exemples/classe, 452/470 = 96,2 % contre 449/470 = 95,5 % avant. Parmi les 367 propositions non signalées à vérifier, 366 correctes ; 103/470 restent signalées, les décisions ne sont pas supprimées. Les répétitions de calibration et d'évaluation viennent des mêmes fichiers de sons isolés, à quatre classes, sans crash : ce résultat n'est pas une garantie de performance sur une autre séance, une phrase rapide, un micro différent ou la voix de l'utilisateur. Le modèle générique conserve 52,7 % sur les attaques appariées du même TEST.

Le benchmark compare la référence précédente figée dans `benchmark/LegacyBeatboxClassifier.kt` au nouveau classement, sur exactement les mêmes exemples. Les tests de régression couvrent les profils partiels, deux classes acoustiquement identiques, les sons éloignés du profil, la confiance générique et les cinq notes MIDI.

### Crash retirée de la détection vocale

À la demande de l'utilisateur, Beatbox reconnaît et apprend uniquement kick, snare, hi-hat fermé et hi-hat ouvert. La crash est exclue des exemples personnels, génériques, métriques et heuristiques, même si elle figure dans un ancien profil. Le panneau Mes sons la masque. Les anciens profils et fichiers vocaux restent conservés, et leurs quatre autres classes restent utilisables. La crash demeure jouable sur la batterie, exportable en MIDI 49/C#2 et sélectionnable par correction manuelle. Les résultats de corpus précédents documentent la version antérieure de la politique de classes.

### Une snare ne doit pas produire plusieurs notes

Le problème confirmé par l'utilisateur est un redéclenchement de l'attaque sur la queue bruitée d'une même snare. `BeatboxAnalyzer` conserve désormais l'enveloppe de l'événement précédent : après la réfractarité de 60 ms, une nouvelle attaque exige soit trois fenêtres de silence (~35 ms), soit un creux inférieur à 40 % du plus faible des deux pics et un nouveau pic atteignant au moins 55 % du précédent. Les fluctuations continues d'un « psh » restent donc dans le même segment avant extraction du timbre et classement. Les creux/silences sont suivis en temps linéaire, sans reconstruire des listes par candidat. Le volume maximal d'un segment est également limité à sa vraie fin, pas au prochain événement lointain.

Tests de régression : une snare à souffle irrégulier donne une frappe ; cinq snares séparées donnent cinq frappes ; deux hi-hats et deux snares espacés de 100 ms restent distincts. Le modèle générique est recalculé avec cette segmentation sur les mêmes 21 participants AVP TRAIN (1008 exemples), toujours hors des sept participants TEST.

Mesure d'attaques sur les 787 références AVP TEST : avant, 886 propositions / 750 appariées / 136 fausses attaques ; après, 758 / 731 / 27. Précision 96,4 %, rappel 92,9 %, F1 94,6 % (avant 89,7 % de F1). Le regroupement supprime donc 109 fausses attaques supplémentaires, au prix de 19 attaques de référence appariées en moins. Cette mesure porte sur des sons isolés du corpus, pas sur les coups réellement effectués par l'utilisateur. Classe générique sur attaques appariées : 56,8 % ; après dix exemples personnels par classe : 433/451 = 96,0 % sur les répétitions restantes des mêmes fichiers, sans autre séance ni crash.

Les profils personnels existants restent lisibles. Un apprentissage réalisé avec des sous-fragments de snare peut être refait avec le bouton Recommencer de Mes sons pour apprendre les segments complets. Les WAV personnels ne sont jamais inclus dans les livrables. `BeatboxPersonalRecordingBenchmark` permet un diagnostic local facultatif via BEATBOX_PERSONAL_FOLDER et BEATBOX_PERSONAL_REPORT ; il est ignoré sans ces variables.

### Beatbox « Un par un »

Dans Beatbox, le choix Libre / Un par un ajoute un parcours guidé Snare → Kick → Hi-hat. L'utilisateur peut aussi choisir directement l'une de ces percussions ou le hi-hat ouvert ; la crash demeure exclue. Chaque prise est un essai distinct : écoute de la prise seule, Refaire (abandonne uniquement l'essai) ou Valider (remplace uniquement la couche de cette percussion). Les autres couches validées sont conservées. Les changements de mode et de percussion sont désactivés tant qu'un essai attend sa décision ; le brouillon n'est pas exportable. Le BPM peut changer pendant la réécoute et avant validation.

La capture guidée reprend un décompte de quatre temps de Metronome, comme la Mélodie, mais sans clics pendant le jeu. L'origine sonore est placée dans la timeline du micro via AudioSource.audioPositionMsAt ; une source de test utilise quatre temps dans ses propres échantillons. Le décompte est coupé avant segmentation. Chaque couche commence au même zéro après le décompte, les silences initiaux sont conservés (une snare sur le deuxième temps n'est pas ramenée au premier). Les débuts sont calés sur la grille du BPM et la lecture utilise les samples existants.

BeatboxClassifier.classifyForInstrument cherche la proximité avec les exemples de la percussion choisie, personnels ou génériques, et élargit sa tolérance de timbre. Les attaques acceptées conservent obligatoirement cette percussion même si le classement libre préférerait une autre classe. Ce mode ne génère pas une note à chaque bruit : segmentation avec silence, seuil RMS, protection contre les redéclenchements et refus des timbres très éloignés restent actifs. Valider une prise ne l'ajoute pas automatiquement au profil vocal afin de ne pas entraîner le mode libre sur des sons tolérés mais mal étiquetés. Les seuils du mode guidé restent à valider sur la voix de l'utilisateur.

L'envoi d'un rythme guidé utilise ProjectsViewModel.addDrumLayers : une piste par percussion (Snare, Kick, Hi-hat, etc.), départ commun, BPM source conservé, noms uniques et sauvegarde JSON habituelle sans modification de format. L'export MIDI de la prise complète garde le canal 10. Les couches et l'essai restent en mémoire dans le ViewModel pendant les allers-retours, comme la prise habituelle.

### Réécoute de la ligne guidée

Un bouton pleine largeur « Écouter la ligne [percussion] » permet d'écouter la prise en essai, puis reste disponible après validation pour réécouter la ligne qui vient d'être faite. Sélectionner une percussion déjà validée permet d'écouter cette ligne seule. Le bouton inférieur est actif dès le premier essai ; il lit la ligne en essai, puis devient « Tout écouter » pour les couches validées. `playingLine` distingue l'écoute isolée de l'écoute d'ensemble ; passer de l'une à l'autre démarre directement la nouvelle écoute. Le résultat écouté est la ligne de batterie transcrite, au BPM choisi.

### Seuil sonore du micro relevé

Les captures Beatbox (libre, Un par un et apprentissage) utilisent un seuil d'attaque RMS de 0,03, dix fois le plancher de 0,003 utilisé auparavant, avec un pic minimal de 0,0375. Le bruit de fond peut relever davantage ce seuil. Les queues de son continuent d'être segmentées avec le seuil de fermeture inférieur, pour préserver le timbre et les résonances. Les imports et benchmarks conservent leur sensibilité précédente via le paramètre minimumRms de BeatboxAnalyzer. Un son insuffisant déclenche un message demandant de se rapprocher du micro. Le filtre mesure le niveau reçu, pas la distance : un bruit éloigné très fort peut toujours dépasser le seuil. Les chiffres de corpus décrivent l'analyse de fichiers, pas ce nouveau filtrage de capture rapprochée.

### Métronome audible et filtrage de sa reprise

Beatbox propose « Écouter le tempo · [BPM] » avant la prise et « Couper le métronome » pour arrêter cette préécoute. Un changement de BPM relance la préécoute au tempo choisi. Les prises libres et Un par un jouent désormais un clic continu au BPM de capture ; Un par un conserve ses quatre temps de décompte. L'apprentissage vocal reste sans clic sonore automatique. La lecture d'une ligne, l'enregistrement d'une nouvelle prise, les sons modèles et la sortie de l'écran arrêtent la préécoute isolée. L'arrêt d'une prise coupe son métronome. Le BPM reste verrouillé pendant la capture, comme auparavant.

Le métronome Mélodie conserve son clic de bruit existant. Metronome(beatboxTone=true) utilise un sinus de 6 kHz à enveloppe sin² de 30 ms, gain 0,25 au temps accentué puis 0,15. BeatboxClickFilter applique deux filtres réjecteurs Q=8 à cette fréquence, et un réjecteur sur les deuxième et troisième harmoniques présentes sous Nyquist. Les états des filtres sont conservés d'un bloc micro à l'autre. Le filtrage a lieu dans BeatboxPipeline avant la mesure du niveau, le stockage PCM et la segmentation, dans toutes les captures (y compris apprentissage et sources contrôlées). Les imports restent inchangés. Le volume minimal élevé demandé précédemment reste actif.

Cette réjection agit sur des fréquences étroites, jamais par suppression des fenêtres autour des temps : les coups joués exactement sur le métronome restent analysés. Les caractéristiques des anciens profils restent compatibles, mais des timbres très étroits près des fréquences retirées peuvent être atténués. Le filtrage n'est pas une annulation d'écho acoustique complète : distorsion, volume des haut-parleurs et acoustique réels restent à tester sur l'appareil de l'utilisateur.

Tests ajoutés : clics forts avec écho sans note détectée, vraies percussions superposées aux clics conservées, dérive de fréquence ±40 Hz et continuité exacte entre blocs. Le test Android guidé vérifie aussi la préécoute du tempo, sa mise à jour en BPM et son arrêt. Les anciennes mesures de corpus restent des mesures d'analyse de fichiers ; elles ne valident pas une isolation acoustique complète sur un téléphone.

### Sensibilité adaptée au micro des écouteurs

Après passage de l'utilisateur à des écouteurs avec micro, le plancher des captures Beatbox passe de RMS 0,03 à 0,008 (pic minimal 0,01 au lieu de 0,0375). Cela s'applique au mode libre, Un par un et à l'apprentissage. Le seuil adaptatif de bruit, le filtrage du métronome et la protection contre les doubles déclenchements sont conservés. Les imports restent au seuil précédent. Un test contrôle qu'une snare faible auparavant rejetée passe désormais, tandis qu'une frappe encore plus faible reste filtrée. Le comportement réel dépend du niveau fourni par le micro des écouteurs.

Le filtre du clic passe à trois étages de réjection de la fondamentale (Q=8), avec ses réjecteurs d'harmoniques inchangés. Cette adaptation accompagne le plancher 0,008 : dans le test contrôlé de clic fort désaccordé de ±40 Hz, le RMS résiduel maximal passe d'environ 0,0100 à 0,0018, sous le seuil d'ouverture abaissé.

### Grille rythmique commune — Mélodie et Drums

Les graphiques utilisent une grille 4/4 à doubles-croches : débuts de mesure rouges et épais, temps principaux plus épais, subdivisions plus fines. Une règle de 20 dp affiche les repères mesure.temps (1.1, 1.2… 2.1) en gras ; les repères sont espacés automatiquement pour rester lisibles sur les longues prises. La grille est aussi visible avant la première note et dans la loupe d'édition d'une note. Les bandes compactes de composition gardent les traits, sans règle chiffrée.

`BeatGrid` calcule les positions depuis une origine fixe et le BPM sans accumuler d'arrondis ; `TimeGrid` partage le dessin et la gestion de densité. Drums utilise son temps courant et son BPM. Mélodie conserve la référence temporelle de la prise, comme ses notes et sa courbe : gridBpm et gridOriginMs suivent le tempo source et l'origine du premier temps après le décompte. Cette origine est actualisée avec l'horloge micro pendant la capture. Changer le tempo d'écoute conserve les positions musicales des repères. Les gestes de notes et de curseur restent exprimés dans leur repère habituel ; les quatre zones tactiles Drums sont décalées de la hauteur de la règle.

La grille est visuelle : cette modification n'ajoute pas de quantification automatique ni de changement des hauteurs, durées ou vélocités. Les accords et l'éditeur de notes de la version réunie sont conservés. Tests des positions de doubles-croches/temps/mesures, du décompte et d'une fenêtre défilante, de l'absence de dérive à BPM 93 ; contrôle Android des notes Drums et du déplacement d'une note dans la loupe.


### Calage automatique commun des notes et percussions

Le calage est maintenant actif par défaut pour Mélodie, les pads de batterie et Beatbox (libre et Un par un). Les dates brutes restent disponibles ; affichage, écoute, export MIDI et envoi utilisent les dates calées. Mélodie peut encore désactiver le calage dans ses réglages ; sans tempo de projet, elle utilise le BPM source et le zéro de la prise, sans inventer un décompte.

`snapToBeatGrid` choisit entre les deux doubles-croches voisines. La distance est dominante ; une petite pénalité de 0,04 pas pour les croches et 0,08 pas pour les doubles-croches privilégie les temps principaux dans les seules situations presque équidistantes. Une position déjà sur la grille est conservée. Ce choix est une heuristique rythmique locale, pas une reconnaissance certaine de l'intention ni un détecteur de BPM. Les hauteurs, classes et vélocités sont conservées. Les fins mélodiques sont aussi calées, de durée positive ; les notes ramenées à une même attaque restent distinctes. Les percussions gardent la durée exacte de leur sample et leur polyphonie.

Tests : temps ambigus, syncopes exactes, BPM 40/93/120/300, origine avec décompte, absence de dérive et idempotence, conservation des notes rapprochées et des résonances de cymbales.


### Transposition de la mélodie par octave

Sous le piano roll, les boutons « −1 octave » et « +1 octave » décalent toutes les notes de douze demi-tons par appui, comme une correction manuelle globale. Les accords suivent leurs fondamentales ; le rythme, le tempo et les vélocités sont conservés. Le dessin, l'écoute, le MIDI et l'envoi au projet reprennent ces mêmes notes corrigées. Une écoute en cours reprend au curseur après le changement. Les commandes apparaissent après la prise et sont bloquées si la mélodie avec ses accords sortirait de l'intervalle MIDI 0–127, sans écrêter les intervalles. Les Drums sont inchangés.


### Piano doux échantillonné et accords

Le piano de préécoute est remplacé par une adaptation de Salamander Grand Piano V3 d'Alexander Holm (CC BY 3.0). Trente samples de la couche douce v4, espacés de trois demi-tons de A0 à C8, sont embarqués dans `resources/piano`. Conversion mono PCM16 44,1 kHz, offsets et correction d'accordage retuned du SFZ, filtre doux 6,5 kHz, huit secondes maximum et fondus ; aucune boucle artificielle de sustain. Les extrêmes MIDI sont transposés depuis le sample le plus proche. `sources.json` conserve les empreintes, la révision source et les transformations ; `LICENSE.txt` et `NOTICE.txt` sont embarqués et une attribution apparaît dans les réglages Mélodie. Le script `tools/prepare_soft_piano.py` reproduit les fichiers avec Python standard et ffmpeg ; aucune nouvelle dépendance Android. Ce piano ne provient pas de LABS.

`PianoSampleBank` est préchargé par le fil audio avant de démarrer AudioTrack, sans lecture de fichier au déclenchement d'un accord. `TempoRenderer` relit les samples par interpolation linéaire et applique les pitch bends ; l'horloge musicale demeure indépendante de la hauteur. Relâchement de 160 ms, gain de piano ajusté progressivement à la polyphonie (1/racine du nombre de voix), sans changer le gain de batterie. Les boucles du mélangeur évitent d'allouer des itérateurs à chaque échantillon. Les WAV de batterie et leur rendu sont conservés.

La roue des notes, l'aperçu d'un accord, les prises et les projets emploient désormais le même TempoPlayer ; les préécoutes de notes/accords ne passent plus par le synthé MIDI Android ni par des fichiers temporaires. Une nouvelle audition remplace la précédente et arrête l'écoute d'ensemble ; la sortie de l'écran et une nouvelle prise arrêtent les auditions. Les fichiers exportés restent des MIDI avec les mêmes notes : les sons entendus dans un DAW dépendent de son instrument.

Vérifications : fondamentales de six notes simultanées, marge avant écrêtage, fin de notes et samples, stabilité de hauteur après changement de BPM, pitch bend, seek, tests des projets/batterie et aperçu WAV produit par le moteur de l'application. L'écoute réelle sur la tablette reste à valider par l'utilisateur.


### Restauration du lecteur flottant après réunion des versions

Le lecteur flottant, absent de la version réunie de base, est réintégré à la racine de MainActivity. Il apparaît dès qu'un projet existe, sur Accueil, Composition, Mélodie et Drums. Carré déplaçable de 128 dp : choix du projet, lecture/pause, ouverture de sa composition et BPM/progression. La position relative est mémorisée et bornée à la zone visible ; le projet sélectionné est conservé dans projets.json avec repli vers le dernier projet en cas de suppression ou d'ancien fichier. Les réglages de la nouvelle grille, du calage automatique, de l'octave et du piano échantillonné sont conservés.

La navigation interne ne coupe ni ne remet à zéro le projet en lecture. L'application mise en arrière-plan le met en pause. Pendant la capture/analyse, le lecteur demeure visible mais ses commandes sont verrouillées pour garder une horloge fixe. Une prise lancée sur le projet en lecture reprend son BPM et la position réellement entendue (BackingTake + horloge micro), sans nouveau décompte ; Mélodie et Drums gardent ce placement pour l'envoi au projet. La référence temporelle de la grille Mélodie est aussi mise à jour pendant la prise superposée.

Le test Android FloatingProjectPlayerTest couvre déplacement, menu, navigation Projet → Drums sans interruption, capture pads et Beatbox guidé sur la lecture, mélodie de démonstration superposée, sélection sauvegardée et suppression du projet sélectionné. Les tests BackingTakeTest contrôlent la compensation du démarrage retardé du micro.


### Lecture en boucle — quatre mesures fixes

Mélodie, Drums et le projet complet proposent le même bouton sélectionnable « Boucle · 4 mesures ». La zone lue est toujours [0, 16 temps[ (quatre mesures 4/4) au BPM choisi : 8 s à 120 BPM, 3,2 s à 300 BPM. Une prise plus courte attend en silence jusqu'à la fin des quatre mesures ; les attaques situées après cette zone ne sont pas lues tant que la boucle est active. Les prises, pistes et exports MIDI restent complets et inchangés. L'activation pendant la lecture reprend au début ; la désactivation revient à l'écoute normale. Mélodie/Drums conservent le choix en mémoire ; le projet mémorise `loopEnabled` dans son JSON (optBoolean false pour les anciens fichiers), et le lecteur flottant utilise ce choix.

La répétition est faite dans TempoRenderer, dans le flux AudioTrack existant, sans recréation de lecteur entre les tours. L'horloge de référence reste monotone ; seule la phase de planification des notes et du curseur revient à zéro toutes les 8000 ms au tempo de référence. Les dépassements fractionnaires sont conservés pour éviter une dérive d'arrondi ; les changements de BPM gardent la durée musicale de seize temps. Les pitch bends repartent de leur état initial. Les notes longues sont relâchées à la frontière, avec leur fondu habituel, et les queues de cymbales continuent sans coupure. Composition affiche une durée et des bandes de quatre mesures quand la boucle est active. Les commandes sont désactivées pendant la capture/analyse.

Tests : prise courte avec silence jusqu'au retour, attaques hors zone exclues, queue de crash traversant la frontière intacte, hauteur et pitch bend au tour suivant, BPM variable et migration JSON. Le parcours Android vérifie les trois boutons, leur état actif/inactif, le retour du curseur après quatre mesures et la conservation des données/export.
