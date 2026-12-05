# Sweet Home 3D 7.6.1 : inventaire du modèle à synchroniser

Recherche du 2026-12-05 (ticket `04-inventaire-modele`). Complète `sh3d-plugin-api.md`, sans en répéter les faits. Sources : archive officielle `SweetHome3D-7.6.1-src`. Les chemins sont relatifs à `src/com/eteks/sweethome3d/` (par exemple `model/Wall.java`). « déduit » = conclusion tirée de la lecture, pas écrite telle quelle dans le code.

Conventions des tableaux :
- **Évt** : nom de la constante `*.Property` émise par le setter (« — » = aucun événement).
- **Nature** : **doc** = donnée du document à synchroniser ; **vue** = état de vue propre à chaque participant ; **local** = propre à la fenêtre ou au fichier ; **dérivé** = recalculé, ne pas synchroniser comme source de vérité.
- Un setter qui compare avant d'affecter n'émet rien si la valeur ne change pas. De plus, `java.beans.PropertyChangeSupport` n'émet rien si l'ancienne et la nouvelle valeur sont `equals` et non nulles.

## Résumé

1. **Classes persistées** :
   - 15 classes `HomeObject` : `Level`, `Wall`, `Room`, `Polyline`, `DimensionLine`, `Label`, `HomePieceOfFurniture` et ses sous-classes `HomeDoorOrWindow`, `HomeLight`, `HomeShelfUnit`, `HomeFurnitureGroup`, puis `Compass`, `Camera`, `ObserverCamera`, `HomeEnvironment`.
   - `Home`, qui n'est pas un `HomeObject`.
   - 11 types valeur : `HomeTexture`, `HomeMaterial`, `TextStyle`, `Baseboard`, `BackgroundImage`, `HomePrint`, `Sash`, `LightSource`, `Transformation`, `BoxBounds` et `Content`.
   - Le motif d'un mur (`TextureImage`) n'est persisté que par son **nom**, résolu au chargement dans le `PatternsCatalog` des préférences locales (`io/HomeXMLHandler.java`, `wall.setPattern(preferences.getPatternsCatalog().getPattern(name))`).
2. **Bug d'événement** : `HomePieceOfFurniture.setModelTransformations` émet `MODEL_MATERIALS`, pas `MODEL_TRANSFORMATIONS`. Aucune ligne du code n'émet `MODEL_TRANSFORMATIONS`. Il faut donc relire `getModelTransformations()` à chaque événement `MODEL_MATERIALS`.
3. **Mutations silencieuses** (setter qui modifie un état sans émettre d'événement) :
   - `HomeDoorOrWindow.setX/setY/setAngle/setDepth` remettent `boundToWall` à `false` sans émettre `BOUND_TO_WALL`.
   - `Polyline.setVisibleIn3D(false)` remet l'élévation à `null` (lue comme 0) sans émettre `ELEVATION`. `Polyline.setElevation` est ignoré si la polyligne n'est pas visible en 3D.
   - `Home.deleteLevel` réécrit `print` (niveaux imprimés) sans émettre `PRINT`.
   - Setters qui n'émettent jamais rien : `setModelSize`, `setModelCenteredAtOrigin`, `HomeTexture.setFittingArea`, `Home.setVersion`, `Home.setVisualProperty`.
   - `ObserverCamera.setFixedSize` n'émet que `WIDTH/DEPTH/HEIGHT`, et seulement si ces dimensions changent.
4. **`Home` n'a pas d'écouteur global** : seulement `addPropertyChangeListener(Home.Property, …)` et `addPropertyChangeListener(String name, …)`. Une propriété personnalisée du home dont on ne connaît pas le nom est donc **inobservable** autrement qu'en comparant `getPropertyNames()` / `getProperty()`. Les `HomeObject`, eux, ont un écouteur global (`HomeObject.addPropertyChangeListener(PropertyChangeListener)`) qui voit aussi leurs propriétés personnalisées.
5. **Les propriétés personnalisées du home mélangent document et vue**. SH3D y range l'état de ses fenêtres :
   - `com.eteks.sweethome3d.SweetHome3D.PlanScale` (réécrit à chaque zoom, `PlanController.setScale`) ;
   - `PlanViewportX/Y`, `FrameX/Y/Width/Height/Maximized`, `ScreenWidth/Height`, `*DividerLocation`, `ExpandedGroups`, `ColumnWidths`, `FurnitureViewportY` ;
   - les clés `*.detachedView*` et la position des dialogues photo/vidéo.

   Il faut filtrer ces clés (liste au §16).
6. **État de vue persisté dans le `.sh3d`** (déduit : à ne pas synchroniser) :
   - `Home.selectedLevel` (attribut XML `selectedLevel`) ;
   - `Home.camera`, qui désigne la vue « top » ou « observer » ;
   - la position de `topCamera` et `observerCamera` ;
   - le tri et les colonnes du tableau de meubles ;
   - `HomeEnvironment.allLevelsVisible` ;
   - `Level.visible`, recalculé localement par `HomeController3D` à partir de `selectedLevel` et `allLevelsVisible`.
7. **Cascades locales** : des écouteurs installés par les contrôleurs **modifient le modèle** en réaction à un événement. Appliquer une opération distante déclenche donc d'autres mutations locales, qui ne doivent pas repartir sur le réseau.
   - `PlanController.furnitureSizeChangeListener` recalcule `widthInPlan/depthInPlan/heightInPlan` sur WIDTH/DEPTH/HEIGHT/PITCH/ROLL/MODEL/MODEL_MIRRORED/MODEL_ROTATION.
   - `HomeController` sélectionne automatiquement tout niveau ajouté : `home.setSelectedLevel(ev.getItem())` sur l'`ADD` d'un niveau.
   - `HomeController3D` ajuste `observerCamera.z` et `Level.visible`.
   - `PlanController` met à jour `observerCamera.fixedSize` selon le nombre de niveaux.
   - `HomeFurnitureGroup` recalcule sa position et sa taille quand un enfant bouge.
8. **Relations** :
   - Les seules références entre objets sont `level` (tous les `Elevatable`), `Wall.wallAtStart/wallAtEnd`, les enfants d'un `HomeFurnitureGroup`, `HomePrint.printedLevels` et `Home.selectedLevel/camera`.
   - Une porte ou fenêtre ne référence **aucun** mur. La découpe du mur est **calculée** au rendu (`j3d/Wall3D`), et `boundToWall` n'est qu'un indicateur de magnétisme.
   - Une pièce (`Room`) ne référence aucun mur : ses points sont copiés au moment de sa création.
9. **Jonctions de murs** : chaque mur porte son propre pointeur, sans réciprocité garantie par le modèle. `Wall.setWallAtStart(w)` détache l'ancien mur joint (événement sur celui-ci) mais **ne pose pas** le lien retour sur `w`. Les contrôleurs posent les deux côtés explicitement (`PlanController.createWall`). Il faut donc synchroniser les deux pointeurs de chaque côté, comme deux propriétés distinctes.
10. **Groupes** :
    - `setX/Y/Angle/Width/Depth/Height/Elevation/ModelMirrored/Visible/Level/Color/Texture/ModelMaterials/Shininess/ModelTransformations` d'un groupe sont **propagés aux enfants**, avec des deltas relatifs.
    - Les enfants émettent leurs événements d'abord, puis le groupe (sauf pour color, texture, materials, shininess et transformations, que le groupe n'émet pas).
    - La géométrie du groupe est dérivée de ses enfants. Rejouer à la fois les valeurs des enfants et celles du groupe n'est sûr que si le groupe est rejoué **après** ses enfants, auquel cas son setter devient un no-op (déduit).
