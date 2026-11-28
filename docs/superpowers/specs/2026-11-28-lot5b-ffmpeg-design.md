# Musique Pr — Lot 5b : WMA, APE, WavPack (et DFF) par FFmpeg sur mesure

Document de conception, 2026-11-28. L'utilisateur a choisi la **conversion à la première écoute**.

## Intention
Lire les derniers formats de la liste de l'utilisateur, que ni ExoPlayer ni le FFmpeg de Jellyfin ne savent lire : WMA (y compris WMA Pro et WMA Lossless), APE (Monkey's Audio), WavPack. On y ajoute le DSDIFF (.dff), qui vient sans effort supplémentaire.

## Décisions
- **Conversion à la première écoute.** Quand un tel fichier doit être lu, FFmpeg le décode en entier vers un **WAV sans perte** dans `cache/transcoded/`. Le lecteur lit ensuite ce WAV.
  - La première écoute coûte 1 à 3 s ; les suivantes sont immédiates.
  - Cache plafonné à **2 Go**, les fichiers les plus anciennement utilisés partant en premier.
- **WAV produit :**
  - même fréquence et mêmes canaux que l'original ;
  - entiers 16 bits si la source est en 16 bits, 24 bits si elle a 24 bits utiles ;
  - float 32 bits si la source est en float (WMA Pro, DSD).

  Rien n'est rééchantillonné.
- **FFmpeg sur mesure**, compilé dans Docker (conteneur Linux et NDK r27 Linux) pour arm64-v8a et armeabi-v7a, en bibliothèques statiques. Il ne contient que :
  - les démultiplexeurs `asf`, `ape`, `wv`, `iff` ;
  - les décodeurs `wmav1`, `wmav2`, `wmapro`, `wmalossless`, `ape`, `wavpack`, `dsd_msbf`, `dsd_msbf_planar`, `dsd_lsbf`, `dsd_lsbf_planar` ;
  - le protocole `file`.

  Pas de réseau, pas d'encodeur. Licence LGPL (configure sans `--enable-gpl`).
- **Lien avec le lecteur :** une `DataSource` (`TranscodingDataSource`) reconnaît ces extensions à l'ouverture, prépare le WAV en cache (sur le fil de chargement d'ExoPlayer, jamais sur le fil principal), puis lit le fichier du cache. Tout le reste de l'appli (fondus, 8D, normalisation, bit-perfect, avance rapide) voit un WAV ordinaire.
- **JNI :** une seule fonction native, `transcode(fd, outPath, cancelFlag)`. Elle ouvre l'entrée par `/proc/self/fd/<fd>` et écrit le WAV. Elle renvoie 0 ou un code d'erreur.

## Approches
| | Retenue | Écartée |
|---|---|---|
| Lecture | Conversion en WAV en cache, à la première écoute | Décodage en direct dans un extracteur (repositionnement de FFmpeg depuis ExoPlayer, complexe et risqué) |
| Compilation | Docker Linux et NDK Linux | MSYS2 sous Windows (make absent, chaîne fragile) |

## Erreurs
- Fichier illisible : la lecture du morceau échoue avec une erreur de source. Le morceau suivant enchaîne (comportement normal d'ExoPlayer).
- Disque plein : le WAV partiel est supprimé, puis même comportement.

## Non-objectifs
Décodage en direct, réencodage, DST (DSD compressé dans les DFF).

## Anti-objectifs
- Une conversion sur le fil principal (gel de l'appli).
- Un cache qui grossit sans limite.
- Un WAV tronqué gardé en cache comme s'il était bon : on écrit dans un fichier temporaire, puis on le renomme seulement en cas de succès.
