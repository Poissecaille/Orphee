# Orphée

Lecteur de musique Android au style **pixel art**, optimisé pour le Nothing Phone.

## Fonctionnalités (v0.1)

- **Bibliothèque** : titres, albums, artistes, styles, dossiers, playlists (dont Favoris), recherche (insensible aux accents).
- **Dossiers configurables** : `Music/` par défaut, ajout de dossiers via le sélecteur système, option « toute la mémoire », durée minimale, rescan.
- **Lecture** (Media3/ExoPlayer) : lecture en arrière-plan, notification, écran de verrouillage, casque/Bluetooth, gapless, reprise de la file et de la position.
- **Sauts** : −30/−10/−5/+5/+10/+30 s (jeux de durées configurables), double-tap gauche/droite sur le visualiseur, glisser la pochette pour changer de titre.
- **File d'attente** : lire ensuite, ajouter, réordonner, retirer ; aléatoire, répéter tout / un.
- **Visualiseur « barres 8-bit »** : FFT calculée directement sur le flux audio décodé (aucune permission micro), chapeaux de crête avec gravité, flash sur les basses, reflet, scanlines CRT, synchro réglable.
- **Égaliseur** : préréglages (Plat, Bass boost, Rock, Pop, Jazz, Classique, Électro, Hip-hop, Voix, Acoustique, Chiptune), réglage manuel par bande, renfort des basses.
- **Thèmes** : Nothing (noir/blanc/rouge), Game Boy, NES, PICO-8. Pochettes pixelisées, ou recolorées dans la palette du thème.
- **Téléchargement YouTube** (yt-dlp + ffmpeg via youtubedl-android) : recherche, lien vidéo ou playlist, partage depuis l'app YouTube, conversion MP3, tags + pochette, classement Artiste/Album (ou Style/Artiste/Album), dossier cible configurable, égalisation du volume (loudnorm, -14 LUFS par défaut).
- **Glyph Interface** (expérimental, Phone (4a) Pro : matrice 13×13) : les LED Glyph réagissent à la musique (mini-égaliseur sur Glyph Matrix, jauge d'intensité sur les Glyph classiques).

## Installer sur le téléphone

1. Onglet **Actions** du dépôt GitHub → dernier build « Build APK » → artefact `orphee-apk`.
2. Dézipper et installer `orphee-release.apk` sur le téléphone (autoriser l'installation d'apps inconnues).
   Les APK sont signés avec la même clé (`debug-shared.keystore`, non secrète), donc chaque nouvelle version s'installe par-dessus la précédente.

## Glyph

Le SDK Glyph de Nothing n'est pas publié sur Maven : la CI le télécharge depuis les dépôts GitHub
`Nothing-Developer-Programme` et l'app l'appelle par réflexion (l'app fonctionne normalement sans lui).
Tant que l'app n'a pas de clé officielle Nothing, il faut activer le mode debug Glyph (valable 48 h) :

```
adb shell settings put global nt_glyph_interface_debug_enable 1
```

## Technique

Kotlin, Jetpack Compose, Media3 (ExoPlayer + MediaSessionService), DataStore. minSdk 33 (Android 13+), targetSdk 35.
Les icônes d'interface sont dessinées en pixel art dans le code (`ui/components/PixelIcons.kt`) ; l'icône de l'app (cassette), les pochettes par défaut, la mascotte, le décor et les illustrations d'états vides sont générés avec PixelLab (`docs/pixellab-assets.md`).
Polices : Silkscreen et VT323 (SIL Open Font License, voir `licenses/`).
