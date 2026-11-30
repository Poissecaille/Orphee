# Assets PixelLab

Assets pixel art générés avec l'API PixelLab v2 (`https://api.pixellab.ai/v2`) le 2026-11-30.
Tous les fichiers se trouvent dans `app/src/main/res/drawable-nodpi/`.

## Paramètres communs

- Endpoint image : `POST /v2/create-image-pixflux`
- `outline: "single color black outline"`, `shading: "basic shading"`, `detail: "medium detail"`
- `color_image` : palette de 4 couleurs façon Nothing (noir `#000000`, gris `#282828`,
  blanc `#FFFFFF`, rouge `#D71921`), sauf pour la mascotte
- `no_background: true` pour les assets transparents

## Liste des assets

| Fichier | Taille | Fond | Endpoint | Prompt |
|---|---|---|---|---|
| `pl_app_icon.png` | 64×64 | transparent | create-image-pixflux | icon of a U-shaped ancient greek lyre with two curved horns and vertical strings, red #D71921 frame with white strings, standing on a row of small white equalizer bars, bold, centered, fills the frame |
| `pl_cover_1.png` | 64×64 | opaque | create-image-pixflux | album cover, black vinyl record with red label on dark background, minimalist |
| `pl_cover_2.png` | 64×64 | opaque | create-image-pixflux | album cover, retro audio cassette tape on dark background, white and red, minimalist |
| `pl_cover_3.png` | 64×64 | opaque | create-image-pixflux | album cover, white and red sound wave line across dark background, minimalist |
| `pl_cover_4.png` | 64×64 | opaque | create-image-pixflux | album cover, big white music note with red accent on dark background, minimalist |
| `pl_cover_5.png` | 64×64 | opaque | create-image-pixflux | album cover, large white U-shaped ancient greek lyre with curved arms and vertical strings, centered on black background, red accents, minimalist |
| `pl_cover_6.png` | 64×64 | opaque | create-image-pixflux | album cover, loudspeaker with sound waves on dark background, white and red, minimalist |
| `pl_mascot_1.png` … `pl_mascot_4.png` | 48×48 | transparent | create-image-pixflux (image de base) puis `POST /v2/animate-with-text-v3` (tâche asynchrone suivie via `GET /v2/background-jobs/{id}`) | base : small chibi greek musician Orpheus in white toga with red sash playing a golden lyre, side view, standing, cute — animation : idle, gently strumming the lyre and swaying (`frame_count: 4`) |
| `pl_stage_bg.png` | 192×108 | opaque | create-image-pixflux | wide pixel art scene: starry night sky full of white stars and a moon, below it a concert stage with red spotlights beams and silhouettes of speakers, dark grey ground |
| `pl_empty_folder.png` | 32×32 | transparent | create-image-pixflux | empty open folder icon, white with red accent, simple |
| `pl_empty_search.png` | 32×32 | transparent | create-image-pixflux | magnifying glass icon with small red x, white, simple |
| `pl_empty_download.png` | 32×32 | transparent | create-image-pixflux | download arrow pointing down into tray icon, white with red arrow, simple |

## Notes

- L'animation renvoie 5 images (l'image de base + 4 générées, `keep_first_frame` par défaut) ;
  les images 0 à 3 sont conservées pour une boucle idle de 4 images.
- Première tentative rejetée puis régénérée : `pl_app_icon` (lyre illisible),
  `pl_cover_5` (lyre ressemblant à un caducée), `pl_stage_bg` (scène presque entièrement noire).
  Dans la version retenue de l'icône, la lyre est posée sur un socle rouge et gris plutôt que sur
  des barres d'égaliseur bien distinctes.
- L'API v2 ne propose pas de notion de « projet » : aucun projet « Orphee » n'a été créé.
  Les images pixflux ne sont pas stockées côté PixelLab.
- Aucun appel n'a échoué (pas d'erreur 401/403/quota). 17 générations consommées
  (1270/2000 restantes sur le forfait après génération).
- Vérification Pillow : dimensions conformes ; canal alpha avec pixels transparents pour l'icône,
  la mascotte et les icônes d'état ; alpha entièrement opaque pour les pochettes et le décor.
