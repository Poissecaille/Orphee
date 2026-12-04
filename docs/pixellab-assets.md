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
| `pl_stage_bg.png` (supprimé) | 192×108 | opaque | create-image-pixflux | décor de scène, retiré de l'app |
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

## Univers « cassette audio » (2026-11-30, 2ᵉ lot)

Abandon des références à Orphée (lyre, personnage grec) au profit d'un univers cassette inspiré de
`pl_cover_2.png`. Mêmes paramètres communs (pixflux, palette Nothing via `color_image`, contour noir).

| Fichier | Taille | Fond | Endpoint | Prompt |
|---|---|---|---|---|
| `pl_cover_5.png` (remplace la lyre) | 64×64 | opaque | create-image-pixflux | album cover, retro headphones on dark background, white and red, minimalist |
| `pl_mascot_k7_1.png` … `_4.png` (supprimés, remplacés par k7v2) | 48×48 | transparent | create-image-pixflux puis animate-with-text-v3 (`frame_count: 4`) | base : cute white and red retro audio cassette tape character with small black arms and legs, the two tape reels are its eyes, standing, front view — animation : dancing happily, bouncing and waving its arms |
| `pl_mascot_walkman_1.png` … `_4.png` | 48×48 | transparent | create-image-pixflux puis animate-with-text-v3 (`frame_count: 4`) | base : cute retro portable cassette player walkman character with red headphones on top, small arms and legs, white and red, front view — animation : swaying side to side to the rhythm, headphones bobbing |
| `pl_mascot_boombox_1.png` … `_4.png` | 48×48 | transparent | create-image-pixflux puis animate-with-text-v3 (`frame_count: 4`) | base : cute small retro boombox ghettoblaster character with two round speakers, white and red with black, small legs, front view — animation : idle, speakers pulsing to the beat, slight bounce |

Notes :
- Comme pour le premier lot, l'animation renvoie 5 images ; les images 0 à 3 sont conservées.
- Les anciens `pl_mascot_1.png` … `pl_mascot_4.png` (Orphée) sont **conservés** : ils sont encore
  référencés par `PixelLabArt.kt`, et les supprimer casserait la compilation. On pourra les retirer
  une fois le code Kotlin passé sur l'un des nouveaux candidats.
- L'icône d'app `pl_app_icon.png` (lyre) n'a pas été modifiée dans ce lot.
- Aucun échec d'appel. 7 générations consommées (1263/2000 restantes).

### Intégration (2026-11-30)

- Mascotte par défaut : **Walkman** (la plus expressive) ; K7 et Boombox sont sélectionnables dans
  Réglages → Thème → Mascotte.
- Supprimés : `pl_mascot_1.png` … `pl_mascot_4.png` (Orphée) et `pl_app_icon.png` (lyre).
- Icône d'app : générée à partir de `pl_cover_2.png` (cassette) dans `mipmap-*/ic_launcher_fg.png`.

## Mascottes, 3ᵉ lot (2026-12-04)

