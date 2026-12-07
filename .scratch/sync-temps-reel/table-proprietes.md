# Table de propriétés (SH3D 7.6.1)

Asset du ticket [Granularité des opérations et groupes de propriétés](issues/05-granularite-operations.md). Elle pilote le codec, les créations, la comparaison au dernier état connu et l'empreinte ([ticket 03](issues/03-protocole.md)). Les faits viennent de [docs/research/sh3d-inventaire-modele.md](../../docs/research/sh3d-inventaire-modele.md) (§ cités entre parenthèses).

## Règles communes

- **Groupe** : une intention de l'utilisateur. Les alternatives exclusives de SH3D (couleur / texture / matériaux) vont dans un même groupe, de même que les propriétés qui forment un seul élément géométrique (un point, la position, la taille). Toute autre propriété forme un groupe à elle seule. Les propriétés d'un groupe sont appliquées dans l'ordre où elles sont écrites ici. Les groupes d'un même objet sont appliqués dans l'ordre des lignes de la table.
- **Accès** : par le setter public du même nom, sauf mention contraire. Les « fixés à la création » passent par le constructeur avec id (6.4+).
- **Détection** :
  - les événements ne font que marquer l'objet comme touché ;
  - toutes les 30 ms, chaque objet touché est comparé groupe par groupe à sa dernière copie connue, relue après application (normalisation des angles) ;
  - les propriétés du `Home` sont comparées à chaque envoi.
- **Application d'une salve** (une tâche de l'EDT) :
  1. les modifications locales pas encore envoyées partent d'abord ;
  2. on mémorise `selectedLevel` ;
  3. **créations** : on construit chaque objet avec son id et ses champs fixés à la création. Un groupe est construit avec ses enfants : enfants créés dans la salve, ou enfants existants retirés de leur conteneur. On l'ajoute ensuite au home (au niveau sélectionné, corrigé à l'étape 4), à l'index porté par l'opération, ramené dans les bornes ;
  4. **groupes de propriétés** : pour les objets créés comme pour les objets modifiés, objet par objet, les niveaux d'abord et chaque groupe de meubles avant ses enfants ;
  5. **suppressions**. La suppression d'un objet déjà absent ne fait rien. Aux étapes 4 et 5, si un changement de conteneur ou une suppression vide un groupe de meubles, le groupe est supprimé (SH3D refuse un groupe vide) ;
  6. on restaure `selectedLevel`. La copie connue des objets touchés pendant l'application (cascades de SH3D comprises) est remise à jour sans rien envoyer.
- **Références** : objets par id. Un id inconnu est appliqué comme `null` (jonction de mur, niveau imprimé). Pour un niveau ou un conteneur inconnu, l'opération est refusée. Les contenus sont désignés par SHA-1 ([ticket 06](issues/06-assets-en-session.md)), les motifs de mur par leur nom dans le catalogue local (motif inconnu : ignoré, comme `HomeXMLHandler`).
- **Valeurs** : les objets valeur (`HomeTexture`, `HomeMaterial`, `TextStyle`, `Baseboard`, `BackgroundImage`, `HomePrint`, `Sash`, `LightSource`, `Transformation`, `BoxBounds`) sont transmis en entier et remplacés, jamais modifiés en place (§14).
- **Propriétés personnalisées** (`setProperty`, `String` ou `Content`) : une clé = un groupe, sur tous les `HomeObject` et sur le `Home`. Pour le `Home`, les clés `com.eteks.sweethome3d.*`, `*.detachedView*` et celles du plugin sont exclues.
- **Ordre des collections** : il n'est porté qu'à la création, et par le groupe « conteneur » des meubles. L'empreinte n'en tient pas compte.

## Home (pas d'id ; un seul par session)

| Groupe | Propriétés | Remarque |
|---|---|---|
| plan de base | `basePlanLocked` | document ; les contrôleurs le basculent aussi |
| image de fond | `backgroundImage` | |
| impression | `print` | `printedLevels` par id ; réécrit sans événement par `deleteLevel`, ce que la comparaison détecte |
| caméras mémorisées | `storedCameras` | liste transmise en entière ; chaque `Camera` avec id, nom, x, y, z, yaw, pitch, fieldOfView, time, lens, renderer |

Non synchronisés :
- `wallHeight` (`final`, vient du `WELCOME` : la fenêtre de l'invité est créée avec, ticket 09 ; comprise dans l'empreinte) ;
- `name`, `modified`, `recovered`, `repaired`, `version`, `visualProperties`, `furnitureAdditionalProperties` (propres à chaque fenêtre ou fichier) ;
- `camera`, `topCamera`, `observerCamera`, `selectedLevel`, `allLevelsSelection`, la sélection, le tri et les colonnes du tableau de meubles (état de vue).

