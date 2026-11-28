# Musique Pr — Lot 4 : widget, notification, Android Auto, pochettes animées, traduction des paroles

Document de conception, 2026-11-28. Approuvé dans la conversation (« Oui »).

## Intention
Pouvoir écouter et commander la musique partout : écran d'accueil du téléphone, notification, voiture. L'écoute gagne aussi en vie (pochettes animées) et en compréhension (paroles traduites).

## Décisions prises avec l'utilisateur
- **Widget** Jetpack Glance 4×2 : pochette, titre, artiste, ⏮ ⏯ ⏭ ♡. Mis à jour à chaque changement ; un appui ouvre le lecteur.
- **Notification** : bouton ♡ (favori) en plus de « Fermer ». L'icône suit l'état du favori.
- **Android Auto** : `PlaybackService` devient un `MediaLibraryService`. Racine parcourable : Favoris, Récents, Plus écoutés, Playlists, Albums, Artistes, Lecture aléatoire. Contrainte annoncée : pour un APK installé à la main, il faut activer « Sources inconnues » dans les paramètres développeur d'Android Auto.
- **Pochettes animées** : `cover.mp4` dans le dossier du morceau. Lecture en boucle, sans son, à la place de la pochette dans le lecteur, uniquement quand le lecteur est visible et la musique en lecture. Option « Pochettes animées » (activée par défaut).
- **Traduction des paroles** : ML Kit sur l'appareil (`translate` + `language-id`).
  - Bouton « Traduire » dans la vue des paroles ; traduction en petit sous chaque ligne.
  - Langue cible : celle du téléphone par défaut, modifiable.
  - Modèle (~30 Mo par langue) téléchargé une fois, puis hors ligne. Les paroles ne quittent pas le téléphone.

## Approches
| Sujet | Retenue | Écartée |
|---|---|---|
| Widget | Glance (Compose pour widgets, état par `GlanceAppWidget.update`) | RemoteViews à la main : plus de code, sans gain |
| Auto | `MediaLibraryService` de Media3, avec l'arbre construit par une fonction pure | Une appli Android Auto dédiée : impossible hors Play Store sans le même réglage |
| Animation | Second ExoPlayer muet sur un `TextureView` (`AndroidView`) | `media3-ui` PlayerView : dépendance de plus pour une simple surface |
| Traduction | ML Kit sur l'appareil | API en ligne : clé payante ou conditions d'usage enfreintes |

## Conception
- **Traduction** (`lyrics/LyricsTranslator.kt`) :
  - identification de la langue sur le texte entier ;
  - si la langue est la même que la cible : message « Paroles déjà en <langue> » ;
  - sinon, traduction ligne par ligne, en gardant le même nombre de lignes et les mêmes horodatages (fusion pure testée : `pairTranslations(lines, translated)`) ;
  - `LyricsView` reçoit une liste optionnelle de traductions et affiche chaque traduction sous sa ligne (taille 0,8×, couleur atténuée) ;
  - cache mémoire par (uri, langue).
- **Pochettes animées** :
  - `LibraryScanner` repère `cover.mp4` (ou `cover.webm`) comme il repère `cover.jpg` ;
  - nouveau champ `LibTrack.videoCoverUri: String? = null`, compatible avec le cache `library.json` ;
  - dans le lecteur : `AnimatedCover(uri, playing)` affiché par-dessus la pochette fixe, avec un fondu d'entrée quand la vidéo est prête ;
  - le lecteur vidéo est libéré quand on quitte l'écran ;
  - option `AppSettings.animatedCovers = true`.
- **Notification ♡** : `SessionCommand("fr.offlinetune.FAVORITE")` ; `onCustomCommand` bascule le favori ; la mise en page personnalisée est rafraîchie au changement de morceau ou de favori (icônes `ic_notif_fav` / `ic_notif_fav_on`).
- **Android Auto** :
  - `AutoTree` (pur) donne la racine et les enfants, avec des identifiants `root`, `fav`, `recent`, `most`, `playlists`, `pl:<uri>`, `albums`, `album:<clé>`, `artists`, `artist:<nom>`, `shuffle` et `track:<uri>` ;
  - les dossiers sont navigables et les morceaux jouables ;
  - `onAddMediaItems` / `onSetMediaItems` résolvent les identifiants en vrais `MediaItem` (uri, métadonnées, pochette) ; « Lecture aléatoire » lance l'aléatoire intelligent ;
  - le manifeste déclare `MediaLibraryService`, `MediaBrowserService` et `automotive_app_desc.xml`.
- **Widget** :
  - `NowPlayingWidget : GlanceAppWidget` + récepteur ;
  - l'état (titre, artiste, lecture, favori, pochette 256 px) est poussé par `PlaybackService` à chaque transition, changement de lecture ou changement de favori ;
  - les boutons passent par des `ActionCallback` qui commandent `App.player`.

## Non-objectifs
Android Automotive OS (voitures sans téléphone), pochettes animées en ligne, traduction en ligne.

## Anti-objectifs
- Un widget figé sur un ancien morceau.
- Une voiture qui affiche une liste vide.
- Une vidéo de pochette qui consomme la batterie écran éteint.
- Des traductions décalées d'une ligne.
- Le premier toucher avalé.