Mêmes paramètres : `create-image-pixflux` 48×48, `no_background: true`, palette Nothing via `color_image`,
puis `animate-with-text-v3` (`frame_count: 4`), images 0 à 3 conservées. Planche de comparaison :
`docs/propositions/mascottes/planche.png` (×4 en plus proche voisin, fond gris #585858).

| Fichier | Taille | Fond | Endpoint | Prompt (base — animation) |
|---|---|---|---|---|
| `pl_mascot_k7v2_1.png` … `_4.png` | 48×48 | transparent | pixflux + animate-with-text-v3 | cute audio cassette tape character, front view, perfectly symmetrical, solid filled white and red rectangular body with no holes or cutouts on the sides, the two round tape reels are its eyes, small black arms and legs — dancing happily, bouncing and waving its arms, keep the body shape identical, no holes |
| `pl_mascot_vinyl_1.png` … `_4.png` | 48×48 | transparent | pixflux + animate-with-text-v3 | cute black vinyl record character, front view, red center label with a happy face on the label, small black arms and legs — swaying side to side and turning slightly, dancing, keep the body shape identical, no holes |
| `pl_mascot_headphones_1.png` … `_4.png` | 48×48 | transparent | pixflux + animate-with-text-v3 | cute retro headphones character, front view, white headband and red ear cups, small face on the headband, small black legs — bouncing to the rhythm, red ear cups bobbing up and down |
| `pl_mascot_mic_1.png` … `_4.png` (supprimés à la demande du propriétaire) | 48×48 | transparent | pixflux + animate-with-text-v3 | cute retro 1950s chrome microphone character singing, front view, white and grey chrome grille head with a face and open mouth, red band, small black arms — singing, swaying and moving its little arms |
| `pl_mascot_note_1.png` … `_4.png` (supprimés à la demande du propriétaire) | 48×48 | transparent | pixflux + animate-with-text-v3 | cute white eighth note music symbol character, a round white note head with a happy face and red cheeks, a tall straight white stem going up with a single curved flag at the top, small black legs, front view — hopping up and down happily, keep the body shape identical, no holes |

Contrôle Pillow de chaque animation : trous intérieurs (zones transparentes enfermées), composantes
opaques isolées et IoU des silhouettes entre images successives.

- **k7v2** : 1ʳᵉ génération retenue. Silhouette stable (IoU 0,95–0,98), aucun trou ni pixel isolé.
  Défaut : les bras et les jambes demandés n'apparaissent pas. La 2ᵉ génération (prompt insistant sur les
  membres) a des membres mais un boîtier noir et un vide fermé entre les jambes et l'ombre qui apparaît puis
  disparaît. Elle n'est conservée que dans `docs/propositions/mascottes/k7v2_alt_*.png`.
- **vinyl** : régénéré, car la 1ʳᵉ version avait de petits trous (1 à 2 px) dans les sillons sur la seule
  image 0. La version retenue n'a aucun trou (IoU 0,90–0,95).
- **headphones** : 1ʳᵉ génération, stable (IoU 0,91–0,97), aucun défaut.
- **mic** : 1ʳᵉ génération, sans trou. L'IoU plus bas (≈0,8) vient des bras qui bougent. Le rendu chromé
  n'est pas obtenu : le corps est noir et gris foncé.
- **note** : régénéré, car la 1ʳᵉ version ressemblait à un fantôme et pas à une croche. La version retenue
  est une vraie croche, avec deux défauts : l'ombre au sol se détache du corps quand la note saute
  (images 3 et 4) et un trou de 8 px apparaît entre la hampe et le crochet sur l'image 1.
- **Lisibilité** : vinyl et mic sont surtout noirs et `#282828`. Sur un fond noir ou `#282828`, ils sont
  presque invisibles : il leur faudra un fond plus clair ou un halo.

## Micro refait (2026-12-04, 4ᵉ lot)

Remplace `pl_mascot_mic_1.png` … `_4.png` du 3ᵉ lot (trop sombre, visage raté). La ligne « mic » du
tableau précédent et sa remarque de lisibilité ne s'appliquent plus.

| Fichier | Taille | Fond | Endpoint | Prompt (base — animation) |
|---|---|---|---|---|
| `pl_mascot_mic_1.png` … `_4.png` (supprimés à la demande du propriétaire) | 48×48 | transparent | create-image-pixflux (**sans** `color_image`) + animate-with-text-v3 (`frame_count: 4`) | cute retro 1950s chrome microphone character, shiny light silver and white metal grille head, big friendly expressive face with large round eyes and a smiling open mouth on the grille, small red accents, small arms, front view, bright and light colored — singing happily, swaying gently, keep the body shape identical, no holes |

- 3 essais de base avec le même prompt. L'essai 1 est retenu : c'est le plus clair (luminance moyenne 133,
  contre 111 et 118) et son visage est le plus lisible (deux grands yeux, bouche ouverte rouge). Les essais
  non retenus sont dans `docs/propositions/mascottes/mic_essai_2.png` et `mic_essai_3.png`.