## HomeEnvironment (id fixe)

| Groupe | Propriétés |
|---|---|
| sol | `groundColor`, `groundTexture` |
| image de fond au sol | `backgroundImageVisibleOnGround3D` |
| ciel | `skyColor`, `skyTexture` |
| lumière | `lightColor` |
| lumière des plafonds | `ceilingLightColor` (setter `setCeillingLightColor`) |
| transparence des murs | `wallsAlpha` |
| mode de dessin | `drawingMode` |
| subdivision sous lumière | `subpartSizeUnderLight` |
| élévation du visiteur | `observerCameraElevationAdjusted` |
| chemin vidéo | `videoCameraPath` (liste de `Camera`, comme `storedCameras`) |

Non synchronisés (vue) : `allLevelsVisible`, `photo*`, `video*` sauf le chemin.

## Compass (id fixe)

| Groupe | Propriétés |
|---|---|
| position | `x`, `y` |
| diamètre | `diameter` |
| visible | `visible` |
| nord | `northDirection` |
| géolocalisation | `latitude`, `longitude`, `timeZone` |

## Level

Créé avec : `id`, `name`, `elevation`, `floorThickness`, `height`.

| Groupe | Propriétés | Remarque |
|---|---|---|
| nom | `name` | |
| élévation | `elevation` | retrie les niveaux sans événement |
| rang | `elevationIndex` | idem |
| épaisseur du sol | `floorThickness` | |
| hauteur | `height` | |
| image de fond | `backgroundImage` | |
| affichable | `viewable` | document |

Non synchronisés : `visible` (vue dérivée), l'ordre de `Home.levels` (dérivé).

## Wall

Créé avec : `id`, les deux points, `thickness`, `height`.

| Groupe | Propriétés |
|---|---|
| début | `xStart`, `yStart`, `wallAtStart` |
| fin | `xEnd`, `yEnd`, `wallAtEnd` |
| arc | `arcExtent` |
| épaisseur | `thickness` |
| hauteur | `height`, `heightAtEnd` |
| côté gauche | `leftSideColor`, `leftSideTexture` |
| brillance gauche | `leftSideShininess` |
| plinthe gauche | `leftSideBaseboard` |
| côté droit | `rightSideColor`, `rightSideTexture` |
| brillance droite | `rightSideShininess` |
| plinthe droite | `rightSideBaseboard` |
| motif | `pattern` (par nom) |
| dessus | `topColor` |
| niveau | `level` |

`symmetric` n'a pas de setter ; il est ignoré.

## Room

Créé avec : `id`, `points`. Index de création porté (ordre de superposition).

| Groupe | Propriétés |
|---|---|
| points | `points` |
| nom | `name` |
| position du nom | `nameXOffset`, `nameYOffset` |
| style du nom | `nameStyle` |
| angle du nom | `nameAngle` |
| aire visible | `areaVisible` |
| position de l'aire | `areaXOffset`, `areaYOffset` |
| style de l'aire | `areaStyle` |
| angle de l'aire | `areaAngle` |
| sol visible | `floorVisible` |
| sol | `floorColor`, `floorTexture` |
| brillance du sol | `floorShininess` |
| plafond visible | `ceilingVisible` |
| plafond | `ceilingColor`, `ceilingTexture` |
| brillance du plafond | `ceilingShininess` |
| plafond plat | `ceilingFlat` |
| niveau | `level` |

## Polyline

Créé avec : `id`, `points`. Index de création porté.

| Groupe | Propriétés | Remarque |
|---|---|---|
| points | `points` | |
| épaisseur | `thickness` | |
| extrémités | `capStyle` | |
| jointures | `joinStyle` | |
| flèche de début | `startArrowStyle` | |
| flèche de fin | `endArrowStyle` | |
| tirets | `dashStyle`, puis `dashPattern` si `CUSTOMIZED` | |
| décalage des tirets | `dashOffset` | |
| fermée | `closedPath` | |
| couleur | `color` | |
| 3D | `visibleIn3D`, puis `elevation` | `setElevation` est ignoré tant que la polyligne n'est pas visible en 3D |
| niveau | `level` | |

## DimensionLine

Créé avec : `id`, les deux points et leurs élévations, `offset`.

| Groupe | Propriétés |
|---|---|
| début | `xStart`, `yStart`, `elevationStart` |
| fin | `xEnd`, `yEnd`, `elevationEnd` |
| décalage | `offset` |
| marques | `endMarkSize` |
| inclinaison | `pitch` |
| style | `lengthStyle` |
| couleur | `color` |
| visible en 3D | `visibleIn3D` |
| niveau | `level` |

## Label

Créé avec : `id`, `text`, `x`, `y`.

