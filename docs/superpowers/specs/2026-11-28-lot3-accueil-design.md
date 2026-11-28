# Musique Pr — Lot 3 : Accueil, favoris, pastilles, couleur, For you, tri

Document de conception, 2026-11-28. Approuvé dans la conversation (« oui »).

## 1. Intention

L'utilisateur veut une appli plus personnelle :
- un **vrai écran d'accueil** qu'il compose lui-même ;
- des **favoris** ;
- des **infos audio** visibles en un appui ;
- une **couleur d'appli** plus fidèle à la pochette ;
- des **suggestions « For you »** fondées sur ce qu'il écoute ;
- un **tri de bibliothèque** entièrement mémorisé, option Singles comprise.

## 2. Décisions prises avec l'utilisateur

- **Accueil** = un vrai écran à sections, pas seulement des onglets réordonnables.
- **L'onglet « Recherche » est remplacé par « Accueil »**, qui s'ouvre au lancement. Barre : Accueil · Biblio · Télécharger · Paroles · Son · Réglages. La recherche est en haut de l'Accueil et reste dans la Bibliothèque.
- **Sections de l'Accueil :** Reprendre, Favoris, Récents, Plus écoutés, Jamais écoutés, Mes playlists, For you.
  - Chacune peut être affichée ou masquée, et réordonnée (bouton « Modifier », poignée ≡).
  - Choix enregistré.
  - Carrousel horizontal plus « Tout voir ».
- **Favoris :**
  - un cœur dans l'écran de lecture et dans le menu ⋮ ;
  - un onglet « Favoris » dans la Bibliothèque ;
  - l'export en .m3u8 (une playlist « Favoris »).
- **Singles :** option des Albums. « Singles » activé = les albums d'un seul titre sont montrés ; désactivé = masqués. Retenue avec le reste du tri (`TabPref`).
- **Couleur :** la teinte qui couvre la plus grande surface, si elle est assez colorée ; sinon la plus vive comme aujourd'hui. Un fond rose l'emporte sur un petit détail rouge.
- **Deux pastilles** sous la barre de lecture, à la place de « MP3 · 320 kb/s » :
  - le format : FLAC, MP3, AAC, Opus, WAV, AIFF, ALAC, ou « Dolby » pour AC3/E-AC-3 ;
  - la profondeur (« 16 bits », « 24 bits ») ou, à défaut, la fréquence (« 44,1 kHz »).

  Un appui sur l'une ou l'autre ouvre la page Infos du morceau.
