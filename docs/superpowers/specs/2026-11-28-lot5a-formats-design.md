# Musique Pr — Lot 5a : formats audio, badge « Sans perte », playlists, paroles, tags

Document de conception, 2026-11-28. L'utilisateur a choisi de faire le lot 5 « en deux temps ». Ce document couvre le premier temps ; WMA, APE et WavPack, qui demandent un FFmpeg compilé sur mesure, viendront au lot 5b.

## Intention
L'appli doit lire la musique de l'utilisateur quel qu'en soit le format, montrer la qualité réelle (profondeur, fréquence, « sans perte »), échanger playlists et paroles avec d'autres lecteurs, et gérer les tags complets.

## Décisions
- **Formats lus, avec qui les lit :**
  - ExoPlayer sans ajout : MP3, AAC, M4A, M4B, OGG, Opus, AMR, FLAC, WAV, MKA ;
  - décodeur FFmpeg de Jellyfin (`org.jellyfin.media3:media3-ffmpeg-decoder:1.5.0+1`, en repli quand le téléphone n'a pas de décodeur) : ALAC, AC3, E-AC-3, DTS, TrueHD ;
  - lecteurs de fichiers écrits par nous (Kotlin) : AIFF (PCM) et DSF (DSD converti en PCM).
- **WMA, APE, WavPack (et DFF)** apparaissent dans la bibliothèque avec la mention « Format pas encore pris en charge ». Les toucher affiche un message au lieu de tenter la lecture.
- **Badge « Sans perte »** sur FLAC, ALAC, WAV et AIFF, en troisième pastille dans le lecteur. Le DSF montre « DSD64 » ou « DSD128 » à la place de la profondeur.
- **Playlists :** « Importer » une .m3u/.m3u8 choisie dans le téléphone. Elle est copiée dans le dossier de la musique, où les chemins sont résolus comme pour les autres playlists.
- **Paroles :** l'affichage en texte simple et l'enregistrement en .lrc existent déjà. On ajoute « Exporter en .lrc » quand les paroles d'un morceau sont intégrées au fichier.
- **Tags :** lecture et écriture de l'ISRC, du code-barres (UPC/EAN), du label et du copyright. Les trois écrivains existants les gèrent :
  - Vorbis : `ISRC`, `BARCODE`, `LABEL`, `COPYRIGHT` ;
  - ID3 : `TSRC`, `TXXX:BARCODE`, `TPUB`, `TCOP` ;
  - MP4 : `----:com.apple.iTunes:ISRC`, `BARCODE`, `LABEL`, et `cprt`.

## Approches
| Sujet | Retenue | Écartée |
|---|---|---|
| ALAC/AC3 | Décodeur FFmpeg précompilé de Jellyfin (aligné sur Media3 1.5) | Compiler FFmpeg nous-mêmes : réservé au lot 5b |
| AIFF/DSF | Extracteurs Media3 écrits en Kotlin, qui produisent du PCM | FFmpeg (5b), alors que ces formats sont simples à lire |
| DSD → PCM | Filtre FIR passe-bas par tables d'octets (méthode dsd2pcm), décimation vers 88,2 kHz (DSD64 ÷ 32, DSD128 ÷ 64), sortie en float | Simple moyenne des bits : trop de bruit haute fréquence replié |

## Conception
- **`Formats`** (pur, testé) : extension → lisible ou non, « sans perte » ou non, nom affiché. Le scanner accepte toutes les extensions connues ; l'interface consulte `Formats.playable`.
- **`AiffExtractor`** :
  - repère `FORM` + `AIFF`/`AIFC` (AIFC seulement en `NONE`/`sowt`) ;
  - lit `COMM` (canaux, nombre de trames, bits, fréquence en flottant étendu de 80 bits) et `SSND` ;
  - remet les échantillons en little-endian ; un `SeekMap` est déduit de la taille des trames.
- **`DsfExtractor`** :
  - lit les blocs `DSD `, `fmt ` et `data` ;
  - les données sont en blocs de 4096 octets par canal, entrelacés par bloc, bit de poids faible d'abord ;
  - un convertisseur par canal produit du PCM float à 88,2 kHz ; recherche par bloc.
- **Lecteur :** un `ExtractorsFactory` combine les extracteurs par défaut avec AIFF et DSF, via `DefaultMediaSourceFactory`. Le renderer FFmpeg est ajouté après le `GainRenderer`.
- **ReplayGain avec FFmpeg :** le traqueur de flux est alimenté au changement de flux (sans file d'attente). Le gain peut donc changer jusqu'à environ 1 s avant la fin du morceau précédent ; c'est limité aux fichiers décodés par FFmpeg.
- **Pastilles :** `AudioBadges` utilise aussi l'extension (AIFF, DSF, formats que `MediaExtractor` ne connaît pas) et ajoute « Sans perte ».

## Non-objectifs
WMA, APE, WavPack, DFF (lot 5b) ; sortie DSD native (DoP).

## Anti-objectifs
- Un format annoncé lisible qui plante à la lecture.
- Un AIFF lu en bruit blanc (boutisme).
- Un DSF avec du bruit audible ou un mauvais niveau.
- Des tags existants perdus à la réécriture.