| Groupe | Propriétés |
|---|---|
| texte | `text` |
| position | `x`, `y` |
| élévation | `elevation` |
| style | `style` |
| couleur | `color` |
| contour | `outlineColor` |
| angle | `angle` |
| inclinaison | `pitch` (`null` = invisible en 3D) |
| niveau | `level` |

## HomePieceOfFurniture (et sous-classes)

Créé avec : `id`, classe (meuble, porte/fenêtre, lumière, étagère), `doorOrWindow`, `resizable`, `deformable`, `texturable`, `horizontallyRotatable`, `dropOnTopElevation`, `modelCenteredAtOrigin`, `modelSize`. Le constructeur reçoit un `PieceOfFurniture` (`DoorOrWindow`, `Light`, `ShelfUnit`) écrit par le plugin, qui porte ces valeurs. Les groupes ci-dessous sont appliqués ensuite.

| Groupe | Propriétés | Remarque |
|---|---|---|
| conteneur | parent (home ou id de groupe), index | voir « Application d'une salve » |
| niveau | `level` | |
| catalogue | `catalogId` | |
| nom | `name` | |
| nom visible | `nameVisible` | |
| position du nom | `nameXOffset`, `nameYOffset` | |
| style du nom | `nameStyle` | |
| angle du nom | `nameAngle` | |
| description | `description` | |
| information | `information` | |
| auteur | `creator` | |
| licence | `license` | |
| icône | `icon` | |
| icône en plan | `planIcon` | |
| modèle | `model`, `modelRotation` | |
| options du modèle | `modelFlags` | |
| taille | `width`, `depth`, `height` | `resizable` |
| miroir | `modelMirrored` | `resizable` |
| inclinaison | `pitch`, `roll` | `horizontallyRotatable` |
| position | `x`, `y`, `angle` | |
| élévation | `elevation` | |
| taille en plan | `widthInPlan`, `depthInPlan`, `heightInPlan` | après taille, modèle, miroir et inclinaison : la valeur de l'émetteur écrase le calcul local |
| apparence | `color`, `texture`, `modelMaterials` | `texturable` ; alternatives exclusives |
| brillance | `shininess` | `texturable` |
| déformations | `modelTransformations` | émet `MODEL_MATERIALS` (bug SH3D), sans effet ici |
| découpe d'escalier | `staircaseCutOutShape` | |
| visible | `visible` | |
| déplaçable | `movable` | |
| prix | `price` | |
| TVA | `valueAddedTaxPercentage` | |
| devise | `currency` | |

### HomeDoorOrWindow, en plus

| Groupe | Propriétés | Remarque |
|---|---|---|
| insertion dans le mur | `wallThickness`, `wallDistance`, `wallWidth`, `wallLeft`, `wallHeight`, `wallTop` | |
| battants | `sashes` | |
| forme de découpe | `cutOutShape` | |
| découpe des deux côtés | `wallCutOutOnBothSides` | |
| largeur/profondeur déformables | `widthDepthDeformable` | |
| liée au mur | `boundToWall` | **toujours en dernier** : `setX/Y/Angle/Depth` la remettent à `false` sans événement |

### HomeLight, en plus

| Groupe | Propriétés |
|---|---|
| puissance | `power` |
| sources | `lightSources` |
| matériaux émetteurs | `lightSourceMaterialNames` |

### HomeShelfUnit, en plus

| Groupe | Propriétés |
|---|---|
| étagères | `shelfElevations`, `shelfBoxes` |

### HomeFurnitureGroup

Créé avec : `id`, ses enfants, `angle`, `modelMirrored`, `name` (constructeur 6.4). Ses groupes sont appliqués **avant ceux de ses enfants**, dont les valeurs absolues écrasent ensuite ce que le groupe a propagé.

Groupes synchronisés : conteneur, niveau, catalogue, nom et ses réglages (visible, position, style, angle), description, information, auteur, licence, `angle` (groupe à part, sans x ni y), miroir, visible, déplaçable, prix (SH3D le refuse si un enfant a un prix, donc il ne change que lorsque c'est permis), TVA, devise.

Non synchronisés (dérivés des enfants ou relayés à eux) : `x`, `y`, `elevation`, `width`, `depth`, `height`, `*InPlan`, `pitch`, `roll`, `color`, `texture`, `modelMaterials`, `shininess`, `modelTransformations`, ainsi que `resizable`, `deformable`, `texturable`, `doorOrWindow`, `dropOnTopElevation`. Les icônes, le modèle et la découpe d'escalier lèvent une exception sur un groupe.

À couvrir par des tests d'aller-retour : rotation, redimensionnement, miroir, groupes imbriqués, regroupement et dégroupement concurrents d'un déplacement d'enfant.