- **For you :** il part des 5 artistes les plus écoutés (compteur d'écoutes) ; s'il y en a moins de 3, il complète avec les artistes les plus présents dans la bibliothèque.

## 3. Approches

| Sujet | Retenue | Écartée |
|---|---|---|
| Accueil | Nouvel écran Compose avec sections data-driven (`HomeSection` enum + ordre et masquage dans `AppSettings`) | Une simple reconfiguration des onglets : refusée par l'utilisateur |
| Favoris | Fichier `favorites.json` (uri → date d'ajout) dans `LibraryRepository`, exposé en `StateFlow` | Une playlist .m3u8 comme stockage : lente à réécrire et fragile si le fichier est déplacé ; l'export reste possible |
| Couleur | Fonction pure de choix sur les swatches de Palette (population, saturation, luminosité), testée sur la JVM | Garder `vibrantSwatch` : c'est le défaut signalé |
| Pastilles | Lecture locale du fichier : type MIME et fréquence par `MediaExtractor`, profondeur par STREAMINFO pour FLAC et par l'encodage PCM pour WAV/AIFF ; mise en forme pure testée | Lire le `Format` d'ExoPlayer côté UI : il passe par le `MediaController`, et l'`initializationData` n'est pas fiable de ce côté |

## 4. Conception

### Accueil (`ui/home/HomeScreen.kt`)
- **En-tête :** grand titre « Accueil » (suivi négatif sur le grand texte, cf. apple-design) et champ de recherche. Taper dans le champ ouvre la Bibliothèque en mode recherche, avec le texte.
- **Sections** dans l'ordre de `AppSettings.homeSections` (liste de noms) ; celles de `homeHidden` sont omises :
  - **Reprendre :** une grande carte du morceau en cours, ou sinon du dernier écouté (`stats.recent(1)`). Un appui reprend la lecture ou ouvre le lecteur.
  - **Favoris / Récents / Plus écoutés / Jamais écoutés :** carrousel de pochettes carrées (titre, artiste). Un appui lit la liste de la section à partir de ce morceau. « Tout voir » ouvre la Bibliothèque sur l'onglet correspondant ; pour « Jamais écoutés », c'est l'onglet Titres, sans filtre.
  - **Jamais écoutés :** les 30 plus récemment ajoutés parmi ceux à 0 écoute.
  - **Mes playlists :** cartes de playlists. Un appui ouvre la playlist dans la Bibliothèque.
  - **For you :** reprend `app.downloadModel.forYou`. Un appui ouvre l'onglet Télécharger.
  - Une section vide est omise, sauf Favoris, qui montre une ligne d'aide : « Touchez ♡ dans le lecteur pour ajouter un favori. »
- **« Modifier »** ouvre une feuille avec la liste des sections : interrupteur par section et poignée ≡ pour déplacer, avec suivi du doigt 1:1 et pose par ressort sans rebond, comme la file d'attente. Le résultat est enregistré dans `AppSettings`.

### Navigation
- `Nav.kt` : la destination 0 devient « Accueil » (`Icons.Rounded.Home`) et la destination 1 « Biblio ». « Recherche » disparaît.
- Une demande de navigation partagée (`App.libraryRequest: MutableStateFlow<LibraryRequest?>`, avec un onglet et une requête de recherche éventuelle) permet à l'Accueil d'ouvrir la Bibliothèque sur un onglet.

### Favoris
- `LibraryRepository.favorites: StateFlow<Map<String, Long>>`, `toggleFavorite(uri)`, enregistré dans `favorites.json`.
- Un cœur dans l'écran de lecture, à côté des pastilles : il se remplit avec un léger « pop », par un ressort, et donne un retour haptique.
- Une ligne « Ajouter aux favoris / Retirer des favoris » dans la feuille du menu ⋮.
- Un onglet `LibTab.FAVORIS` (« Favoris »), du plus récent au plus ancien, avec « Exporter en playlist » qui écrit `Favoris.m3u8` par le code de playlists existant.

### Singles
- `TabPref.singles: Boolean = true`.
- Dans l'onglet Albums, une puce « Singles » à côté du tri ; une fois désactivée, elle filtre les groupes d'un seul titre.

### Couleur
- `pickAccent(swatches: List<Swatch(rgb, population)>): Int?` : on garde les swatches de saturation HSL ≥ 0,25 et de luminosité dans [0,15 ; 0,85], puis on prend la plus grande population. S'il n'y en a aucune, on revient au comportement actuel (`vibrantSwatch` / `mutedSwatch`).

### Pastilles
- `AudioBadges.of(mime: String?, sampleRate: Int?, bits: Int?): Pair<String?, String?>` (format, profondeur ou fréquence). Pur et testé.
- La lecture vient de `audioInfo(context, uri)` : `MediaExtractor` pour le type MIME et la fréquence ; la profondeur vient de STREAMINFO pour FLAC, de `KEY_PCM_ENCODING` pour PCM, et de `bits-per-sample` s'il est présent.
- Dans l'écran de lecture, deux pastilles cliquables remplacent `quality`. Un appui ouvre `TrackInfoScreen` pour le morceau, en superposition.

### For you
- `DownloadModel.loadForYou(tracks, playedArtists)` : les artistes viennent de `stats.mostPlayed(200)` → morceaux → premier artiste, compté et pondéré par le nombre d'écoutes, top 5, complété par les artistes de la bibliothèque s'il en manque.

## 5. Non-objectifs
Widget, Android Auto, pochettes animées, traduction (lot 4), formats via FFmpeg (lot 5).

## 6. Anti-objectifs
- Un Accueil lent à s'afficher sur 2 000 titres : tout est calculé avec `remember` à partir des flux, sans I/O sur le fil principal.
- Le premier toucher avalé (même règle que dans le lecteur).
- La perte de l'ordre des sections ou des favoris au redémarrage.
- Une couleur grise ou presque noire choisie alors qu'une vraie couleur couvre la pochette.

## 7. Laissé au concepteur
Les tailles et espacements exacts, l'icône de chaque section, l'animation d'apparition des carrousels (sobre).

## Note de processus
Le relecteur de conception n'a pas été lancé pour ce lot. Les points ouverts étaient peu nombreux et ont tous été tranchés dans la conversation, et l'utilisateur a demandé d'avancer.
