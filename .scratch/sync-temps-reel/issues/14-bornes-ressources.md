# Bornes de ressources des contenus reçus

Type: research
Status: resolved
Blocked by:

## Question

Un participant authentifié peut envoyer un contenu qui épuise la mémoire ou le temps du récepteur, sans rien exécuter : zip à fort taux de compression, très grand nombre d'entrées, image aux dimensions énormes (décodée par `ImageIO` dans les chargeurs et `TextureManager`), OBJ de centaines de Mo, maison entière à l'arrivée. Le protocole ne borne qu'une trame, à 64 Mio ([ticket 03](03-protocole.md)), et [docs/research/sh3d-contenus.md](../../../docs/research/sh3d-contenus.md) §9 dit seulement « borner les tailles annoncées ». Quelles bornes poser (octets par contenu et par session, entrées, dimensions d'image lues dans l'en-tête avant décodage, temps de chargement) ? Où les vérifier sans décoder ? Quelles valeurs laissent passer le catalogue par défaut et des imports réalistes ? Que fait SH3D lui-même face à ces cas ?

## Answer

Voir [docs/research/bornes-ressources.md](../../../docs/research/bornes-ressources.md).

- **SH3D ne borne rien à la réception** (lu). Les chargeurs, `TextureManager`, `IconManager`, `PlanComponent` et `DefaultHomeInputStream` décodent sans limite. Seuls les assistants d'import lisent l'en-tête d'une image et *proposent* de la réduire.
- **Images** (mesuré) : un PNG de 819 Ko se décode en 16384² et fait tomber `TextureManager` en `OutOfMemoryError`, même avec 2 Go de tas. Lire l'en-tête coûte 0,3 ms, quelle que soit la taille annoncée.
- **Modèles** (mesuré) : un chargeur prend 4 à 22 fois la taille en octets sur le tas. Un `OutOfMemoryError` tue son fil : le contenu reste « en chargement » pour toujours, mais l'EDT continue. Les chargeurs ne sont pas interruptibles : aucune borne de temps.
- **Bornes retenues**, fixes et donc vérifiables aussi par l'émetteur :
  - par contenu : 64 Mio décompressés, 256 entrées, noms de 1 024 octets au plus ;
  - par image : 2²⁶ px, lus dans l'en-tête de chaque entrée ;
  - par session : 1 Gio et 4 096 contenus distincts.

  Le catalogue, 1 304 zips du site et les 11 maisons de la galerie passent tous. Pas de borne de taux de compression : on compte les octets réels.
- **Où vérifier** : à l'annonce, avant tout octet, en réservant le budget de session ; à la réception, un compteur par entrée (un dépassement viole le protocole) ; dans la passe par entrée des tickets 11 et 12, avant la `TemporaryURLContent`. Environ 50 lignes plus une table de tests, 0,2 s pour un contenu de 64 Mio.
- **Limite assumée** : un `OutOfMemoryError` transitoire reste possible sur un petit tas (OBJ très dense de 40 à 64 Mio avec 1 Gio ou moins, image de 40 à 67 Mpx avec 640 Mio). Ni Java 8 ni Windows 32 bits n'ont été exécutés, ni 3DS mesuré.
- **Brouillard** : exclusion d'un participant par l'hôte et garde de géométrie, ajoutés à la carte.

## Comments

- Modifié par [Sort d'un asset refusé](13-asset-refuse.md) : chez l'hôte, le budget de session est un compteur unique par maison partagée (contenus présents à l'ouverture au réseau, puis chaque contenu accepté), et non un compteur par invité.
