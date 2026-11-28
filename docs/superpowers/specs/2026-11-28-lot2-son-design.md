# Musique Pr — Lot 2 : 8D, son spatial, ReplayGain, bit-perfect USB

Document de conception, 2026-11-28. Fait suite au lot 1 (fondu enchaîné corrigé, menu ⋮, aléatoire intelligent, file d'attente façon Apple Music).

## 1. Intention

L'utilisateur veut un « son soigné ». L'égaliseur, le renfort des basses et le fondu existent déjà. Il manque :

1. **Le son 8D** pour la chanson en cours : le son tourne autour de la tête au casque. L'utilisateur l'a cherché dans l'écran de lecture, il doit donc s'y trouver.
2. **Le son spatial** (sensation d'espace, pas de rotation).
3. **La normalisation du volume (ReplayGain)** : tous les morceaux au même niveau perçu.
4. **Le bit-perfect vers un DAC USB** (Android 14+) : le fichier part tel quel vers le DAC, à sa fréquence et à sa profondeur, sans rééchantillonnage ni effet. L'option se trouve dans Réglages › Lecture. Si le téléphone ne le permet pas, la raison s'affiche sous l'option.

## 2. Décisions prises avec l'utilisateur

- **Le ReplayGain mesure lui-même les morceaux sans tag** (« oui mesure le volume »). Les tags existants sont lus en priorité. La mesure en masse ne tourne que quand le téléphone est en charge.
- **Le 8D et le son spatial sont faits par l'appli**, dans sa propre chaîne de traitement. Le Spatializer d'Android n'est pas utilisé.
- **Bouton 8D dans la barre de l'écran de lecture.** Un appui l'active ou le coupe, un appui long règle la vitesse. Les réglages complets sont dans la page Son.
- **Bit-perfect = tout le reste en pause** : égaliseur, tonalité, 8D, spatial, ReplayGain, fondu enchaîné, Mix automatique et fondu pause/lecture. La page Son et l'écran de lecture l'indiquent.
- **Accepté sans remarque** : un mode « Morceau » / « Album » pour le ReplayGain.

### Choix du concepteur, signalés à l'utilisateur
- **Le 8D est un réglage qui reste actif** (enregistré, il continue sur les morceaux suivants et après redémarrage), pas un effet limité à un seul morceau. « Pour la chanson en cours » voulait dire « réglable depuis l'écran de lecture ».
- **L'interrupteur général « Son activé » coupe aussi le 8D, le spatial et les deux parties du ReplayGain.** Il coupe tout le traitement de l'appli, comme aujourd'hui. Quand il est coupé, le bouton 8D et la section « Volume » sont grisés, avec la mention « Son de l'appli désactivé ».
- **La mesure en masse tourne aussi appli fermée** : une tâche `JobScheduler` de la plateforme, avec `setRequiresCharging(true)` (et réseau non requis). Elle reprend là où elle s'était arrêtée, d'une tâche à l'autre. Un récepteur `ACTION_POWER_CONNECTED` déclaré dans le manifeste ne marche plus depuis Android 8. Un récepteur à l'exécution ne couvrirait que les moments où l'appli est ouverte.

## 3. Approches envisagées

| Sujet | Retenue | Écartée, et pourquoi |
|---|---|---|
| 8D / spatial | Traitement maison dans `DspChain`, sur chaque lecteur (deck) | **Spatializer Android** : ne fait pas tourner le son, n'existe que sur certains appareils et casques, ne s'applique surtout qu'au multicanal. **Bibliothèque HRTF native** : poids et JNI pour un gain d'écoute faible au regard de l'usage « effet 8D ». |
| ReplayGain | Tags lus, sinon mesure EBU R128 en arrière-plan, mise en cache | **Tags seuls** : ne marcherait presque pas, car les téléchargements de l'appli n'ont pas de tag. **Mesure à la volée au début du morceau** : trop tard pour le début du morceau. |
| Bit-perfect | `AudioManager.setPreferredMixerAttributes` avec `MIXER_BEHAVIOR_BIT_PERFECT` (API 34) | **Pilote USB maison** (type UAPP) : énorme et hors périmètre. **Simple désactivation des effets** : le mixeur Android rééchantillonne quand même, ce ne serait pas du bit-perfect. |

## 4. Conception

### 4.1 Où s'insèrent les nouveaux traitements

Ordre de la chaîne dans `DspChain.process` :

préampli → **ReplayGain (part positive, voir 4.4)** → égaliseur 10 bandes → basses/aigus → **spatial ou 8D** → mono → balance → limiteur.

- Le 8D et le spatial travaillent en stéréo. Une source mono est d'abord dupliquée sur deux canaux. Pour une source à plus de 2 canaux, ils sont ignorés jusqu'au lot 5.
- Le limiteur reste le dernier maillon : il rattrape les crêtes dues au ReplayGain positif et à la réverbération.
- Activer, couper ou modifier un effet ne doit produire **aucun clic** : rampe d'environ 50 ms sur le mélange sec/traité et lissage des paramètres.

### 4.2 Son 8D

- **Rotation** : l'azimut θ(t) fait un tour complet en `periodSec` (réglage de 4 à 20 s, 8 s par défaut).
- **Mise en espace** : sur le signal mono (L+R)/2 mélangé à une part de la stéréo d'origine (réglage « Intensité » : 0 = stéréo d'origine, 1 = mono tournant) :
  - différence de niveau entre les oreilles (panoramique à puissance constante) ;
  - différence de temps : délai jusqu'à environ 0,6 ms sur l'oreille éloignée, en ligne à retard fractionnaire interpolée, sans saut ;
  - ombre de la tête : passe-bas du 1er ordre sur l'oreille éloignée, dont la coupure descend vers environ 3 kHz quand la source est à l'opposé ;
  - impression avant/arrière : léger creux vers 4–8 kHz quand la source est derrière.
- **Réverbération courte** (petite pièce, environ 0,4 s, mélange 10 à 20 %) pour sortir le son de la tête.
- **Continuité entre les decks** : pendant un fondu enchaîné, deux lecteurs jouent en même temps. L'angle est calculé à partir d'une horloge commune (`DspState`), pas du nombre d'échantillons de chaque lecteur. Les deux morceaux tournent donc ensemble, et le 8D ne repart pas de zéro au changement de morceau.
- **Exclusif avec le son spatial** : activer l'un coupe l'autre (choix du concepteur, pour éviter un son brouillé).

### 4.3 Son spatial

Trois niveaux, « Léger », « Moyen » et « Large », plus « Désactivé » :
- élargissement milieu/côtés (largeur de 1,15 à 1,5) ;
- croisement doux au casque (crossfeed), pour que la stéréo dure ne fatigue pas ;
- premières réflexions d'une pièce virtuelle, plus présentes à chaque niveau.

### 4.4 ReplayGain

**Sources du gain, par ordre de priorité :**
1. Tags du fichier :
   - `REPLAYGAIN_TRACK_GAIN` / `_ALBUM_GAIN` et `_PEAK`, dans les Vorbis comments (FLAC, OGG), en ID3 `TXXX` (MP3) et en freeform iTunes (M4A) ;
   - pour l'Opus, `R128_TRACK_GAIN` / `R128_ALBUM_GAIN`, à ramener à la référence ReplayGain 2.0.
2. Mesure de l'appli, en cache.
3. Sinon, pas de correction (0 dB).

**Référence :** −18 LUFS (ReplayGain 2.0).

**Réglages :**
- mode Désactivé / Morceau / Album. En mode Album, on utilise le gain d'album s'il existe. Sinon, le gain est calculé à partir des mesures des morceaux du même album (même nom d'album et même artiste d'album, moyenne en puissance). À défaut, on utilise le gain du morceau.
- préampli de −6 à +6 dB, 0 par défaut ;
- « Éviter la saturation » (activé par défaut) : le gain est plafonné pour que crête × gain ≤ 1.

**Mesure :**
- EBU R128 intégrée : pondération K, blocs de 400 ms, double seuil (absolu −70 LUFS, relatif −10 LU), plus la crête échantillon.
- Décodage avec `MediaExtractor` + `MediaCodec`, comme `AudioAnalyzer`.
- Les mesures sont stockées dans `loudness.json` (uri → LUFS, crête, version de l'algorithme), à côté des statistiques d'écoute. Une nouvelle version de l'algorithme invalide les anciennes mesures.
- **Mesure en masse** : seulement quand le téléphone est en charge. Elle porte sur la bibliothèque, un fichier à la fois, sur un fil de basse priorité. Elle s'arrête dès que le téléphone est débranché et reprend au branchement suivant. Les nouveaux fichiers de la bibliothèque y entrent.
- **Exception (confirmée par l'utilisateur)** : le **morceau suivant de la file**, s'il n'est pas mesuré, est mesuré tout de suite, même sur batterie (environ 1 s par morceau). Sinon, un morceau jamais mesuré sortirait sans normalisation.
- Le décompte « 1 240 / 2 065 morceaux mesurés » s'affiche dans la page Son.

**Application exacte à la frontière des morceaux :**
- La partie **négative** du gain (le cas le plus fréquent : la musique récente est plus forte que −18 LUFS) passe par le volume du lecteur (`player.volume`, multiplié par les gains de fondu existants). Le volume s'applique à la sortie, sans latence, et change sur l'événement de transition de morceau.
- La partie **positive** (morceaux plus faibles que la référence) ne peut pas passer par le volume, qui est limité à 1. Elle passe par un gain dans la chaîne, avant l'égaliseur, et le limiteur protège derrière. Ce gain doit changer au moment où le processeur reçoit les premiers échantillons du nouveau morceau, pas à l'événement de transition, car le processeur a jusqu'à 1,5 s d'avance. Le moyen de repérer cette frontière est laissé au concepteur. Exigence : à ±50 ms près, avec une rampe d'environ 30 ms.
- Pendant un fondu enchaîné, chaque deck garde le gain de son propre morceau.

### 4.5 Bit-perfect USB

**Disponibilité, dans cet ordre** (la première raison qui manque s'affiche sous l'option, en clair) :
1. Android 14 ou plus. Sinon : « Nécessite Android 14 ou plus (ce téléphone : Android X). »
2. Un DAC USB est branché (`AudioDeviceInfo.TYPE_USB_DEVICE` / `TYPE_USB_HEADSET`). Sinon : « Aucun DAC USB branché. »
3. `AudioManager.getSupportedMixerAttributes(device)` propose `MIXER_BEHAVIOR_BIT_PERFECT`. Sinon : « Ce téléphone ne propose pas le mode bit-perfect pour ce DAC. »

**Pendant la lecture :**
- Avant chaque morceau, choisir l'attribut de mixeur bit-perfect qui correspond exactement à la fréquence et à la profondeur du fichier, et l'appliquer avec `setPreferredMixerAttributes(attributs média, device, mixerAttributes)`.
- Si aucun ne correspond, le morceau est lu normalement. Le morceau en cours affiche alors : « Ce morceau (192 kHz / 24 bits) n'est pas accepté tel quel par le DAC ».
- La sortie d'ExoPlayer doit être au format exact du fichier : 16 bits → PCM 16 bits, 24 bits → PCM 24 bits (ou float 32 si le DAC annonce cette forme). Ni processeur actif (la chaîne passe en traversée stricte), ni changement de vitesse, ni volume ≠ 1. Le volume se règle sur le DAC ou avec les touches du téléphone, comme Android le gère dans ce mode.
- On restaure les attributs par défaut (`clearPreferredMixerAttributes`) quand l'option est coupée, quand le DAC est débranché ou quand l'appli s'arrête.
- Tout ce qui est listé en section 2 est désactivé et grisé, avec la mention « En pause : bit-perfect actif ». Le bouton 8D de la barre est grisé.

### 4.6 Interface

Les principes du skill apple-design et des skills d'animation s'appliquent, traduits en Compose :
- ressorts sans rebond (amortissement 1,0) pour les changements d'état ;
- retour haptique sur les bascules ;
- réaction au toucher dès l'appui.

**Écran de lecture :**
- Nouveau bouton **« 8D »** dans la barre en verre (Paroles · File · **8D** · Son · Playlist), allumé quand il est actif.
- Appui long : petite feuille avec un curseur « Vitesse de rotation » (4–20 s) et un curseur « Intensité ».
- Quand le 8D est actif, une **pastille « 8D »** discrète près du titre rappelle l'effet.

**Page Son, deux nouvelles sections :**
- **« Espace »** : 8D (interrupteur, vitesse, intensité) et son spatial (pastilles Désactivé / Léger / Moyen / Large).
- **« Volume »** : ReplayGain (Désactivé / Morceau / Album), préampli, « Éviter la saturation », état de la mesure.

**Réglages › Lecture :** « Bit-perfect (DAC USB) », avec la raison sous l'interrupteur quand l'option est indisponible.

**« Réinitialiser le son »** remet aussi à zéro le 8D, le spatial et le préampli ReplayGain.

### 4.7 Données et compatibilité

- **Ajouts à `DspSettings`** : `eightD: Boolean`, `eightDPeriodSec: Float = 8f`, `eightDDepth: Float = 0.8f`, `spatial: String = "OFF"`. Valeurs par défaut obligatoires, pour que les réglages déjà enregistrés se relisent (voir `SettingsCompatTest`). Mettre à jour `equals`/`hashCode`.
- **Ajouts à `AppSettings`** : `replayGainMode: String = "OFF"`, `replayGainPreampDb: Float = 0f`, `replayGainNoClip: Boolean = true`, `bitPerfect: Boolean = false`.
- **Nouveau fichier `loudness.json`.**

## 5. Objectifs, non-objectifs, anti-objectifs

**Objectifs :**
- 8D convaincant au casque ;
- volume égal d'un morceau à l'autre sur toute la bibliothèque ;
- bit-perfect réel sur un téléphone compatible, avec une raison claire sinon.

**Non-objectifs :**
- suivi des mouvements de la tête ;
- Dolby Atmos et Spatializer Android ;
- multicanal (lot 5) ;
- pastilles de format et infos audio (lot 3).

**Anti-objectifs** (échec même si « ça marche ») :
- un clic ou un saut de volume en activant un effet, ou à la frontière de deux morceaux ;
- le 8D qui repart de zéro ou se décale pendant un fondu ;
- de la saturation due au ReplayGain ;
- le retour d'une coupure dans le fondu enchaîné (lot 1) ;
- une batterie vidée par la mesure ;
- un bit-perfect annoncé alors que le son est rééchantillonné.

## 6. Contraintes

- Tout le traitement tourne sur le fil audio d'ExoPlayer (`DspAudioProcessor`), en temps réel. Aucune allocation par tampon. Budget raisonnable sur un téléphone milieu de gamme en 48 kHz stéréo.
- Les fonctions de calcul pures vont dans `core` et sont testées sur la JVM : panoramique 8D, ligne à retard, R128 (sinus de référence 997 Hz → valeur connue), calcul du gain avec plafonnement, choix de l'attribut bit-perfect.
- Ne pas toucher à la taille du tampon de sortie corrigée au lot 1 (`AudioBuffer`).

## 7. Laissé au concepteur

- Les coefficients exacts du 8D, de la réverbération et du spatial (à régler à l'oreille, dans les bornes ci-dessus).
- Le moyen de repérer la frontière des morceaux dans le processeur (exigence en 4.4).
- Le déclenchement de la mesure en charge : `ACTION_POWER_CONNECTED` / `DISCONNECTED`, sans nouvelle dépendance si possible.
- La façon dont ExoPlayer sort du PCM 24 bits en bit-perfect (réglages du sink).
