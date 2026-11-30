# VoiceToMidi

*[English version](README.md)*

Une appli Android qui **transforme une mélodie chantée en fichier MIDI**, à ouvrir ensuite dans FL Studio (ou n'importe quel logiciel de musique).

On chante, on arrête, on récupère ses notes. Aucune connaissance en solfège n'est nécessaire.

## Ce que fait l'appli

L'accueil propose trois modes :

- **Mélodie** : on chante, l'appli écrit les notes.
  - Enregistrement au micro, avec la courbe de la voix en direct.
  - Pavé **« Maintiens pendant la note »** (facultatif) : on appuie au début de chaque note et on relâche à la fin. Le résultat est nettement plus précis.
  - **Import d'un fichier audio** (m4a du Dictaphone de l'iPhone, mp3, wav…).
  - À la fin, la mélodie entière s'affiche comme un piano roll, sur une grille de temps numérotée (1.1, 1.2…). On peut **l'écouter au piano** (un vrai piano échantillonné) depuis n'importe quel endroit (en faisant glisser le curseur), et **corriger une note** en la touchant : une roue fait défiler les notes, en jouant chacune au piano ; la loupe permet aussi de décaler ou d'allonger la note et de régler sa force.
  - **Faire des accords** sous la mélodie, et **décaler toute la mélodie d'une octave** (−1 / +1 octave).
  - Les notes sont **calées sur le tempo** par défaut (désactivable dans les réglages).
  - **Boucle · 4 mesures** : réécoute en boucle des quatre premières mesures.
  - **Export MIDI** au BPM de ton projet, ou **envoi dans la composition**.
  - **Mode démo** sans micro : des voix synthétiques, dont « Au clair de la lune ».
- **Composition** : des projets, chacun avec son tempo, qui rassemblent mélodies et drums. On écoute toutes les pistes ensemble, on coupe (mute) celles qu'on veut, on peut boucler les quatre premières mesures.
  - Un **lecteur flottant**, déplaçable au doigt, reste visible sur tous les écrans : il lit le projet choisi pendant qu'on navigue, et une nouvelle prise (mélodie ou drums) lancée pendant la lecture se cale sur ce qu'on entend. Pour enregistrer par-dessus le projet, mieux vaut des écouteurs (sinon le micro capte aussi le haut-parleur).
- **Drums** : une batterie jouable rouge mat (kick, snare, hi-hat et crash).
  - Les frappes apparaissent sur une grille à quatre lignes.
  - Maintenir le hi-hat l'ouvre ; un tap court le joue fermé.
  - Enregistrement, écoute, tempo, calage automatique sur le tempo, boucle de 4 mesures, export MIDI et envoi dans un projet.
  - **Beatbox** : enregistrement au micro ou import audio ; à l'arrêt, les attaques sont converties en percussions MIDI et automatiquement calées sur la grille du tempo choisi.
  - **Mes sons** : dix exemples pour chacune des quatre percussions détectables (kick, snare, hi-hat fermé et ouvert). La crash reste jouable au pad mais est exclue de la reconnaissance vocale. La reconnaissance générique reste approximative.
  - Toucher une frappe dans la grille permet de corriger son instrument ou de la supprimer.

## Installer le projet sur ton ordi

### 1. Installer Android Studio

Télécharge la **dernière version** d'Android Studio (gratuit, Windows / Mac / Linux) : https://developer.android.com/studio

Installe-le avec les options par défaut. Rien d'autre à installer : Java, Gradle et les outils Android sont téléchargés automatiquement.

### 2. Récupérer le projet

Le plus simple, directement depuis Android Studio :

1. Sur l'écran d'accueil d'Android Studio : **Clone Repository** (ou, si un projet est déjà ouvert : **File → New → Project from Version Control**).
2. Colle l'adresse : `https://github.com/EliottMnz/VoiceToMidi.git`
3. **Clone**, puis **Trust Project** si Android Studio le demande.

Sans Git : sur la page GitHub, bouton vert **Code → Download ZIP**, dézippe, puis dans Android Studio **File → Open** et choisis le dossier `VoiceToMidi`.

### 3. Attendre la synchronisation