11. **Copies défensives** :
    - Les points de `Room`/`Polyline`, `modelRotation`, `modelMaterials`, `modelTransformations`, `sashes`, `lightSources`, `shelfElevations`/`shelfBoxes` et `dashPattern` sont copiés à l'entrée **et** à la sortie.
    - Mais la *nouvelle valeur* portée par l'événement est souvent le **tableau de l'appelant**, et l'*ancienne valeur* peut partager des lignes avec l'état interne (`Room.addPoint/removePoint`). Il ne faut jamais modifier les valeurs reçues dans un événement.
    - Trois exceptions sans copie défensive : `Transformation` garde la matrice passée au constructeur, `HomePrint` enveloppe la liste de niveaux sans la copier, et `getPropertyNames()` renvoie le `keySet` vivant.
12. **Normalisation dans les setters** :
    - Les angles de meuble (`angle`, `pitch`, `roll`, `nameAngle`), de `Room` (`nameAngle`, `areaAngle`) et de `Label` (`angle`, `pitch`) sont ramenés dans [0, 2π).
    - `Polyline.setDashPattern` peut se transformer en `setDashStyle`.

    Une valeur relue peut donc différer de la valeur envoyée : il faut comparer après application.
13. **Gestes intermédiaires** :
    - `Wall.move`, `DimensionLine.move` et `Label.move` émettent 2 ou 4 événements successifs, avec des états intermédiaires incohérents (le mur translaté en X seulement).
    - Le tracé en cours ajoute réellement l'objet au home dès le premier clic, pour les murs mais aussi pour les **pièces, polylignes et cotes**, puis le supprime sur Escape.
    - Un groupe de propriétés (ADR 0002) doit donc être émis par lot. La coalescence doit au minimum attendre la fin du traitement de l'événement Swing courant, idéalement la fin du geste via `PlanController.MODIFICATION_STATE` (déduit).
14. **Propriétés fixées à la création** (pas de setter) : `resizable`, `deformable`, `texturable`, `horizontallyRotatable`, `doorOrWindow` et `dropOnTopElevation` des meubles. Si `resizable`, `texturable` ou `horizontallyRotatable` vaut `false`, `setWidth`, `setColor`, `setPitch`, etc. lèvent `IllegalStateException`. Une création distante doit donc transporter ces propriétés dans le snapshot.
15. **`Home.wallHeight` est `final`** (constructeur uniquement). Il ne peut venir que du snapshot initial.

---

## 1. Classes persistées

`io/HomeXMLExporter.writeChildren(Home)` écrit, dans l'ordre : propriétés du home, `furnitureVisibleProperty`, `environment`, `backgroundImage`, `print`, `compass`, `observerCamera`, `topCamera`, `storedCamera`*, `level`*, meubles, murs, pièces, polylignes, cotes, textes.

| Classe | Rôle | Id | Conteneur | Notifications |
|---|---|---|---|---|
| `Home` | racine | aucun | — | `Home.Property` + 7 `CollectionListener` + `SelectionListener` |
| `Level` | niveau | `level-…` | `Home.levels` (trié par élévation, puis `elevationIndex`) | `Level.Property` |
| `Wall` | mur | `wall-…` | `Home.walls` (sans index) | `Wall.Property` |
| `Room` | pièce | `room-…` | `Home.rooms` (index significatif : ordre de superposition) | `Room.Property` |
| `Polyline` | polyligne | `polyline-…` | `Home.polylines` | `Polyline.Property` |
| `DimensionLine` | cote | `dimensionLine-…` | `Home.dimensionLines` | `DimensionLine.Property` |
| `Label` | texte | `label-…` | `Home.labels` | `Label.Property` |
| `HomePieceOfFurniture` | meuble | `pieceOfFurniture-…` | `Home.furniture` (indexé) ou enfants d'un groupe | `HomePieceOfFurniture.Property` |
| `HomeDoorOrWindow` | porte/fenêtre | `doorOrWindow-…` | idem | + `HomeDoorOrWindow.Property` |
| `HomeLight` | lumière | `light-…` | idem | + `HomeLight.Property` |
| `HomeShelfUnit` (7.2) | étagère | `shelfUnit-…` | idem | + `HomeShelfUnit.Property` |
| `HomeFurnitureGroup` | groupe | `furnitureGroup-…` | idem, récursif | événements de `HomePieceOfFurniture` |
| `Compass` | boussole | `compass-homeCompass` (fixe) | champ `Home.compass`, sans setter | `Compass.Property` |
| `Camera` | caméra top, caméras mémorisées, chemin vidéo | `camera-homeTopCamera` (fixe) / `camera-…` | `Home.topCamera`, `Home.storedCameras`, `HomeEnvironment.cameraPath` | `Camera.Property` |
| `ObserverCamera` | visiteur | `observerCamera-homeObserverCamera` (fixe) | `Home.observerCamera` | + `ObserverCamera.Property` |
| `HomeEnvironment` | ciel, sol, lumière, réglages photo/vidéo | `environment-homeEnvironment` (fixe) | champ `Home.environment`, sans setter | `HomeEnvironment.Property` |

Les objets valeur sont listés au §14. `ObjectProperty` (définitions de propriétés de meubles affichables) **n'est pas persisté** : `Home.furnitureAdditionalProperties` est `transient`, et `SweetHome3D.java` le recharge depuis la propriété système `com.eteks.sweethome3d.additionalFurnitureProperties` à chaque ouverture.

## 2. Mécanique commune (`model/HomeObject.java`)

