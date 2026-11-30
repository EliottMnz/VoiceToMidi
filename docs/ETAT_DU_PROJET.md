# VoiceToMidi — état du projet

*[English version](PROJECT_STATUS.md)*

*Mis à jour le 27 octobre 2026 (refonte de l'interface, écoute au piano, correction des notes, accueil à trois modes). Ce document s'adresse à un humain ou à un agent IA qui reprend le projet : il explique le but, ce qui existe, comment ça marche, comment c'est mesuré, et ce qui reste ouvert.*

> **Mise à jour du 1er décembre 2026.** Les sections 1 à 9 décrivent la partie Mélodie telle qu'elle était le 27 octobre. Ce qui a été ajouté depuis est décrit dans les sections datées en bas du document et l'emporte en cas de contradiction : tempo par projet, mode Drums et Beatbox, piano échantillonné (l'écoute n'utilise plus le synthé MIDI d'Android), grille de temps, calage automatique activé par défaut, boucle de 4 mesures, transposition par octave et lecteur de projet flottant. Aujourd'hui : **169 tests JUnit sur PC** (`./gradlew testDebugUnitTest`), dont 7 ignorés exprès (mesures sur des jeux de données externes).

---

## 1. Le but

Une appli Android qui **transforme une mélodie chantée en fichier MIDI**, à importer ensuite dans un logiciel de musique (FL Studio pour l'auteur).

Contraintes qui guident tous les choix :

- **Aucune connaissance musicale requise.** Pas de choix de gamme, pas de termes techniques à l'écran : on chante, on arrête, on récupère ses notes.
- **Pour les débutants comme pour les confirmés.** Les débutants chantent faux, hésitent, dérivent ; les confirmés font des ornements, des notes hors gamme volontaires et des sauts d'octave. L'appli ne doit casser ni les uns ni les autres.
- **Le résultat doit être utilisable dans un DAW** : les bonnes notes, au bon moment, sans notes parasites.

## 2. Ce que fait l'appli aujourd'hui

L'accueil propose trois modes : **Mélodie** (tout ce qui suit), **Composition** et **Drums** (batterie jouable et Beatbox, voir les sections datées en bas). La Composition contient des **projets**, sauvegardés sur le téléphone (`projets.json`, via `ProjectJson`). Un projet regroupe des pistes (mélodies, plus tard drums) qui démarrent toutes à 0 ; « Tout écouter » écrit les pistes non coupées dans **un seul fichier MIDI, une piste par canal** (`MidiFileWriter.writeTogether`), donc elles jouent forcément synchro. Chaque piste a un bouton muet (on peut couper en pleine écoute sans perdre la position), toucher une piste place la lecture. Envoyer une mélodie depuis le mode Mélodie ouvre « Envoyer dans… » (projet existant ou nouveau) ; « Ajouter une mélodie » depuis un projet ouvre le mode Mélodie, qui envoie alors directement dans ce projet puis y revient. Le but à terme : faire une mélodie, des drums, et assembler un morceau complet dans la composition.

Dans le mode Mélodie :

- **Enregistrement au micro** (PCM 16 bits mono, 44,1 kHz), avec une **petite courbe en direct** de la voix (mini piano roll sur 2 octaves, nom des notes en français, note courante en surbrillance).
- **Gros bouton "maintiens pendant la note"** (facultatif) : l'utilisateur appuie au début de chaque note et relâche à la fin. Le premier appui lance l'enregistrement s'il n'a pas commencé.
- **Analyse complète après l'arrêt** (pas en temps réel) : justesse, découpage en notes, tonalité, nettoyage.
- **Import d'un fichier audio** (bouton « Importer ») : m4a du Dictaphone de l'iPhone, mp3, wav... décodés par `MediaExtractor`/`MediaCodec`, convertis en mono 44,1 kHz, puis analysés exactement comme une prise au micro. Permet de tester sa voix sans téléphone Android (enregistrer sur iPhone, glisser le fichier sur la fenêtre de l'émulateur, l'importer).
- **Export MIDI** (SMF format 0). À l'export, l'appli demande **le BPM du projet FL Studio** (pré-rempli avec le tempo du projet s'il a été donné) : le MIDI est écrit à ce tempo, donc les notes tombent au bon endroit à l'import.
- **Options repliables, toutes facultatives** :
  - **Tempo du projet (BPM)** : s'il est donné, chaque prise au micro commence par **4 clics de décompte** (`Metronome`), et le MIDI exporté commence sur le 1er temps qui suit. L'instant où chaque clic est *entendu* est connu par l'horloge du haut-parleur (`AudioTrack.getTimestamp`), et placé dans l'enregistrement par l'horloge du micro. Le clic est un bref bruit sans hauteur, pour que le micro ne le prenne pas pour une note. Avec un tempo seulement : « Entendre le métronome pendant la prise » et « Caler les notes sur le tempo » (quantification sur les doubles-croches). Sans tempo, pas de quantification : la grille ne tomberait pas sur les temps chantés.
  - **Gamme de mon projet** (automatique par défaut, ou une des 24 gammes majeures / mineures) : chaque note est ramenée à la note de la gamme la plus proche (voir 5.5).
  - **« Rendre plus juste »** (voir 4.3 et 4.7) et **pitch bend** (vibrato).
  - Le tap tempo a été retiré (il ne servait qu'à pré-remplir le BPM).
- **Mode démo** sans micro : des voix synthétiques, dont « Au clair de la lune » chanté par un débutant simulé (~30 s, chant 30 cents trop bas, fausses notes légères, hésitations). L'appli y retrouve les 33 notes exactes ; l'export ouvert dans FL Studio a été vérifié par l'auteur.
- **Diagnostic des prises réelles** : chaque prise au micro est sauvegardée (WAV brut + appuis + notes + mesures frame par frame) dans le dossier `prises` de l'appli, les 10 dernières sont gardées. Sert à comprendre un résultat étrange après coup.
- **Garde-fous de volume** : en dessous de ~-50 dBFS, le son est traité comme du silence (sinon YIN trouve des "notes" dans le bruit de fond) ; une prise entièrement trop faible affiche un message au lieu de notes.
- **Source micro `VOICE_RECOGNITION`** (sinon `MIC`) : gain calibré, sans gain automatique ni débruitage. **Jamais `UNPROCESSED`** : sur la Galaxy Tab A8 (SM-X200, Android 13) de l'auteur, l'appareil la déclare non prise en charge mais l'ouvre quand même et livre un son ~35 dB trop faible (aucune note détectée). Le test `MicSourceProbe` (sur l'appareil, lancé à la main) mesure chaque source en jouant un La par le haut-parleur.
- **Datation des appuis** : par l'horloge du micro (`AudioRecord.getTimestamp`), qui inclut la latence matérielle ; à défaut, estimation par les frames reçues. Sur la tablette, dater les appuis avec « la dernière frame analysée » les plaçait ~300 ms trop tôt. Les appuis de moins de 80 ms (ex. celui qui lance l'enregistrement) ne sont pas des notes.

- **Vue d'ensemble de la prise** : à la fin de l'analyse, la courbe se dézoome sur toute la prise et les notes trouvées apparaissent en barres (piano roll). Toucher une note ouvre une **roue de notes** : chaque note qui passe au centre est jouée au piano et redessinée dans le graphique ; on valide ou on supprime la note. Le vibrato exporté (pitch bend) est mesuré autour de la hauteur trouvée par l'analyse, donc une note corrigée garde son vibrato.
- **Écoute au piano** : les notes telles qu'elles seraient exportées sont jouées par un piano échantillonné (`TempoPlayer`/`TempoRenderer`, samples Salamander Grand Piano ; à l'origine par le synthé General MIDI d'Android, voir les sections datées en bas). Un curseur sur la vue d'ensemble choisit d'où écouter (toucher pour le placer, glisser pour le déplacer) ; la note jouée s'allume.
- **Envoi dans la composition** : les notes exportées (mêmes options), décalées pour commencer à 0 si aucun tempo de projet n'a été donné.

Interface : Jetpack Compose, thème sombre (noir, rouge sang), police système, coins arrondis, une seule action principale par écran (bouton d'enregistrement rond en bas, pavé « maintiens » au-dessus, réglages dans un panneau qui monte du bas). Changer « Rendre plus juste » ou la gamme ré-analyse la prise et **efface les corrections faites à la main**.

## 3. Architecture

```
app/src/main/java/com/example/voicetomidi/
├── audio/      capture micro (AudioCaptureManager), fenêtrage (PcmWindower),
│               voix synthétique de démo (SyntheticVoiceSource, DemoScenario),
│               métronome, diagnostic des prises (TakeDiagnostics),
│               import de fichiers audio (AudioFileDecoder, FileAudioSource)
├── pitch/      détection de hauteur YIN (YinPitchDetector)
├── pipeline/   VoiceToMidiPipeline : micro -> fenêtres -> YIN + RMS -> frames
├── notes/      tout l'algorithme musical :
│               MelodyAnalyzer (chef d'orchestre de l'analyse finale,
│                 étapes activables via AnalysisSteps : AS_SUNG par défaut, CORRECTED)
│               TuningEstimator (justesse / dérive)
│               KeyDetector (tonalité)
│               ViterbiNoteSegmenter (découpage HMM)
│               NoteSegmenter (découpage temps réel, pour l'affichage en direct)
│               Quantizer, PitchBendEvent, Scale, PitchMath
├── midi/       MidiFileWriter (écriture SMF à la main, javax.sound.midi n'existe pas sur Android)
├── ui/         HomeScreen (accueil), RecordingScreen + RecordingViewModel (mode Mélodie),
│               SingingWidgets (courbe / piano roll, pavé, bouton d'enregistrement),
│               CompositionScreen + ProjectsViewModel (projets et pistes), DrumsScreen + DrumsViewModel,
│               FloatingProjectPlayer (lecteur flottant), TimeGrid (grille de temps), thème
├── drums/      batterie (DrumInstrument, DrumSampleBank) et Beatbox (drums/beatbox/)
└── project/    Project, ProjectJson (modèle et sauvegarde des projets)

app/src/test/java/com/example/voicetomidi/
├── notes/, midi/, pitch/, pipeline/   tests unitaires et d'intégration
└── benchmark/  VocaditoBenchmark (mesure sur vraies voix), VocaditoMidiExport (export pour DAW + page HTML)
```

Flux de données :

1. `AudioCaptureManager` lit le micro par paquets.
2. `VoiceToMidiPipeline` découpe en fenêtres de **2048 échantillons (~46 ms), pas de 512 (~11,6 ms)**. Pour chaque fenêtre : volume RMS et hauteur YIN. Cela donne une `RawPitchFrame(timestampMs, frequencyHz, confidence, rmsAmplitude)`.
3. Pendant l'enregistrement, `NoteSegmenter` (règles avec hystérésis) donne une note "stabilisée" pour l'affichage en direct uniquement.
4. À l'arrêt, `MelodyAnalyzer.analyze(frames, taps)` produit les notes finales. C'est le cœur du projet.

## 4. Les algorithmes, étape par étape

### 4.1 Détection de hauteur : YIN

YIN (de Cheveigné & Kawahara, 2002) : fonction de différence, normalisation cumulative, premier minimum sous un seuil de 0,15, interpolation parabolique. Plage 50 à 1500 Hz. Confiance = 1 − valeur du minimum. Ses erreurs d'octave ne représentent qu'environ 1 % des notes (voir 5.4) : contrairement à ce que disait une version précédente de ce document, YIN n'est **pas** la principale source d'erreurs mesurée.

### 4.2 Portes de volume

- Volume absolu minimal `MIN_VOICE_RMS = 0.003` (~-50 dBFS) : en dessous, frame non voisée.
- Porte relative : une frame plus faible que 6 % du volume "fort" de la prise (90e percentile des frames voisées) est considérée comme du souffle ou du bruit.

### 4.3 Calibrage de justesse : `TuningEstimator` (désactivé par défaut)

**Actif seulement avec l'option « Rendre plus juste »** (`AnalysisSteps.CORRECTED`). Par défaut (`AnalysisSteps.AS_SUNG`), l'appli garde la hauteur chantée : sur vocadito, le calibrage faisait mieux sur 4 extraits mais moins bien sur 7, et coûtait 3 à 4 points au total (voir 5.4).

Problème : quelqu'un qui chante tout 40 cents trop bas a des intervalles justes, mais chaque note tombe entre deux demi-tons et l'arrondi oscille au hasard. Un débutant dérive aussi lentement au fil de la prise.

- Modèle : **décalage(t) = a + b·t** (décalage de départ + vitesse de dérive), ajusté sur toute la prise.
- Pour chaque frame, on garde l'écart au demi-ton le plus proche (−50 à +50 cents). Ces écarts sont **circulaires** (+50 et −50 sont le même point). Pour chaque dérive candidate b (−8 à +8 cents/s, pas de 0,25), le meilleur a est une **moyenne circulaire**. On garde le couple qui aligne le mieux les frames sur la grille.
- Pondération : confiance YIN × stabilité de la hauteur (les glissés ne disent rien du diapason).
- Avant la mesure, la hauteur est **lissée sur ±100 ms** : cela annule le vibrato. Sans ce lissage, un vibrato de ±60 cents faisait croire à un décalage de 50 cents.
- Garde-fous : une dérive n'est acceptée que si l'alignement obtenu est bon (concentration ≥ 0,6) et nettement meilleur que sans dérive (+0,3). Sinon, sur une voix très dispersée, on "inventait" des dérives dans le bruit. Si l'alignement est mauvais même sans dérive (< 0,2), aucune correction n'est appliquée.
- **Pourquoi une droite et pas une fenêtre glissante** : une fenêtre courte absorbait les erreurs propres à chaque note (le chanteur avait l'air juste, alors qu'il ne l'était pas), et une fenêtre longue était en retard sur la dérive aux extrémités.

### 4.4 Découpage en notes

**Mode automatique (sans bouton) : HMM + Viterbi** (`ViterbiNoteSegmenter`, dans l'esprit de pYIN-notes / Tony) :

- États : silence + un état par demi-ton de La1 à Do7.
- Émission : gaussienne en cents (σ = 35) autour de la note, pondérée par la confiance YIN.
- Transitions : rester sur la même note 0,965, rester en silence 0,9, entrer ou sortir du silence 0,02, note vers note ln(0,03) − 0,4 × distance en demi-tons.
- Post-traitement : les morceaux de moins de 60 ms sont fusionnés avec leur voisin, et une 1re note brève à une ou deux octaves de la 2e est recalée (artefact d'attaque).
- **Deux passages** : le 1er donne des notes, d'où une tonalité. Le 2e relance Viterbi avec un léger coût d'entrée dans les notes hors gamme (0,5 × ln(prior)).

**Mode bouton** : chaque appui donne une note. Ses bornes sont recalées sur la voix :

0. **décalage systématique** : s'il existe un décalage (±400 ms) qui fait coïncider nettement plus d'appuis avec des événements de voix (débuts de son, changements de note) que l'absence de décalage, et qu'il dépasse 130 ms, tous les appuis sont décalés d'autant (corrélation, pas médiane : avec des notes courtes, l'événement le plus proche d'un appui en avance est souvent la note précédente). Sur la tablette de l'auteur, les appuis arrivaient ~250 ms avant la voix ; benchmark avec un doigt simulé 150-300 ms en avance : 0,36 → 0,70 ; doigt en retard de 40-120 ms : inchangé (0,73) ;
1. si un début ou une fin de son (silence → voix, petits trous ≤ 60 ms comblés) se trouve à ±150 ms de l'appui, on s'y cale ;
2. sinon (chant lié, sans silence entre les notes), on cherche **juste avant l'appui** le moment où la hauteur médiane change d'au moins 0,7 demi-ton : le doigt arrive presque toujours après la voix ;
3. une note se termine au plus tard quand la suivante commence ;
4. ce qui est chanté à plus d'1 s de tout appui est découpé en automatique (Viterbi), au lieu d'être perdu : sur une prise de 40 s avec 3 appuis au début, 3 → 29 notes. Sans effet sur vocadito (les appuis simulés couvrent toutes les notes).

Ce recalage sur le changement de hauteur a fait passer le mode bouton de 0,52 à 0,68 sur le benchmark.

### 4.5 Une hauteur par note

Médiane pondérée (par la confiance) du **cœur** de la note : les 20 % de chaque bord sont ignorés, dans la limite de 80 ms, car c'est là que la voix attaque et glisse. En mode bouton, les frames à plus de 6 demi-tons de la médiane sont écartées (erreurs d'octave ponctuelles). En mode automatique, la médiane est bornée à ±0,49 demi-ton autour de la note choisie par Viterbi : la laisser contredire Viterbi coûtait des notes justes.

### 4.6 Tonalité : `KeyDetector`

- Approche bayésienne sur les 24 tonalités (12 majeures, 12 mineures naturelles), avec les profils de **Krumhansl-Kessler élevés au carré** (bruts, ils étaient trop timides : 68 % de confiance sur 15 notes d'une gamme de Do). Chaque note vote, pondérée par sa durée (durée/300 ms, bornée entre 0,5 et 2). Une note entre deux demi-tons vote pour les deux (assignation douce, σ = 0,3 demi-ton).
- Résultat : une distribution de probabilités. La confiance affichée est celle du *jeu de notes* (majeur et relatif mineur confondus). La tonalité n'est montrée à l'utilisateur que si la confiance dépasse 60 %.
- Pour la correction, les probabilités sont « tranchées » (élevées à la puissance 3) : un verdict à 98 % devient quasi certain, une vraie hésitation reste une hésitation.

### 4.7 La gamme comme arbitre, pas comme dictateur

Chaque note choisit le demi-ton qui maximise `gaussienne(hauteur chantée, σ = 25 cents) × prior(gamme)`, avec un poids de 0,3 pour une note hors gamme. Résultat : **seules les notes vraiment ambiguës** (dont le centre tombe à ±8 cents du milieu entre deux demi-tons) basculent vers la gamme. Une note chantée franchement est respectée, même hors gamme.

En mode automatique, cet arbitrage est fait par le 2e passage Viterbi (pas de seconde correction derrière, elle coûtait 2 points) ; son effet est minime (il ne tranche qu'à ±1 cent du milieu). En mode bouton, il est fait note par note (`snap`), **seulement avec l'option « Rendre plus juste »** : par défaut, la note est la médiane arrondie (l'arbitrage coûtait 1 à 2 points sur vocadito).

### 4.8 Nettoyage final (mode automatique)

- **Recollage** de deux morceaux contigus (≤ 30 ms d'écart) tombés sur le même demi-ton.
- **Absorption des hésitations** (« doooo do# doo ») : une note brève (< 150 ms), proche (≤ 2 demi-tons), collée entre deux morceaux de la *même* note au moins deux fois plus longs, est absorbée. Une vraie broderie rapide (« mi fa mi » en notes égales) n'est pas touchée.
- **Séparation des notes répétées** (« Do-Do-Do » avec de simples consonnes) : la hauteur ne bouge pas et la fenêtre de 46 ms déborde sur des coupures aussi courtes, donc le seul indice est le volume. Une note est coupée là où le volume tombe sous 35 % du plus faible des deux pics qui l'entourent, si chaque morceau dure au moins 80 ms.

### 4.9 Pitch bend

À l'export, si l'option est cochée, les frames sont recentrées note par note sur la note finale. Le pitch bend ne garde donc que le vibrato, pas l'erreur de justesse que l'analyse a corrigée. La plage de pitch bend (±2 demi-tons, RPN 0) est écrite explicitement dans le fichier.

## 5. Comment c'est mesuré

### 5.1 Tests automatiques

- 84 tests JUnit sur PC à cette date (169 au 1er décembre 2026), dont 4 mesures sur vraies voix qui ne s'exécutent que si le jeu de données est fourni (voir 5.3). Ils couvrent YIN, Viterbi, le découpage temps réel, la justesse (décalage constant, dérive, bruit à ne pas prendre pour une dérive), la tonalité, l'analyseur (hésitations, notes répétées, appuis en retard, glissés, notes ambiguës, notes hors gamme volontaires, réglage par défaut et « Rendre plus juste »), le MIDI, le pipeline complet sur chaque scénario de démo, et les prises réelles de l'auteur (5.5).
- 2 tests sur l'appareil (`./gradlew connectedDebugAndroidTest`, `AudioFileDecoderTest`) : le test fabrique un vrai m4a (AAC stéréo 48 kHz, comme le Dictaphone) et un wav, et vérifie que l'import les décode en mono 44,1 kHz avec la bonne durée et la bonne hauteur.
- Validation synthétique (scénarios de démo, stress-tests) : utile pour vérifier que le code fait ce qu'on croit, mais **circulaire** (la voix simulée suit les hypothèses de l'algorithme). Elle ne prouve rien sur les vrais chanteurs.

### 5.2 Benchmark sur vraies voix : vocadito

- Jeu de données **vocadito** (CC BY 4.0, https://zenodo.org/records/5578807) : 40 extraits de chant solo, 7 langues, chanteurs de niveaux variés, appareils variés, notes annotées à la main par **deux** musiciens (A1, A2).
- Lancement : `VOCADITO_DIR=<dossier contenant Audio/ et Annotations/> ./gradlew testDebugUnitTest --tests '*VocaditoBenchmark*' -i` (ignoré sans la variable). Après une mesure, faire `./gradlew --stop` : le démon Gradle garde la variable en mémoire et relancerait le benchmark (long) à chaque test.
- **Séparation réglage / test** : les extraits 4, 8, 12... 40 (10 extraits) ne servent à régler aucun paramètre ; les 30 autres (DEV) oui.
- Deux métriques, avec un **couplage maximum** des notes (comme `mir_eval`) :
  - règle « appli » : début à ±100 ms, moins d'un demi-ton d'écart, meilleure transposition globale (−1, 0, +1 demi-ton) ;
  - **COnP standard** : début à ±50 ms, ±50 cents, sans transposition (comparable à la littérature).
- **Intervalle à 95 %** du gain sur l'ancien algorithme, par bootstrap apparié sur les extraits (1000 tirages).
- **Décomposition des erreurs** (`errorBreakdown`) : chaque note de référence est classée OK / début décalé (100-250 ms) / demi-ton / octave / coupée / fusionnée / autre hauteur / ratée, plus les notes « en trop » et le biais médian des débuts.
- **Ablation** (`ablation`) : chaque étape retirée (ou ajoutée) seule.
- Mode bouton simulé : doigt en retard de 40 à 120 ms au début de chaque note, relâché à ±60 ms.
- `VocaditoMidiExport` (variables `VOCADITO_DIR` et `EXPORT_DIR`) exporte pour les 4 plus longs extraits le WAV, le MIDI de l'appli, le MIDI de référence et une page `comparaison.html` (vert = juste, orange = faux ou en trop, pointillés = raté).

### 5.3 Résultats actuels (règle « appli », référence A1)

| Version | DEV (30) | TEST (10, jamais utilisés pour régler) | COnP DEV / TEST |
|---|---|---|---|
| Ancien algorithme (Viterbi seul) | 0,637 | 0,710 | 0,553 / 0,623 |
| Auto (défaut) | 0,644 | 0,716 | 0,550 / 0,618 |
| **Bouton (défaut)** | **0,723** | **0,754** | 0,612 / 0,675 |
| Auto + « Rendre plus juste » | 0,642 | 0,675 | 0,546 / 0,572 |
| Bouton + « Rendre plus juste » | 0,692 | 0,693 | 0,585 / 0,625 |
| Annotateur A2 vs A1 (repère) | 0,757 | 0,817 | 0,718 / 0,766 |

Gain du mode bouton sur l'ancien : [+0,057 ; +0,113] sur DEV (significatif), [+0,010 ; +0,075] sur TEST (10 extraits seulement, intervalle large). Mode auto : gain minime, à peine significatif sur DEV.

Décomposition (A1, % des notes de référence, mesurée le 20 octobre) :

| | OK | début décalé | demi-ton | octave | fusionnée | autre hauteur | ratée | en trop | biais début |
|---|---|---|---|---|---|---|---|---|---|
| ancien | 65 % | 10 % | 6 % | 0,4 % | 4 % | 6 % | 8 % | 0,2 % | 0 ms |
| auto | 66 % | 10 % | 7 % | 0,4 % | 4 % | 5 % | 8 % | 0 % | 0 ms |
| bouton | 65 % | 6 % | **13 %** | 0,6 % | 1,7 % | 9 % | 5 % | 0 % | −17 ms |

La version du 13 octobre de ce tableau donnait 71 % de notes OK en mode bouton : écart non expliqué (le F global, lui, a légèrement progressé), à vérifier.

Ablation (DEV, réglage par défaut) : chaque étape du mode auto (porte de bruit, 2e passage, recollage/hésitations, séparation par volume) pèse moins d'un demi-point ; ajouter le calibrage coûte 2,3 points en mode bouton, ajouter l'arbitrage par la gamme 1,2 point.

### 5.4 Ce que les mesures ont appris (important)

1. **Forcer les notes dans la gamme fait plus de mal que de bien.** La version initiale déplaçait 21 % des notes, et dans 295 cas sur 463 la note était juste avant. Sur de vraies voix, une note hors gamme chantée franchement est presque toujours voulue.
2. **Ne pas inventer de dérive** : sans garde-fous, l'ajustement trouvait des dérives absurdes sur des voix dispersées.
3. **Les erreurs d'octave ne se distinguent pas des sauts d'octave voulus** (même durée, même confiance YIN). Elles ne pèsent qu'environ 1 % des notes. Aucune règle a posteriori n'a été ajoutée.
4. **Le calibrage de justesse divise** : meilleur sur 4 extraits (ex. vocadito 37 : 0,69 → 0,78, chanteur visiblement entre deux notes), moins bon sur 7 (ex. vocadito 24 : 0,66 → 0,44). En moyenne il coûte, d'où le réglage par défaut « tel que chanté » et l'option.
5. **Surapprentissage réel** : avant la séparation réglage/test, plusieurs étapes semblaient utiles sur les 40 extraits mais faisaient *moins bien* que l'ancien algorithme sur les 10 extraits mis de côté. Toute nouvelle idée doit être validée sur TEST.
6. **Le bouton règle le découpage, pas la hauteur** : avec lui, presque plus de notes ratées ou fusionnées, mais les erreurs d'un demi-ton deviennent la première cause d'échec (13 %).
7. **Ce que vocadito ne peut pas mesurer** : l'intention (« fausse note de débutant », chanteur qui veut une note mais en chante une autre). L'annotation note ce qui est chanté. Les jeux « query by humming » (référence = partition) seraient l'outil idéal : MTG-QBH (CC BY 4.0) n'a pas les notes des chansons, et MIR-QBSH n'est plus téléchargeable (lien officiel en 404 en octobre 2026). Reste la voix de l'utilisateur, via l'import.

### 5.5 Prises réelles de l'auteur (`MesPrisesTest`)

Prises à la tablette, dans une pièce bruyante, avec le bouton, sur des chansons connues : 2 × Au clair de la lune, Joyeux anniversaire, Frère Jacques (45 notes). Seules les mesures (frames YIN, appuis) sont dans le dépôt (`app/src/test/resources/prises`), pas le son. Une note est juste si la *mélodie* l'est : alignement (plus longue sous-suite commune) avec la mélodie attendue, à la meilleure transposition près. C'est la seule mesure de l'intention disponible.

| Réglage | Notes justes |
|---|---|
| Tel que chanté (défaut) | 26 / 45 |
| « Rendre plus juste » | 29 / 45 |
| Gamme imposée = celle où la voix chante (la moins bonne des 2 toniques plausibles) | 32 / 45 |
| Meilleure des 12 gammes majeures, choisie après coup (borne, irréalisable) | 39 / 45 |

Ce que ça apprend :

1. La voix de l'auteur tombe à ±20-50 cents des notes, **sans décalage régulier** (concentration circulaire 0,1 à 0,3) : aucun recalage global ne peut corriger ça.
2. **La gamme aide, mais à moitié** : une partie des notes est chantée franchement un demi-ton à côté, sur une note qui est *aussi* dans la gamme (ex. le « fa » de Frère Jacques chanté presque sur le « mi »).
3. **Deviner la gamme sur la voix seule** est difficile quand chaque note est aussi incertaine : plusieurs gammes collent aussi bien.
4. Le bruit fait perdre des notes (appuis où la voix n'est détectée que 5 à 30 % du temps).
5. Contradiction avec vocadito (où « Rendre plus juste » coûte 3 points) : sur ces prises, il gagne 3 notes. vocadito note ce qui est chanté, ces prises ce qui était voulu. 4 prises seulement : indicatif.

## 6. Limites connues et problèmes ouverts

- **Erreurs d'un demi-ton en mode bouton** (14 % des notes) : première cause d'erreur restante. Pistes : bords de note encore pris dans la médiane, notes réellement chantées entre deux demi-tons, désaccord d'annotation.
- **Débuts de notes** : 7 à 10 % de notes à la bonne hauteur mais décalées de 100 à 250 ms ; en mode bouton, les débuts sont en moyenne 17 ms trop tôt.
- **Découpage du chant lié sans bouton** : notes longues parfois coupées, notes rapides parfois fusionnées (vocadito 2 : 53 %).
- **YIN** : erreurs d'octave (~1 %), pas de candidats multiples comme pYIN.
- **Retour sonore et édition limités** : on peut écouter le MIDI au piano et corriger la hauteur d'une note ou la supprimer, mais pas encore modifier son début ou sa durée, ni réécouter sa propre voix. Le piano est celui, assez basique, du synthé intégré à Android.
- **Composition** : les pistes d'un projet démarrent toutes à leur 1re note (ou au 1er temps si un tempo de projet était donné à l'enregistrement) : deux mélodies chantées séparément, sans tempo commun, ne tombent pas rythmiquement ensemble. Pas encore d'export du projet entier, de décalage d'une piste, ni d'instrument ou de volume par piste.
- **Analyse uniquement après l'arrêt**, le temps réel ne sert qu'à l'affichage.
- **Premiers tests sur la vraie voix de l'auteur** (tablette Samsung, « Au clair de la lune » avec le bouton) : après correction du micro et de la datation des appuis, 10 notes justes sur 10 appuis (la 11e note n'avait pas d'appui). Erreur restante typique : une note chantée ~40 cents trop haut qui bascule sur la note voisine, elle aussi dans la gamme (indécidable automatiquement).
- **Tonalités mineures** : seul le mineur naturel est modélisé.

## 7. Pistes pour la suite (à valider sur DEV **et** TEST)

1. **Plus de prises de l'auteur sur des mélodies connues**, au calme et avec le métronome (5.5 n'en a que 4, dans le bruit). À ajouter dans `MesPrisesTest`.
2. **Choix automatique du calibrage, prise par prise** : détecter quand une voix se tient durablement près de ±50 cents (cas où le calibrage aide, ex. vocadito 37) et ne l'activer que là.
3. **Erreurs d'un demi-ton en mode bouton** : analyser les cas (où tombe la médiane, quelle part de la note est un glissé), essayer une médiane sur une fenêtre plus centrée, ou Viterbi contraint à une seule note par appui.
4. **HMM avec durées** (sous-états attaque → stable, comme pYIN-notes) et émission pondérée par la stabilité de la hauteur (moins de faux Ré dans un glissé Do→Mi).
5. **YIN à plusieurs candidats** donnés à Viterbi, ou modèle neuronal léger (PESTO, CREPE, FCPE, Basic Pitch ; licences et tailles à vérifier) via ONNX Runtime, évaluable d'abord dans le benchmark sur PC.
6. **Interface pour les erreurs indécidables** : la réécoute et la correction à la roue existent ; reste à surligner les notes incertaines (probabilités a posteriori du HMM) et proposer l'alternative en un tap (« Mi ou Fa ? »).
7. **Appuis du bouton comme indice dans le HMM** plutôt que découpage imposé (un appui oublié ou doublé ne casserait plus tout). Gros chantier.
8. **Dérive non linéaire** (filtre de Kalman) : à valider sur des prises longues, impossible sur vocadito.
9. **Deviner le tempo sans métronome** pour caler les notes sur les temps : chercher ensemble tempo et position des temps sur les débuts de notes, suivre un tempo qui varie, convertir en temps musicaux puis écrire au BPM du projet. Ambiguïté ×2 / ÷2 à laisser trancher par l'utilisateur. L'ancienne `estimateGridMs` (médiane des écarts, sans position des temps) est toujours dans `Quantizer.kt` mais n'est plus utilisée.

## 8. Environnement et pièges pratiques

- Windows 11, Android Studio, Kotlin 2.2, AGP 9.4, compileSdk/targetSdk 37, minSdk 24, Jetpack Compose.
- En ligne de commande, il faut définir `JAVA_HOME` sur le JDK d'Android Studio (`C:\Program Files\Android\Android Studio\jbr`).
- L'émulateur actuel est une tablette sous Android 12. Pour y mettre un fichier (prise iPhone, etc.) : le glisser sur la fenêtre de l'émulateur (il arrive dans Téléchargements), ou `adb push`. Sous Git Bash, préfixer par `MSYS_NO_PATHCONV=1` sinon `/sdcard/...` est réécrit en chemin Windows.
- **Ancien émulateur Android 17 (API 37, préversion)** : un processus du noyau se bloquait (`kworker … cgroup_release` en état D), et l'arrêt des applis se fige. Résultat dans Android Studio : « Couldn't terminate previous instance of app ». Contournement : `adb shell run-as com.example.voicetomidi kill -9 <pid>`. Vraie solution : un émulateur API 35 ou 36.
- Formatage numérique : la machine est en locale française. Tout texte destiné à une machine (SVG, CSV) doit utiliser `Locale.ROOT` ou `Locale.US`, sinon les décimales sortent avec une virgule.
- Pour récupérer un MIDI exporté depuis l'émulateur : Android Studio → View → Tool Windows → Device Explorer → `sdcard/Download`.

## 9. Questions ouvertes pour un agent qui voudrait aider

- Quel modèle de détection de hauteur embarquable sur Android (taille, latence, licence) donnerait le meilleur gain sur vocadito par rapport à YIN ?
- Comment découper le chant lié sans bouton de façon plus fiable (attaques douces, consonnes voisées comme « l », « m », « n ») ?
- Existe-t-il un moyen fiable de distinguer une erreur d'octave d'un saut d'octave voulu (harmoniques, timbre, contexte) ?
- Quelle métrique refléterait le mieux « ce MIDI est utilisable tel quel dans FL Studio » ?
- Pour la « fausse note de débutant », faut-il une correction automatique ou plutôt une aide à la correction manuelle ?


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
- `DrumSynth` génère des échantillons PCM déterministes. `DrumSoundPlayer` les précharge dans SoundPool hors du fil UI : les taps ne préparent pas de MediaPlayer. La première préparation affiche un état d'attente et désactive les éléments jusqu'au chargement.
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