La première ouverture télécharge tout ce qu'il faut (barre de progression en bas, **compter 5 à 15 minutes**). Si Android Studio propose d'installer un composant manquant (SDK, « platform »…), accepte.

### 4. Lancer l'appli

**Sur ton téléphone Android** (le mieux : le micro fonctionne vraiment) :

1. Active le mode développeur : **Paramètres → À propos du téléphone → Informations sur le logiciel**, puis touche **7 fois « Numéro de version »**.
2. Dans **Paramètres → Options de développement**, active **Débogage USB**.
3. Branche le téléphone en USB et accepte la fenêtre **« Autoriser le débogage USB ? »**.
4. Choisis ton téléphone en haut d'Android Studio, puis clique sur ▶.

**Sur l'émulateur** (sans téléphone) : **Tools → Device Manager → +** pour créer un appareil virtuel, puis ▶. Le **mode démo** marche sans micro. Pour chanter dans l'émulateur, il faut relier le micro du PC : bouton **⋯** de l'émulateur → **Microphone** → **« Virtual microphone uses host audio input »** (à réactiver à chaque démarrage de l'émulateur).

Il faut Android 7.0 ou plus récent.

## Récupérer les fichiers MIDI exportés

- Sur un téléphone : l'appli te demande où enregistrer le fichier (Téléchargements par exemple).
- Sur l'émulateur : dans Android Studio, **View → Tool Windows → Device Explorer → `sdcard/Download`**, clic droit → **Save As**.

Pour tester ta voix sans téléphone Android : enregistre-toi avec le Dictaphone de ton iPhone, glisse le fichier sur la fenêtre de l'émulateur (il arrive dans Téléchargements), puis utilise **Importer** dans le mode Mélodie.

## Lancer les tests

Dans Android Studio : clic droit sur le dossier `app/src/test` → **Run 'Tests in…'**.

En ligne de commande :

```
./gradlew testDebugUnitTest
```

Sous Windows, il faut d'abord indiquer le Java fourni avec Android Studio :

```
set JAVA_HOME=C:\Program Files\Android\Android Studio\jbr
gradlew.bat testDebugUnitTest
```

Les mesures sur vraies voix (jeu de données [vocadito](https://zenodo.org/records/5578807)) ne se lancent que si on les active. Voir `docs/ETAT_DU_PROJET.md`, section 5.

## Organisation du code

```
app/src/main/java/com/example/voicetomidi/
├── audio/      micro, import de fichiers, voix de démo, métronome
├── pitch/      détection de la hauteur de la voix (YIN)
├── pipeline/   micro → hauteur + volume, image par image
├── notes/      l'algorithme musical : découpage en notes, justesse, tonalité
├── midi/       écriture du fichier MIDI
└── ui/         écrans (Jetpack Compose) : accueil, mélodie, composition
```

Le projet utilise Kotlin et Jetpack Compose.

## Pour aller plus loin

**[`CONTEXTE.md`](CONTEXTE.md)** : tout ce qu'il faut savoir pour développer une partie de l'appli (attentes, architecture, design, Composition, Drums et Beatbox). À donner à ton agent IA si tu en utilises un.

**[`docs/ETAT_DU_PROJET.md`](docs/ETAT_DU_PROJET.md)** explique tout en détail : le fonctionnement des algorithmes, les résultats mesurés, les limites connues et les pistes pour la suite.

Dans Beatbox, le petit bouton **Mes sons** ouvre l'apprentissage : écoute du modèle, dix répétitions par instrument, réécoute de ta prise et réapprentissage séparé. Les prises validées sont conservées uniquement sur l'appareil pour leur réécoute.

**Beatbox → Un par un** : enregistre séparément snare, kick puis hi-hat (ou choisis la percussion), après quatre temps de décompte. Écoute chaque prise, valide ou refais. La reconnaissance est plus tolérante et garde la percussion choisie ; les couches sont superposées et envoyées en pistes séparées dans la composition.

Le bouton **Écouter le tempo** fait entendre le BPM avant de commencer. Le métronome accompagne les prises Beatbox libres et guidées ; son clic dédié est filtré dans le signal analysé pour limiter les notes parasites, y compris sur les temps où tu joues.