- `firePropertyChange(name, old, new)` délègue à un `PropertyChangeSupport` créé à la demande. Il n'est pas copié par `clone()` : les écouteurs ne suivent pas les clones.
- Propriétés personnalisées : `setProperty(String, Object)` accepte une valeur `String` ou `Content` (sinon `IllegalArgumentException`), et `null` supprime la propriété.
  - L'événement porte le **nom brut** de la propriété, sur le même support que les `Property` de l'objet. Une propriété nommée `X` entre donc en collision avec `Property.X` (d'où la recommandation du javadoc d'éviter les noms en majuscules).
  - `getPropertyNames()` renvoie le `keySet` de la map interne, sans copie. Retirer une clé par cette vue contourne l'événement.
  - Les propriétés personnalisées ne sont **pas** annulables : `HomeFurnitureController` les applique par setter direct dans son edit.
- `equals` n'est pas redéfini : l'identité d'un objet est l'instance, et l'id sert à l'échange.

## 3. `Home` (`model/Home.java`)

| Champ | Setter | Type | Évt | XML | Nature |
|---|---|---|---|---|---|
| `name` | `setName` | String | `NAME` | `name` | **local** : chemin du fichier (`HomeController.open` / `updateSavedHome` font `home.setName(homeName)`) |
| `modified`, `recovered`, `repaired` | `setModified/…` | boolean | `MODIFIED`, `RECOVERED`, `REPAIRED` | transient | local |
| `version` | `setVersion` | long | **—** | `version` | local ; réécrit à l'enregistrement (`Home.writeObject`, `HomeXMLExporter.writeAttributes`) |
| `wallHeight` | aucun (`final`) | float | — | `wallHeight` | doc immuable (hauteur par défaut des murs anciens) |
| `furnitureSortedProperty` / `…Name` | `setFurnitureSortedProperty(SortableProperty)` / `setFurnitureSortedPropertyName(String)` | enum / String | `FURNITURE_SORTED_PROPERTY` ; les valeurs portées sont un **enum ou une String** selon le setter appelé | `furnitureSortedProperty` | vue (déduit : ni edit ni `MODIFIED`, `FurnitureController.toggleFurnitureSort`) |
| `furnitureDescendingSorted` | `setFurnitureDescendingSorted` | boolean | `FURNITURE_DESCENDING_SORTED` | oui | vue (déduit) |
| `furnitureVisibleProperties` / `…Names` | `setFurnitureVisibleProperties(List<SortableProperty>)` / `…Names(List<String>)` | List copiée | `FURNITURE_VISIBLE_PROPERTIES` (valeurs de type `List<String>` ou `List<enum>` selon le setter) | `furnitureVisibleProperty`* | vue (colonnes du tableau, déduit) |
| `furnitureAdditionalProperties` | `setFurnitureAdditionalProperties` | List<ObjectProperty> | `FURNITURE_ADDITIONAL_PROPERTIES` ; peut aussi tronquer les colonnes visibles et le tri | transient | local (configuration de l'application) |
| `backgroundImage` | `setBackgroundImage` | `BackgroundImage` | `BACKGROUND_IMAGE` | `backgroundImage` | doc (utilisé quand il n'y a pas de niveau ; sinon voir `Level`) |
| `camera` | `setCamera` | `Camera` (top ou observer) | `CAMERA` | `camera="observerCamera"/"topCamera"` | vue |
| `topCamera`, `observerCamera` | aucun : instances fixes modifiées en place | `Camera` | événements de la caméra | éléments `topCamera`/`observerCamera` | vue (§13) |
| `storedCameras` | `setStoredCameras(List<Camera>)` (copie ; `null` → liste vide puis NPE dans `firePropertyChange`) | List<Camera> | `STORED_CAMERAS` | `storedCamera`* | doc : `HomeController.addNotUndoableModificationListeners` les compte comme une modification du home |
| `environment`, `compass` | aucun | objets | leurs propres événements | oui | doc (§12, §15) |
| `print` | `setPrint` | `HomePrint` | `PRINT` ; **silencieux** dans `deleteLevel` | `print` | doc (`PageSetupController` poste un edit) |
| `basePlanLocked` | `setBasePlanLocked` | boolean | `BASE_PLAN_LOCKED` | oui | ambigu : basculé par l'utilisateur, mais aussi **en effet de bord** par les contrôleurs d'ajout et de modification (`PlanController` l. ~5977, 6299, 6363…), avec restauration dans leurs undo |
| `selectedLevel` | `setSelectedLevel` | Level | `SELECTED_LEVEL` | **`selectedLevel` persisté** | vue, mais structurant : `Home.add*` impose ce niveau aux objets ajoutés |
| `allLevelsSelection` | `setAllLevelsSelection` | boolean | `ALL_LEVELS_SELECTION` | transient | vue |
| `selectedItems` | `setSelectedItems`, `deselectItem` | List<Selectable> | `SelectionListener` | transient | vue |
| `properties` | `setProperty(String, String)` | Map<String,String> | événement nommé comme la propriété, **seulement par écouteur nommé** | `property`* | mixte doc/vue (§16) |
| `visualProperties` | `setVisualProperty` (déprécié) | Map<String,Object> | **—** | entrée sérialisée `Home` seulement | local |

Collections (`add*` / `delete*`) :
- `addLevel` calcule `elevationIndex` s'il vaut < 0 et insère le niveau à sa place triée.
- `addPieceOfFurniture(piece[, index])`, `addRoom(room[, index])` et `addPolyline(polyline[, index])` acceptent un index.
- `addWall`, `addDimensionLine` et `addLabel` ajoutent en fin de liste, sans index.
- Les suppressions désélectionnent l'objet, remettent son `level` à `null` (événement `LEVEL`) et émettent `DELETE`.
- `deleteWall` détache les autres murs qui lui sont joints (événements `WALL_AT_START`/`WALL_AT_END` sur ces murs).
- `deleteLevel` supprime en cascade, peut changer `selectedLevel` et réécrit `print` sans événement.
- Changer `ELEVATION` ou `ELEVATION_INDEX` d'un niveau **retrie `Home.levels` sans `CollectionEvent`** (écouteur de `Home.addModelListeners`). L'ordre des niveaux est donc dérivé.

## 4. `Level` (`model/Level.java`)

| Propriété | Setter | Type | Évt | Nature |
|---|---|---|---|---|
| name | `setName` | String | `NAME` | doc |
| elevation | `setElevation` | float | `ELEVATION` | doc ; retrie les niveaux du home |
| floorThickness | `setFloorThickness` | float | `FLOOR_THICKNESS` | doc |
| height | `setHeight` | float | `HEIGHT` | doc |
| backgroundImage | `setBackgroundImage` | `BackgroundImage` | `BACKGROUND_IMAGE` | doc |
| visible | `setVisible` | boolean | `VISIBLE` | **dérivé/vue** : recalculé par `HomeController3D` (écouteur de `SELECTED_LEVEL` et `ALL_LEVELS_VISIBLE`), `LevelController.modifyLevels` et l'export OBJ (`HomePane`) |
| viewable | `setViewable` | boolean | `VIEWABLE` | doc (déduit : annulable, `PlanController.toggleSelectedLevelViewability` poste `LevelViewabilityModificationUndoableEdit`) |
| elevationIndex | `setElevationIndex` | int | `ELEVATION_INDEX` | doc ; peut être fixé par `Home.addLevel` (si < 0) et par `Home.readObject` |

`isViewableAndVisible()` est dérivé.

## 5. `Wall` (`model/Wall.java`)

| Propriété | Setter | Type | Évt | Remarque |
|---|---|---|---|---|
| xStart, yStart, xEnd, yEnd | `setXStart`… | float | `X_START`, `Y_START`, `X_END`, `Y_END` | `move(dx,dy)` = 4 événements |
| arcExtent | `setArcExtent` | Float (null = droit) | `ARC_EXTENT` | |
| wallAtStart / wallAtEnd | `setWallAtStart/End(Wall)` | Wall | `WALL_AT_START` / `WALL_AT_END` | détache l'**ancien** mur joint (événement sur lui) ; ne pose pas le lien retour |
| thickness | `setThickness` | float | `THICKNESS` | |
| height | `setHeight` | Float | `HEIGHT` | null pour les fichiers anciens ; remplacé par `Home.wallHeight` à la lecture (`Home.readObject`) |
| heightAtEnd | `setHeightAtEnd` | Float (null = mur rectangulaire) | `HEIGHT_AT_END` | |
| left/rightSideColor | `setLeftSideColor`… | Integer | `LEFT_SIDE_COLOR`, `RIGHT_SIDE_COLOR` | |
| left/rightSideTexture | `setLeftSideTexture`… | `HomeTexture` | `*_TEXTURE` | |
| left/rightSideShininess | | float | `*_SHININESS` | |
| left/rightSideBaseboard | | `Baseboard` | `*_BASEBOARD` | |
| pattern | `setPattern(TextureImage)` | motif du catalogue | `PATTERN` | comparé par identité ; XML = nom, résolu dans les préférences locales |
| topColor | `setTopColor` | Integer | `TOP_COLOR` | |
| level | `setLevel` | Level | `LEVEL` | |
| symmetric | aucun | boolean | — | toujours `true` sauf pour d'anciens murs désérialisés (commentaire de `Wall.getPoints`) |

Dérivés : `getPoints()`, qui dépend des murs joints (dont les jonctions sont prises en compte), ainsi que la forme, `getLength()`, `isTrapezoidal()`, `isAtLevel()` et le centre de l'arc. `clone()` remet `wallAtStart/End` et `level` à `null`. `Wall.clone(List)` et `duplicate(List)` rétablissent les jonctions internes à la liste.

## 6. `Room` (`model/Room.java`)

| Propriété | Setter | Type | Évt |
|---|---|---|---|
| name, nameXOffset, nameYOffset, nameStyle, nameAngle (normalisé) | `setName`… | String / float / `TextStyle` | `NAME`, `NAME_X_OFFSET`, `NAME_Y_OFFSET`, `NAME_STYLE`, `NAME_ANGLE` |
| points | `setPoints(float[][])`, `addPoint(x,y[,i])`, `setPoint(x,y,i)`, `removePoint(i)`, `move` | float[][] (au moins 2 points au constructeur, au moins 1 dans `removePoint`) | `POINTS` (tableau complet) |
| areaVisible, areaXOffset, areaYOffset, areaStyle, areaAngle (normalisé) | | boolean / float / `TextStyle` | `AREA_*` |
| floorVisible, floorColor, floorTexture, floorShininess | | boolean / Integer / `HomeTexture` / float | `FLOOR_*` |
| ceilingVisible, ceilingColor, ceilingTexture, ceilingShininess, ceilingFlat | | idem / boolean | `CEILING_*`, `CEILING_FLAT` |
| level | `setLevel` | Level | `LEVEL` |

Valeurs par défaut du constructeur : `areaVisible`, `floorVisible`, `ceilingVisible`, `ceilingFlat` = true ; `nameYOffset` = -40. L'aire et la forme sont dérivées (caches).

## 7. `Polyline` (`model/Polyline.java`)

| Propriété | Setter | Type | Évt | Remarque |
|---|---|---|---|---|
| points | `setPoints`, `addPoint`, `setPoint`, `removePoint`, `move` | float[][] | `POINTS` | |
| thickness | | float | `THICKNESS` | |
| capStyle, joinStyle, startArrowStyle, endArrowStyle | | enums (persistés par nom) | `CAP_STYLE`, `JOIN_STYLE`, `START_ARROW_STYLE`, `END_ARROW_STYLE` | |
| dashStyle | `setDashStyle` | enum | `DASH_PATTERN` **puis** `DASH_STYLE` | remet `dashPattern` à null si le style n'est pas CUSTOMIZED |
| dashPattern | `setDashPattern(float[])` | float[] (copié) | `DASH_PATTERN` + `DASH_STYLE` (→ CUSTOMIZED) | se change en `setDashStyle` si le motif correspond à un style prédéfini |
| dashOffset | | float | `DASH_OFFSET` | |
| closedPath | | boolean | `CLOSED_PATH` | |
| color | | int | `COLOR` | |
| elevation | `setElevation` | float (champ `Float`) | `ELEVATION` | **ignoré** si la polyligne n'est pas visible en 3D (`elevation == null`) |
| visibleIn3D | `setVisibleIn3D` | boolean (= `elevation != null`) | `VISIBLE_IN_3D` | met l'élévation à 0 ou `null` **sans** `ELEVATION` ; il faut appliquer `VISIBLE_IN_3D` avant `ELEVATION` |
| level | | Level | `LEVEL` | |

## 8. `DimensionLine` (`model/DimensionLine.java`)

| Propriété | Type | Évt |
|---|---|---|
| xStart, yStart, elevationStart, xEnd, yEnd, elevationEnd | float | `X_START`, `Y_START`, `ELEVATION_START`, `X_END`, `Y_END`, `ELEVATION_END` |
| offset, endMarkSize, pitch | float | `OFFSET`, `END_MARK_SIZE`, `PITCH` |
| lengthStyle | `TextStyle` | `LENGTH_STYLE` |
| color | Integer | `COLOR` |
| visibleIn3D | boolean | `VISIBLE_IN_3D` |
| level | Level | `LEVEL` |

Aucune référence au meuble ou au mur coté : seulement des coordonnées. `move` émet 4 événements.

## 9. `Label` (`model/Label.java`)

| Propriété | Type | Évt | Remarque |
|---|---|---|---|
| text | String | `TEXT` | |
| x, y, elevation | float | `X`, `Y`, `ELEVATION` | |
| style | `TextStyle` | `STYLE` | null = style par défaut des préférences (déduit) |
| color, outlineColor | Integer | `COLOR`, `OUTLINE_COLOR` | |
| angle | float (normalisé) | `ANGLE` | |
| pitch | Float (null = non visible en 3D ; normalisé) | `PITCH` | |
| level | Level | `LEVEL` | |

## 10. `HomePieceOfFurniture` (`model/HomePieceOfFurniture.java`)

| Propriété | Setter | Type | Évt | Contrainte / remarque |
|---|---|---|---|---|
| catalogId | `setCatalogId` (6.5) | String | `CATALOG_ID` | |
| name, nameVisible, nameXOffset, nameYOffset, nameStyle, nameAngle | | String / boolean / float / `TextStyle` | `NAME`, `NAME_VISIBLE`, `NAME_X_OFFSET`, `NAME_Y_OFFSET`, `NAME_STYLE`, `NAME_ANGLE` | nameAngle normalisé |
| description, information, creator, license | | String | `DESCRIPTION`, `INFORMATION`, `CREATOR`, `LICENSE` | |
| icon, planIcon, model | `setIcon`… (6.5) | `Content` | `ICON`, `PLAN_ICON`, `MODEL` | comparés par `equals` (URL) ; la remarque sur les URL locales de `sh3d-plugin-api.md` s'applique (§6) |
| modelSize | `setModelSize` | Long | **—** | calculé au chargement (`io/DefaultHomeInputStream`) |
| width, depth, height | `setWidth`… / `scale(f)` | float | `WIDTH`, `DEPTH`, `HEIGHT` | `IllegalStateException` si `!isResizable()` |
| widthInPlan, depthInPlan, heightInPlan | `set*InPlan` | float | `WIDTH_IN_PLAN`… | **dérivés mais persistés** : recalculés par `PlanController.furnitureSizeChangeListener` à partir du modèle 3D (§11) |
| elevation | | float | `ELEVATION` | |
| x, y, angle | | float | `X`, `Y`, `ANGLE` | angle normalisé ; `move` = 2 événements |
| pitch, roll | | float | `PITCH`, `ROLL` | normalisés ; `IllegalStateException` si `!isHorizontallyRotatable()` |
| movable, visible | | boolean | `MOVABLE`, `VISIBLE` | |
| color | | Integer | `COLOR` | `IllegalStateException` si `!isTexturable()` |
| texture | | `HomeTexture` | `TEXTURE` | idem |
| modelMaterials | `setModelMaterials(HomeMaterial[])` | tableau copié | `MODEL_MATERIALS` | idem |
| shininess | | Float | `SHININESS` | idem |
| modelRotation | `setModelRotation(float[][])` | 3×3, copie profonde | `MODEL_ROTATION` | |
| modelFlags | `setModelFlags(int)` (7.0) ; `setBackFaceShown` (déprécié) délègue | int | `MODEL_FLAGS` | |
| modelMirrored | | boolean | `MODEL_MIRRORED` | `IllegalStateException` si `!isResizable()` |
| modelCenteredAtOrigin | `setModelCenteredAtOrigin` | boolean | **—** | fixé au chargement (`HomeXMLHandler`) |
| modelTransformations | `setModelTransformations(Transformation[])` | tableau copié | **`MODEL_MATERIALS`** (bug) | |
| staircaseCutOutShape | | String (chemin SVG) | `STAIRCASE_CUT_OUT_SHAPE` | |
| price, valueAddedTaxPercentage | | BigDecimal | `PRICE`, `VALUE_ADDED_TAX_PERCENTAGE` | |
| currency | | String | `CURRENCY` | |
| level | | Level | `LEVEL` | |
| doorOrWindow, resizable, deformable, texturable, horizontallyRotatable, dropOnTopElevation | **aucun** | boolean / float | — | copiés du catalogue au constructeur, persistés en XML |

Dérivés : `getPoints()`, `getGroundElevation()`, `isAtLevel()`, `isHorizontallyRotated()`, `getValueAddedTax()`, `getPriceValueAddedTaxIncluded()`, `isBottomLeftPointAt()` et la suite. `clone()` remet `level` à `null`.

### 10.1 `HomeDoorOrWindow` (`model/HomeDoorOrWindow.java`)

| Propriété | Type | Évt | Remarque |
|---|---|---|---|
| wallThickness, wallDistance, wallWidth, wallLeft, wallHeight, wallTop | float (rapports à la taille de la porte) | `WALL_THICKNESS`… | réglés par le dialogue (`HomeFurnitureController`), pas par les murs |
| sashes | `Sash[]` (copié) | `SASHES` | |
| cutOutShape | String (SVG) | `CUT_OUT_SHAPE` | |
| wallCutOutOnBothSides | boolean | `WALL_CUT_OUT_ON_BOTH_SIDES` | |
| widthDepthDeformable | boolean | `WIDTH_DEPTH_DEFORMABLE` | |
| boundToWall | boolean | `BOUND_TO_WALL` | **remis à `false` sans événement** par `setX/setY/setAngle/setDepth` quand la valeur change ; `duplicate()` le met à `false` |

`boundToWall` est posé par `PlanController.adjustPieceOfFurnitureOnWallAt`, qui fait `setAngle/setX/setY` puis `setBoundToWall(...)`, et par `moveItems`, qui le recalcule par intersection géométrique avec les murs. Il sert au magnétisme. Rien dans le modèle ne fait suivre un mur par une porte.

### 10.2 `HomeLight` (`model/HomeLight.java`)

`power` (float, `POWER`) ; `lightSources` (`LightSource[]` copié, `LIGHT_SOURCES`) ; `lightSourceMaterialNames` (`String[]` copié, `LIGHT_SOURCE_MATERIAL_NAMES`, 7.0). Ce dernier désigne des noms de matériaux du modèle 3D : c'est une référence textuelle interne au `Content` du meuble.

### 10.3 `HomeShelfUnit` (7.2, `model/HomeShelfUnit.java`)

`shelfElevations` (`float[]` copié, `SHELF_ELEVATIONS`) ; `shelfBoxes` (`BoxBounds[]` copié, `SHELF_BOXES`).

### 10.4 `HomeFurnitureGroup` (`model/HomeFurnitureGroup.java`)

- **Champs propres, tous dérivés et recalculés par `updateLocationAndSize`** : `furniture`, `resizable`, `deformable`, `texturable`, `doorOrWindow`, `fixedWidth/Depth/Height`, `dropOnTopElevation`, `currency`.
- **Constructeur** : retire le `level` de chaque enfant et recalcule son élévation par rapport au niveau le plus bas (événements `ELEVATION`/`LEVEL` sur les enfants, avant l'ajout du groupe au home).
- **Propagation aux enfants** : `setX/Y`, `setAngle`, `setWidth/Depth/Height`, `scale`, `setElevation` et `setModelMirrored` modifient les enfants par delta relatif. L'écouteur interne est retiré pendant l'opération, puis le setter du groupe émet son propre événement. `setVisible` et `setLevel` propagent la valeur absolue.
- **Relais sans événement du groupe** : `setColor`, `setTexture`, `setModelMaterials`, `setShininess` et `setModelTransformations` sont relayés aux enfants (si `texturable`, ou `deformable` pour les transformations). Les getters du groupe renvoient `null`.
- **Opérations refusées** : `setIcon`, `setPlanIcon`, `setModel`, `setModelSize`, `setModelRotation`, `setModelFlags`, `setBackFaceShown` et `setStaircaseCutOutShape` lèvent `IllegalStateException`. `setPrice` lève `UnsupportedOperationException` si un enfant a un prix.
- **Recalcul automatique** : `LocationAndSizeChangeListener` recalcule le groupe quand un enfant émet X, Y, ELEVATION, ANGLE ou `*_IN_PLAN`. Le groupe émet alors X/Y/ELEVATION/WIDTH… comme effet secondaire.
- **Ajout et retrait d'enfants** : `addPieceOfFurniture` et `deletePieceOfFurniture` sont **package-private**. On passe par `Home.addPieceOfFurnitureToGroup` et `Home.deletePieceOfFurniture`. Un groupe ne peut pas devenir vide.

## 11. Cascades : écouteurs des contrôleurs qui modifient le modèle

Ce sont des mutations locales déclenchées par n'importe quelle modification, y compris une opération distante.

| Source | Déclencheur | Mutation |
|---|---|---|
| `viewcontroller/PlanController` (`furnitureSizeChangeListener`) | meuble : `MODEL`, `MODEL_MIRRORED`, `MODEL_ROTATION`, `WIDTH`, `DEPTH`, `HEIGHT`, `ROLL`, `PITCH` | `setWidthInPlan/DepthInPlan/HeightInPlan` (calcul 3D, sinon proportionnel pour WIDTH) |
| `PlanController` (constructeur) | `CollectionEvent` sur les niveaux | `observerCamera.setFixedSize(levels.size() >= 2)` |
| `PlanController.wallChangeListener` | géométrie d'un mur | désélectionne le mur s'il n'est plus au niveau sélectionné |
| `HomeController` (écouteur des niveaux) | `ADD` d'un niveau | `home.setSelectedLevel(nouveauNiveau)` |
| `HomeController3D` | `SELECTED_LEVEL`, élévation du niveau sélectionné | `observerCamera.setZ(...)` si `observerCameraElevationAdjusted` |
| `HomeController3D` | `SELECTED_LEVEL`, `ALL_LEVELS_VISIBLE` | `Level.setVisible` sur tous les niveaux |
| `Home.addModelListeners` | `ELEVATION`/`ELEVATION_INDEX` d'un niveau | retri silencieux de `Home.levels` |
| `HomeFurnitureGroup.LocationAndSizeChangeListener` | X, Y, ELEVATION, ANGLE, `*_IN_PLAN` d'un enfant | géométrie du groupe |

Conséquence (déduit) : pendant l'application d'une opération distante, il faut marquer les mutations comme « distantes », ignorer les cascades, et restaurer `selectedLevel` (`Home.add*` utilise `selectedLevel`, et l'ajout d'un niveau le change).

## 12. `HomeEnvironment` (`model/HomeEnvironment.java`)

| Propriété | Type | Évt | Nature |
|---|---|---|---|
| groundColor, groundTexture | int / `HomeTexture` | `GROUND_COLOR`, `GROUND_TEXTURE` | doc |
| backgroundImageVisibleOnGround3D | boolean | `BACKGROUND_IMAGE_VISIBLE_ON_GROUND_3D` | doc |
| skyColor, skyTexture | int / `HomeTexture` | `SKY_COLOR`, `SKY_TEXTURE` | doc |
| lightColor | int | `LIGHT_COLOR` | doc |
| ceilingLightColor (`setCeillingLightColor`, sic) | int | `CEILING_LIGHT_COLOR` | doc (rendu photo) |
| wallsAlpha | float | `WALLS_ALPHA` | doc (transparence des murs en 3D ; arguable) |
| drawingMode | enum | `DRAWING_MODE` | doc |
| subpartSizeUnderLight | float | `SUBPART_SIZE_UNDER_LIGHT` | doc |
| allLevelsVisible | boolean | `ALL_LEVELS_VISIBLE` | **vue** (`HomeController3D.displayAllLevels/displaySelectedLevel`, sans edit) |
| observerCameraElevationAdjusted | boolean | `OBSERVER_CAMERA_ELEVATION_ADJUSTED` | doc ou vue (marque `MODIFIED`) |
| photoWidth, photoHeight, photoAspectRatio, photoQuality | int / enum | `PHOTO_*` | réglages de rendu ; avec `VIEW_3D_RATIO`, la taille dépend de la vue 3D locale (`HomeController` ignore alors ces changements) |
| videoWidth, videoAspectRatio, videoQuality, videoSpeed, videoFrameRate | int / enum / float | `VIDEO_*` | réglages de rendu |
| cameraPath | `setVideoCameraPath(List<Camera>)` (copie) | `VIDEO_CAMERA_PATH` | doc (caméras `duplicate()`, nouveaux ids, `VideoPanel.recordCameraLocation`) |

`HomeController.addNotUndoableModificationListeners` marque le home modifié pour `STORED_CAMERAS`, `OBSERVER_CAMERA_ELEVATION_ADJUSTED`, `VIDEO_*`, `CEILING_LIGHT_COLOR`, `PHOTO_QUALITY`, `PHOTO_ASPECT_RATIO`, `PHOTO_WIDTH/HEIGHT` (hors `VIEW_3D_RATIO`) et `TIME`/`LENS` des caméras top et observer. C'est l'indicateur le plus fiable de ce que SH3D considère comme « document » sans undo.

## 13. `Camera` / `ObserverCamera` (`model/Camera.java`, `model/ObserverCamera.java`)

| Propriété | Type | Évt | Remarque |
|---|---|---|---|
| name | String | `NAME` | caméras mémorisées |
| x, y, z, yaw, pitch, fieldOfView | float | `X`, `Y`, `Z`, `YAW`, `PITCH`, `FIELD_OF_VIEW` | `setCamera(Camera)` = 6 setters |
| time | long (UTC) | `TIME` | heure du rendu (soleil) |
| lens | enum (persisté par nom) | `LENS` | |
| renderer | String | `RENDERER` | |
| fixedSize (`ObserverCamera`) | boolean | `WIDTH`/`DEPTH`/`HEIGHT` seulement s'ils changent | dérivé du nombre de niveaux (§11) |
| planScale (`ObserverCamera`) | float, transient | `WIDTH`/`DEPTH`/`HEIGHT` | vue : suit le zoom du plan (`PlanController.setScale`) |

`ObserverCamera.setZ` émet aussi `WIDTH/DEPTH/HEIGHT`, qui sont dérivés de z, `fixedSize` et `planScale`.

Nature (déduit) : la position de la caméra active est modifiée en continu par la navigation 3D sans aucun edit (`HomeController3D`), et ne marque pas `MODIFIED`. C'est de la **vue**, par participant. L'heure et l'objectif (`time`, `lens`) marquent `MODIFIED` : réglage de rendu, ambigu. Le visiteur est sélectionnable et déplaçable dans le plan (`PlanController.moveItems` ne poste pas d'edit pour une caméra).

## 14. Objets valeur

| Classe | Champs | Mutable ? | Copies |
|---|---|---|---|
| `HomeTexture` | catalogId, name, creator, image (`Content`), width, height, xOffset, yOffset, angle, scale, fittingArea, leftToRightOriented | **`setFittingArea` (7.0) sans événement et sans appelant dans SH3D** ; `scale` n'est affecté qu'en lecture | `equals` ignore catalogId et creator |
| `HomeMaterial` | name, key, color, texture, shininess | non (`final`) | |
| `TextStyle` | fontName, fontSize, bold, italic, alignment | non (`alignment` n'est affecté qu'au constructeur et à la lecture) ; `derive*Style` crée une nouvelle instance | cache interne d'instances |
| `Baseboard` | thickness, height, color, texture | non | `getInstance` + cache |
| `BackgroundImage` | image (`Content`), scaleDistance, points d'échelle, xOrigin, yOrigin, invisible | non | |
| `HomePrint` | orientation, papier, marges, furniture/plan/view3DPrinted, **printedLevels (List<Level>)**, planScale, header/footerFormat | non, mais `printedLevels` est un `unmodifiableList` **non copié** de la liste de l'appelant | référence des `Level` |
| `Sash` | xAxis, yAxis, width, startAngle, endAngle | non | |
| `LightSource` | x, y, z, color, diameter | non | |
| `Transformation` | name, matrix (4×3) | `final`, mais **le constructeur garde le tableau de l'appelant** ; `getMatrix()` copie | |
| `BoxBounds` | xLower … zUpper | non | |
| `Content` (`tools/URLContent`…) | URL | non | `equals` sur l'URL : locale à chaque machine |

Ces objets sont partagés entre plusieurs objets du modèle (même texture, même `Content` de modèle 3D). Il faut les remplacer, jamais les modifier.

## 15. `Compass` (`model/Compass.java`)

`x`, `y`, `diameter`, `visible`, `northDirection`, `latitude`, `longitude` (float/boolean, événement du même nom) ; `timeZone` (String id, `TIME_ZONE`, `IllegalArgumentException` si null). Le constructeur initialise `timeZone = TimeZone.getDefault()` et la latitude/longitude à partir de ce fuseau. Un `new Home()` diffère donc selon la machine : la boussole doit venir du snapshot de l'hôte (déduit).

## 16. Propriétés personnalisées du home qui sont de l'état de vue

Toutes sont écrites par `controller.setHomeProperty(...)` → `Home.setProperty`, et persistées dans `Home.xml` (`<property>`). Elles passent par le même mécanisme que les propriétés des plugins.

| Clé | Écrite par |
|---|---|
| `com.eteks.sweethome3d.SweetHome3D.PlanScale` | `PlanController.setScale` (à chaque zoom) |
| `…SweetHome3D.PlanViewportX/Y`, `…FurnitureViewportY`, `…MainPaneDividerLocation`, `…CatalogPaneDividerLocation`, `…PlanPaneDividerLocation` | `swing/HomePane` |
| `<classe vue 3D>.detachedView`, `.detachedViewX/Y/Width/Height`, `.detachedViewDividerLocation` | `swing/HomePane` |
| `…SweetHome3D.FrameX/Y/Width/Height/Maximized`, `…ScreenWidth/Height` | `HomeFramePane` |
| `…SweetHome3D.ExpandedGroups`, `…SweetHome3D.ColumnWidths` | `swing/FurnitureTable` |
| `com.eteks.sweethome3d.swing.PhotoPanel.PhotoDialogX/Y/Width/Height`, `…PhotosPanel.PhotoDialogX/Y`, `…VideoPanel.VideoDialogX/Y/Width/Height` | panneaux photo/vidéo |

Déduit : filtrer par préfixe `com.eteks.sweethome3d.` (plus les suffixes `.detachedView*`) suffit pour les clés de SH3D. Les clés posées par d'autres plugins sont de nature inconnue.

## 17. Relations entre objets

| Relation | Stockée ? | Où | Notes |
|---|---|---|---|
| objet → niveau | oui | `level` de Wall, Room, Polyline, DimensionLine, Label, meubles | imposée par `Home.add*` = `selectedLevel` ; `null` sans niveau ; les enfants d'un groupe ont le niveau du groupe |
| mur ↔ mur | oui, deux pointeurs indépendants | `Wall.wallAtStart/wallAtEnd` | XML : `wallAtStart`/`wallAtEnd` = id ; la réciprocité dépend du contrôleur |
| groupe → enfants | oui | `HomeFurnitureGroup.furniture` (liste ordonnée, imbriquable) | événements de collection avec index -1 et sans le groupe (`sh3d-plugin-api.md`) |
| porte/fenêtre → mur | **non** | — | découpe calculée au rendu (`j3d/Wall3D`, intersection des formes) ; `boundToWall` n'est qu'un indicateur |
| pièce → murs | **non** | — | points copiés à la création (`PlanController.computeRoomPointsAt`) |
| cote → objet coté | **non** | — | coordonnées seulement |
| impression → niveaux | oui | `HomePrint.printedLevels` | XML `printedLevel level=id` |
| home → niveau sélectionné, caméra active | oui | `Home.selectedLevel`, `Home.camera` | vue |
| lumière → matériaux | par nom | `HomeLight.lightSourceMaterialNames` | noms internes au modèle 3D |
| mur → motif | par nom | `Wall.pattern` | catalogue des préférences locales |
| tout → `Content` | oui | textures, modèles, icônes, images de fond, propriétés `Content` | partagé ; URL locales |

## 18. Dérivés à ne pas synchroniser comme source

- **Formes et métriques** : `getPoints()` de tous les objets, aires, longueurs, `isAtLevel`, `getGroundElevation` et les caches `*Cache`.
- **Ordre de `Home.levels`** : dérivé de `elevation` puis `elevationIndex`.
- **`Level.visible`** et `Level.isViewableAndVisible()`.
- **Géométrie et propriétés d'un groupe** (x, y, width, depth, height, elevation, resizable, …). Seuls le nom, l'angle et les propriétés non géométriques du groupe sont propres au groupe (déduit).
- **`widthInPlan/depthInPlan/heightInPlan`** : recalculés localement, mais avec un repli proportionnel si le modèle 3D n'est pas chargé (`PlanController`). Les synchroniser depuis l'hôte, en ignorant la cascade locale, évite des divergences (déduit).
- **`ObserverCamera.fixedSize`, `planScale` et ses dimensions**.
- **`modelSize`** (taille du `Content`) et **`modelCenteredAtOrigin`** (fixé au chargement).
- **`Home.version`, `name`, `modified`, `recovered`, `repaired`, `furnitureAdditionalProperties`, `visualProperties`**.

## 19. Changements non notifiés et détection

| Changement | Détection possible (déduit) |
|---|---|
| `HomeDoorOrWindow.boundToWall` remis à false par `setX/Y/Angle/Depth` | relire `isBoundToWall()` à chaque événement `X`/`Y`/`ANGLE`/`DEPTH` de la porte |
| `modelTransformations` (événement `MODEL_MATERIALS`) | sur `MODEL_MATERIALS`, comparer `getModelTransformations()` et `getModelMaterials()` au dernier état connu |
| `Polyline.setVisibleIn3D(false)` remet l'élévation à `null` | sur `VISIBLE_IN_3D`, relire `getElevation()` |
| `Home.deleteLevel` réécrit `print` | sur `DELETE` d'un niveau, relire `home.getPrint()` |
| `setModelSize`, `setModelCenteredAtOrigin`, `setFittingArea`, `setVersion`, `setVisualProperty` | pas d'appelant en édition (chargement seulement), sauf `setVersion` à l'enregistrement : ignorer |
| propriétés du home au nom inconnu | comparer `getPropertyNames()`/`getProperty()` à chaque `UndoableEditEvent`, à chaque événement du home, ou par sondage périodique sur l'EDT |
| retri silencieux de `Home.levels` | recalculable : ne pas synchroniser l'ordre |
| modifications par `getPropertyNames().remove(...)` ou mutation d'un tableau partagé (`Transformation`, `HomePrint.printedLevels`) | aucune détection fiable hors comparaison périodique ; usage non standard |

## 20. État de vue par participant

À ne pas synchroniser (déduit, sauf mention) :
- **Sélection** : `selectedItems`, `allLevelsSelection`.
- **Niveau sélectionné** : `selectedLevel`. Il est persisté, mais c'est un état de navigation ; il conditionne `Home.add*`.
- **Caméras** : `camera` (top ou visiteur), position de `topCamera` et `observerCamera`, `ObserverCamera.planScale`. Les caméras mémorisées et le chemin vidéo, eux, sont du document.
- **Visibilité 3D** : `HomeEnvironment.allLevelsVisible`, `Level.visible`.
- **Tableau de meubles** : `furnitureSortedProperty`, `furnitureDescendingSorted`, `furnitureVisibleProperties`.
- **Propriétés du home** : clés de vue listées au §16.
- **`PlanController`** : `MODE`, `SCALE` (zoom), `MODIFICATION_STATE`.
- **`UserPreferences`** (hors `.sh3d`) : unité, magnétisme, grille, règles, police par défaut, valeurs par défaut des nouveaux murs et pièces (épaisseur, hauteur, motif, couleur de sol), `AERIAL_VIEW_CENTERED_ON_SELECTION_ENABLED` (qui déplace la caméra top selon la sélection), `EDITING_IN_3D_VIEW_ENABLED`, et ainsi de suite. Ces valeurs sont recopiées dans l'objet à sa création (`PlanController.createWall` et `createRoom`), puis font partie de son état.

À décider : `basePlanLocked`, `Level.viewable`, `observerCameraElevationAdjusted`, réglages photo/vidéo, `time`/`lens` des caméras. SH3D les persiste et en marque certains comme modifiant le document.

## 21. Objets créés par les contrôleurs

- **Tracé** : `WallDrawingState`, `RoomDrawingState`, `PolylineDrawingState` et `DimensionLineDrawingState` (`PlanController`) appellent `createWall`/`createRoom`/`createPolyline`/`createDimensionLine`. Ces méthodes **ajoutent l'objet au home** dès le premier segment, le modifient à chaque mouvement de souris et le suppriment sur Escape, ou à la validation si une pièce a moins de 3 points. L'edit n'est posté qu'à la fin.
- **Propriétés posées après l'`ADD`** : jonctions des murs dans `createWall`, `ceilingVisible` dans `createAndSelectRoom`.
- **Glisser-déposer depuis le catalogue** (`DragAndDropState`) : simple retour visuel (`setDraggedItemsFeedback`), sans mutation du modèle.
- **Glisser-dupliquer** : ajoute des copies pendant le geste (`sh3d-plugin-api.md`).
- **Mutations hors gestes** : les caméras mémorisées sont créées par `HomeController3D.storeCamera` (via `duplicate()`), les caméras du chemin vidéo par `VideoPanel.recordCameraLocation`. Aucun undo dans les deux cas. Les états de visibilité des niveaux et du visiteur relèvent des cascades du §11.

---

## Inconnues

- **Dialogues de modification** (`HomeFurnitureController`, `WallController`, `RoomController`…) : l'ordre exact des setters n'a pas été audité. Par exemple, le dialogue de meuble restaure `boundToWall` après avoir déplacé la porte. D'éventuels états intermédiaires visibles par les écouteurs restent possibles.
- **`*_IN_PLAN` après une opération distante** : on n'a pas vérifié si le calcul par `getView().getPieceOfFurnitureSizeInPlan` est synchrone dans tous les cas (modèle 3D pas encore chargé, `ModelManager`), ni si deux machines obtiennent des valeurs identiques au flottant près.
- **Rejouer la géométrie d'un groupe** : l'idempotence de « enfants puis groupe » est déduite de la lecture (no-op si la valeur est égale). Elle n'est pas testée, notamment pour `setWidth/Depth/Height`, dont les enfants n'émettent pas `*_IN_PLAN` directement.
- **Ordre des collections dont les événements n'ont pas d'index** (`walls`, `dimensionLines`, `labels`, `polylines` ; `addPolyline(p, index)` insère pourtant à un index) : non vérifié si l'ordre a un effet visible (superposition dans le plan).
- **`PatternsCatalog`** : non vérifié s'il peut différer d'une installation à l'autre (motif introuvable → ignoré par `HomeXMLHandler`).
- **Propriétés personnalisées posées par d'autres plugins** : leur nature (document ou vue) est inconnue par construction.
- **`HomeTexture.fittingArea`** : aucun appelant de `setFittingArea` dans SH3D 7.6.1. On ne sait pas si SH3D JS ou Online s'en servent.
- **Classes du package `io`** (`HomeXMLHandler`, `DefaultHomeInputStream`) : seuls les points cités ont été lus. D'autres corrections silencieuses au chargement sont possibles.