- Stabilité : IoU 0,95–0,98 entre images. En revanche, les perforations de la grille latérale sortent en
  pixels **transparents** (trous de 1 à 3 px) dont le nombre varie d'une image à l'autre. Le défaut est
  déjà présent dans l'image de base. Une 2ᵉ animation a donné le même résultat.
- Correction locale avec Pillow sur la 1ʳᵉ animation : chaque zone transparente enfermée de 4 px au plus
  est remplie avec la couleur voisine la plus fréquente (13, 5, 13 et 2 px selon l'image). Résultat : aucun
  trou, IoU 0,97–0,99.
- Les petits bras demandés sont à peine visibles (le support du micro en tient lieu). Les touches rouges se
  limitent à la bouche.
- Planche : `docs/propositions/mascottes/micro.png` (×4, fond `#202020`). Le micro est bien lisible sur fond noir.

## Cassette rétro vintage k7v3 (2026-12-04, 5ᵉ lot)

Nouvelle cassette dans le style de `docs/propositions/partage/prop_b.png` (boîtier anthracite, étiquette
crème à bandes orange et rouge). Les fichiers `pl_mascot_k7v2_*` ne sont pas modifiés.

| Fichier | Taille | Fond | Endpoint | Prompt (base — animation) |
|---|---|---|---|---|
| `pl_mascot_k7v3_1.png` … `_4.png` | 48×48 | transparent | create-image-pixflux (sans `color_image`, sans init) + animate-with-text-v3 (`frame_count: 4`) | cute chibi cassette tape character mascot standing on two short black legs with two small black arms raised, front view, symmetrical, dark charcoal plastic body, cream label with orange and red 80s stripes, the two light round tape reels are its big eyes, small smiling mouth under the reels, high contrast — dancing happily, bouncing, waving its small arms, keep the body shape identical, no holes |

**Essais de base** (dans `docs/propositions/mascottes/k7v3_essai_*.png`) :

- **1 à 3** : prompt « mascot » détaillé.
  - 1 : `init_image` = `prop_b.png` réduit à 44×28, force 300.
  - 2 : même `init_image`, force 150.
  - 3 : sans init.

  Les trois donnent une simple cassette, sans visage ni membres : l'init domine.
- **4** : init construit à la main (prop_b réduit, bras et jambes noirs dessinés, liseré clair). Donne des
  membres, mais pas de bouche, et les jambes sont détachées.
- **5** : prompt « chibi », sans init. Symétrique avec deux bras, mais sans bouche.
- **6, retenu** : même prompt que 5. Les bobines font les yeux, il a un sourire, des jambes et un rendu
  anthracite et crème fidèle à prop_b. En revanche, un seul bras est visible : il n'est donc pas tout à fait
  symétrique.

Six essais au lieu de trois : aucun des trois premiers n'avait de visage ni de membres.

**Animation et contrôle Pillow :**

1. **1ʳᵉ animation** : le vide fermé entre les jambes et l'ombre au sol faisait un trou de 35 à 43 px.
   Sur l'image 2, l'ombre se détachait du corps (90 px isolés).
2. **Correction de la base** : j'ai retiré l'ombre au sol de l'image de base (couleurs grises des lignes
   37 et suivantes), puis comblé 5 px dans les chaussures.
3. **2ᵉ animation** : un seul trou de 5 px, dans une chaussure sur l'image 0, comblé avec la couleur
   voisine (seuil porté à 5 px). Résultat : aucun trou, aucun pixel isolé, IoU 0,87–0,95.
4. **Liseré** : j'ai ajouté un liseré clair de 1 px (`#8C8E9B`) autour de la silhouette pour la
   lisibilité sur fond noir. Il reste discret sur fond clair.

**Défauts restants :**

- La bouche change de forme d'une image à l'autre (à peine visible sur l'image 4).
- Le bras droit n'apparaît que par moments.

Planche : `docs/propositions/mascottes/k7v3.png` (×4, moitié gauche sur fond `#202020`, moitié droite sur
fond `#F4F1EA`).
