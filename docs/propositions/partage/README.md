# Propositions de visuel cassette pour la carte de partage

Visuels candidats pour remplacer la cassette dessinée à la main dans `share/ShareCard.kt`
(image 1080×1350). À choisir par le propriétaire ; rien n'est branché dans le code.

- Endpoint : `POST https://api.pixellab.ai/v2/create-image-pixflux`
- Taille : **240×152** px, fond transparent (`no_background: true`). C'est le plus grand format paysage
  qui reste transparent (aire max 40 000 px, côtés multiples de 4) et le ratio est proche d'une vraie
  cassette (1,58).
- Style : `outline: "single color black outline"`, `shading: "basic shading"`, `detail: "medium detail"`, `view: "side"`.
- Palette Nothing (`color_image` : noir, `#282828`, blanc, `#D71921`) pour A uniquement ; palette libre pour B, C, D.
- Agrandir en plus proche voisin (facteur entier, ex. ×4 → 960×608) pour garder des pixels nets.

## Coordonnées de l'étiquette vierge

Plus grand rectangle opaque d'une couleur unie (tolérance ±10 par canal), calculé avec Pillow,
en pixels de l'image 240×152 :

| Fichier | Étiquette (x, y, w, h) | Couleur |
|---|---|---|
| `prop_a.png` | 15, 11, 210, 42 | `#FFFFFF` |
| `prop_a_alt.png` | 39, 25, 162, 27 | `#FFFFFF` |
| `prop_b.png` | 32, 20, 174, 29 | `#FEF4C6` |
| `prop_c.png` | 57, 21, 127, 26 | `#FBFAE7` |
| `prop_d.png` | — (aucune étiquette exploitable) | — |
| `prop_d_alt.png` | — (aucune étiquette exploitable) | — |

## Propositions et prompts

**A « classique »** — `prop_a.png` (2ᵉ génération, retenue) :
> front view of a retro audio cassette tape filling the frame, solid opaque white plastic body with a red stripe, large plain blank solid white rectangular label on the upper half, dark grey window in the center with two round white tape reels wound with brown magnetic tape, five black screws, trapezoid shape at the bottom

Proche de `pl_cover_2.png` (bande rouge), grande étiquette blanche unie. Défauts : les bobines sont des
engrenages noirs sans bande marron visible, les bords du boîtier sont rognés et les vis « flottent » aux coins.

`prop_a_alt.png` (1ʳᵉ génération) :
> front view of a retro audio cassette tape, white plastic body with red accents, large plain blank solid white label across the top, central window showing two round tape reels with brown magnetic tape visible, five screws, trapezoid at the bottom, clean flat

Silhouette de cassette plus fidèle, mais le centre du boîtier est **transparent** (trou) et le rouge est quasi absent.

**B « vintage »** — `prop_b.png` :
> front view of a vintage 1980s black audio cassette tape, plain blank cream beige label with orange and red horizontal stripes, central window with two round tape reels and brown tape, five screws, trapezoid at the bottom

Le rendu le plus réussi : étiquette crème unie en haut, bandes orange et bordeaux, bande marron visible.

**C « transparente »** — `prop_c.png` :
> front view of a transparent smoky grey plastic audio cassette tape, visible gears, two round tape reels and brown tape inside, plain blank white label on top, five screws

Plastique fumé gris-violet, bobines lisibles, étiquette crème claire unie.

**D « boîtier »** — `prop_d.png` (1ʳᵉ génération, retenue) :
> retro audio cassette tape standing in front of its open clear plastic case, blank plain white j-card insert visible in the case, cassette with two round reels and brown tape

La cassette est petite (~60×35 px utiles) devant un boîtier dont l'intérieur est transparent : **pas de
jaquette visible**, donc pas de zone d'étiquette. Le vide du boîtier pourrait accueillir la pochette.

`prop_d_alt.png` (2ᵉ génération) :
> large retro audio cassette tape filling the frame, lying in front of its open clear plastic case, the case shows a plain blank white paper j-card insert, cassette has two round reels and brown tape, side by side composition

Belle cassette translucide avec bobines détaillées, mais **sans boîtier ni étiquette** : hors sujet pour D.

Les deux régénérations autorisées ont été faites (A et D). Aucun appel en échec.

## Choix retenu

La proposition **B (vintage)** a été retenue : copiée en `app/src/main/res/drawable-nodpi/pl_share_cassette.png`
et utilisée par `share/ShareCard.kt` (agrandie ×4, titre écrit sur l'étiquette crème).
