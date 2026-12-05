# Sweet Home 3D : faits sur l'API plugin et le modèle (base pour l'édition temps réel)

Recherche du 2026-12-05. Sources primaires uniquement. Sources du code : archive officielle `SweetHome3D-7.6.1-src.zip` (SourceForge, `SweetHome3D-source/SweetHome3D-7.6.1-src/`, publiée le 2026-10-20). Les chemins `src/...` ci-dessous sont relatifs à cette archive. « inféré » = déduit, non lu tel quel.

Les packages `model`, `plugin`, `viewcontroller` et `io` de 7.5 et de 7.6.1 sont identiques, à l'en-tête de copyright près (diff des deux archives source). Tout ce qui suit vaut donc aussi pour 7.5.

## Résumé des faits clés

1. **Version** : la dernière version est la 7.6.1 (SourceForge, 2026-10-20), sans changement d'API par rapport à 7.5 (2024-08-21). `Home.CURRENT_VERSION = 7400` : valeur identique en 7.5, qui suggère un format inchangé depuis 7.4 (inféré) (`src/com/eteks/sweethome3d/model/Home.java`).
2. **Une instance de `Plugin` par home ouvert et par plugin.** Elle est créée au moment où la fenêtre du home est construite. `init()` (depuis 6.0) est appelé à ce moment, sans action de l'utilisateur. `destroy()` est appelé quand le home est retiré de l'application (`PluginManager.getPlugins`).
3. **Chargement des classes** : un `URLClassLoader` par plugin, avec comme parent le chargeur de classes de SH3D (délégation au parent d'abord). Il ne gère pas les jars imbriqués : les dépendances doivent être « shadées » à la racine du `.sh3p` (`PluginManager.loadPlugins`).
4. **Threading** : « Sweet Home 3D model isn't thread safe […] All modifications […] should be done in the Event Dispatch Thread » ([Plugin developer guide](https://www.sweethome3d.com/pluginDeveloperGuide.jsp)). Les listeners sont appelés de façon synchrone, dans le thread qui fait la mutation (`CollectionChangeSupport.fireCollectionChanged`).
5. **Notifications** : `Home` expose 7 `CollectionListener` (levels, furniture, rooms, walls, polylines, dimensionLines, labels), plus `SelectionListener` et `PropertyChangeListener`. Chaque `HomeObject` envoie des `PropertyChangeEvent` qui portent l'ancienne et la nouvelle valeur. `Home` ne relaie **pas** les changements de propriétés de ses objets : il faut s'abonner objet par objet, y compris aux enfants des groupes.
6. **Les glisser-déposer modifient le modèle à chaque mouvement de souris** (X/Y, angle…). L'`UndoableEdit` n'est posté qu'au relâchement. Escape remet les valeurs par des setters directs, sans aucun edit. Les murs en cours de dessin sont ajoutés au home dès le début, puis supprimés si l'utilisateur annule (`PlanController.SelectionMoveState`, `WallDrawingState`). `PlanController.Property.MODIFICATION_STATE` indique qu'une interaction est en cours.
7. **Identité** : `HomeObject.getId()` existe depuis 6.4. L'id vaut `<préfixe>-<UUID aléatoire>`. Il est persisté dans `Home.xml` (attribut `id`) et dans l'entrée sérialisée `Home`. Tous les types ont des constructeurs `(String id, …)` publics depuis 6.4. `clone()` garde l'id, `duplicate()` en crée un nouveau. Le copier-coller crée de nouveaux ids. Un undo de suppression ré-ajoute **la même instance**, avec le même id.
8. **Objets sans id stable** : les fichiers enregistrés avant 6.4 (ou un `Home.xml` sans `id`) reçoivent un nouvel UUID aléatoire **à chaque ouverture** (`HomeObject.readObjectNoData`). Les ids ne sont stables qu'une fois le fichier réenregistré avec une version ≥ 6.4. Compass, environnement et caméras ont des ids fixes (`compass-homeCompass`…). `Home` lui-même n'est pas un `HomeObject` et n'a pas d'id.
9. **Undo/redo** : `getUndoableEditSupport()` est le support partagé par tous les contrôleurs du home. Un `UndoableEditListener` voit tous les edits postés, mais les classes d'edit sont opaques (88 classes `private static` + `LocalizedUndoableEdit` package-private, dans `viewcontroller`). `HomeController.undo()` et `redo()` passent directement par un `UndoManager` privé : **aucun événement d'undo/redo** n'est émis côté `UndoableEditSupport`. Seuls les événements du modèle les révèlent.
10. **Muter le modèle** : un setter direct contourne l'undo (le guide demande de poster un `UndoableEdit`). `Home.addWall`, `addRoom`, `addPieceOfFurniture`… **forcent le niveau** de l'objet à `home.getSelectedLevel()`. Il faut le corriger ensuite avec `setLevel`, comme le fait le code interne.
11. **Contenus** : `Content` est seulement `openStream()` + `Serializable`. Un modèle multi-parties (OBJ+MTL+textures) est une `URLContent` `jar:` qui pointe vers une entrée d'un zip. Ses fichiers « frères » du même dossier font partie du modèle. Le `.sh3d` stocke les contenus sous des entrées numérotées (`0`, `1/model.obj`…). Ces numéros ne sont pas stables d'un enregistrement à l'autre. Le fichier contient aussi une entrée `ContentDigests` (SHA-1 en Base64).
12. **(Dé)sérialisation** : tous les objets du modèle sont `Serializable`, mais une `URLContent` sérialise une URL locale (fichier temporaire), donc non portable. `HomeXMLExporter` expose des méthodes `protected` par type (`writeWall`, `writePieceOfFurniture`…), mais il est dans `io`, qui n'est **pas** une API garantie pour les plugins (guide développeur).
13. **Compatibilité de fichier** : une version plus ancienne ouvre un fichier plus récent en l'avertissant que les informations ajoutées « won't appear … and could be lost if this home is saved » (`viewcontroller/package.properties`, `moreRecentVersionHome`). L'enregistrement par-dessus le fichier demande confirmation.
14. **Collaboration existante** : aucune. Le créateur a écrit en 2017 : « such a feature doesn't exist » ([forum](https://www.sweethome3d.com/support/forum/printthread_thread,7642_printall,yes)). Aucun plugin de collaboration ne figure sur la [page des plugins](https://www.sweethome3d.com/plugins/).
15. **Licence** : GPL v2 ou ultérieure (`LICENSE.TXT`). Le copyright appartient à Space Mushrooms depuis 7.5.

---

## 1. Version, date, Java

- **Dernière version : 7.6.1.** Dossiers `SweetHome3D-7.6.1` et `SweetHome3D-7.6.1-src` sur SourceForge, datés du 2026-10-20 ([listing](https://sourceforge.net/projects/sweethome3d/files/SweetHome3D-source/)). `build.xml` contient `<property name="version" value="7.6.1"/>`. Le [README de la release](https://sourceforge.net/projects/sweethome3d/files/SweetHome3D/SweetHome3D-7.6.1/README.TXT/download) ne liste que deux installeurs : Windows (« bundled with private Java and OpenJDK runtimes ») et macOS (Intel 10.9 à 26, ARM 11 à 26). La 7.6.1 n'a **pas** de livrable Linux, JAR ni portable.
- **Le site officiel est en retard sur SourceForge** : [history](https://www.sweethome3d.com/history/) s'arrête à 7.5.2 (2024-08-29) et [download](https://www.sweethome3d.com/download.jsp) propose 7.5 (« Last update: May 5, 2025 »). La version Mac App Store est notée « 7.5.17 ». Le changement de propriétaire est daté de la 7.5 : « Changed copyright notices after Space Mushrooms taking over Sweet Home 3D project » (history).
- **Java** :
  - Les sources sont « compatible with Java SE 5 » (README). `build.xml` compile en `source/target 1.5` avec un JDK ≤ 8, sinon en **1.8**.
  - Runtimes embarqués d'après `build.xml` 7.6.1 : JRE 1.8.0_202 (Windows x86, Linux), Zulu 11 (Windows x64), Zulu 15 (macOS x86_64/arm64). Cela correspond à l'historique : 6.5 « Replaced Oracle JRE 8u202 … by Azul OpenJDK 11.0.10 under Windows 64 bit and Azul OpenJDK 15.0.2 under Mac OS X ≥ 10.9 », 7.1 « Azul OpenJDK 11.0.18 / 15.0.10 ».
  - Le guide développeur demande de cibler Java 5 si possible, « try to target at least Java 1.8 » sinon, et de renseigner `javaMinimumVersion`.
  - Inféré : le plus petit dénominateur commun des runtimes embarqués est **Java 8**. Un plugin compilé au-delà de Java 8 est ignoré sous Win32 ou Linux 7.5. `java.net.http` (Java 11+) n'est pas disponible sous Java 8.
- **Versions encore répandues (indices)** :
  - Debian : trixie/forky/sid 7.5, bookworm 7.0.2, bullseye 6.4.2, buster 6.1.2 ([sources.debian.org](https://sources.debian.org/api/src/sweethome3d/)).
  - Flathub : 7.5.
  - Le site officiel propose toujours 7.5.
  - Inféré : sous Linux, 7.5 et versions antérieures sont la norme, puisque la 7.6.1 n'a pas de livrable Linux.
- **Javadoc en ligne** : générée pour 7.5 ([Plugin.html](https://www.sweethome3d.com/javadoc/com/eteks/sweethome3d/plugin/Plugin.html)).

## 2. Mécanisme de plugin

### API `com.eteks.sweethome3d.plugin.Plugin` (`src/com/eteks/sweethome3d/plugin/Plugin.java`)

`public abstract class Plugin`. Les plugins existent depuis 1.5 (javadoc de la classe ; history 1.5 : « Developed a plug-in architecture »).

| Méthode | Depuis | Note |
|---|---|---|
| `final ClassLoader getPluginClassLoader()` | 1.5 | chargeur propre au plugin |
| `final String getName()`, `getDescription()`, `getVersion()`, `getLicense()` ; `String getProvider()` | 1.5 | lus depuis `ApplicationPlugin.properties` |
| `final UserPreferences getUserPreferences()` | 1.5 | |
| `final Home getHome()` | 1.5 | le home de *cette* instance |
| `HomeController getHomeController()` | 3.5 | non final |
| `final UndoableEditSupport getUndoableEditSupport()` | 1.5 | celui du `HomeController` |
| `void init()` | 6.0 | appelée une fois, après l'injection des propriétés |
| `void destroy()` | 1.5 | « called when the home referenced by this plug-in will be deleted » |
| `abstract PluginAction[] getActions()` | 1.5 | |

`PluginAction` (`plugin/PluginAction.java`) :
- `enum Property {NAME, SHORT_DESCRIPTION, SMALL_ICON, MNEMONIC, TOOL_BAR, MENU, ENABLED}`
- `execute()` est abstraite. Elle est encapsulée dans un `ActionAdapter` Swing (`swing/HomePane.createPluginActions`).

### Empaquetage `.sh3p`

Un `.sh3p` est un zip ou jar. Il contient à la racine, ou dans un sous-dossier, une famille de fichiers `ApplicationPlugin.properties` (localisables via `ResourceBundle`).

- Clés **obligatoires** : `name`, `class`, `description`, `version`, `license`, `provider`, `applicationMinimumVersion`, `javaMinimumVersion`.
- Clé **optionnelle** : `id`, qui sert à la vérification des mises à jour.

Source : javadoc `Plugin`, constantes de `PluginManager`. Contrôles faits au chargement (`PluginManager.readPlugin` / `getPluginClass`) :
- La version Java est comparée à `javaMinimumVersion`. La version de l'application est comparée sur ses deux premiers chiffres, dérivés de `Home.CURRENT_VERSION`.
- La classe doit être publique, non abstraite, sous-classe de `Plugin`, avec un constructeur public sans argument.
- Les erreurs sont écrites sur `System.err` et le plugin est ignoré.
- Si deux plugins portent le **même `name`**, seul le premier est gardé. Les fichiers sont parcourus par ordre de version décroissant (`Arrays.sort(…, reverseOrder(getFileVersionComparator()))`).

### Emplacement d'installation

Sous-dossier `plugins` des dossiers d'application (`SweetHome3D.getPluginManager`, `APPLICATION_PLUGINS_SUB_FOLDER = "plugins"`) :

| Système | Dossier |
|---|---|
| Windows | `%USERPROFILE%\Application Data\eTeks\Sweet Home 3D\plugins` (en pratique `AppData\Roaming\…`) |
| macOS | `~/Library/Application Support/eTeks/Sweet Home 3D/plugins` |
| Unix | `~/.eteks/sweethome3d/plugins` |

Sources : `tools/OperatingSystem.getDefaultApplicationFolder` et `OperatingSystem.properties`, confirmés par le [guide](https://www.sweethome3d.com/pluginDeveloperGuide.jsp).
- Les dossiers sont surchargeables par les propriétés système `com.eteks.sweethome3d.applicationFolders` et `com.eteks.sweethome3d.preferencesFolder` (javadoc de `SweetHome3D`).
- Installation par double-clic, ou `SweetHome3D plugin.sh3p` (guide).
- Les plugins **ne sont pris en compte qu'au lancement suivant** (`PluginManager.addPlugin` : « available at next application start »).
- **Mac App Store (sandbox)** : un plugin ne peut écrire que sous `~/Library/Containers/com.eteks.sweethome3d.SweetHome3D/Data` (Puybaret, [2023](https://www.sweethome3d.com/support/forum/printpost_post,57309), [2020](https://www.sweethome3d.com/support/forum/printpost_post,47769)). YafaRay « doesn't work with the Mac App Store version 7.0.1 and above for security reasons » ([2022](https://www.sweethome3d.com/support/forum/printpost_post,53372)).

### Chargement des classes

- `PluginManager.loadPlugins` crée `new URLClassLoader(new URL[]{pluginUrl}, getClass().getClassLoader())`, soit un chargeur **par entrée `ApplicationPlugin.properties`** trouvée.
- Délégation standard au parent d'abord : une classe présente dans SH3D gagne toujours.
- Bibliothèques fournies par SH3D (`lib/`) : Java3D (`j3dcore`, `j3dutils`, `vecmath`), iText 2.1.7, FreeHEP SVG, Batik svgpathparser, Sunflow, JMF, jeksparser. **Aucune bibliothèque JSON ni WebSocket.** Inféré : il y a peu de risque de conflit de versions pour une bibliothèque JSON ou WebSocket shadée, à condition de relocaliser ses packages pour éviter toute collision avec un autre plugin, puisque chaque plugin a son propre chargeur.
- Un `URLClassLoader` sur un zip ne lit pas les jars imbriqués. Les dépendances doivent donc être aplaties (« fat jar »).
- Inféré, non vérifié : un `Class-Path` dans le manifeste serait résolu par `URLClassLoader` relativement au dossier `plugins`.

### Cycle de vie

- `HomeFrameController` crée un `HomePluginController` (`HomeFrameController.java:74`).
- Le constructeur de `HomePane` appelle `((HomePluginController)controller).getPlugins()` (`swing/HomePane.java:285`), puis `PluginManager.getPlugins(...)` :
  - si le home n'est pas encore dans `homePlugins`, il instancie **une instance par plugin pour ce home** ;
  - il injecte les propriétés, puis appelle `init()` sur chaque instance ;
  - il ajoute un `HomesListener` qui appelle `destroy()` sur chaque instance quand l'application émet `DELETE` pour ce home (fermeture de fenêtre).
- `getActions()` est appelée une fois, juste après.
- Plusieurs homes ouverts = plusieurs instances indépendantes. Les champs statiques sont partagés, car le chargeur de classes l'est : il est créé une fois par fichier au démarrage.
- **Exécuter du code à l'ouverture d'un home** : oui, via `init()` (≥ 6.0) ou le constructeur. Le `HomePane` est créé sur l'`ADD` du home dans l'application (`SweetHome3D.java:437-453`), après la lecture complète du fichier (`HomeController.addHomeToApplication`). Le home est donc déjà chargé quand `init()` s'exécute.
- **Piège (inféré)** : `init()` et `getActions()` s'exécutent *pendant* `HomeController.getView()` → `createHomeView`. `homeView` est encore `null` à ce moment (`HomeController.java:373-376`). Appeler `getHomeController().getView()` dans `init()` provoquerait la création d'une seconde vue. Il faut différer avec `EventQueue.invokeLater`.

## 3. Notifications de changement du modèle

### Écouteurs sur `Home` (`model/Home.java`)

| Mécanisme | Depuis | Index dans l'événement |
|---|---|---|
| `addLevelsListener(CollectionListener<Level>)` | 3.4 | oui (ordre d'élévation) |
| `addFurnitureListener(CollectionListener<HomePieceOfFurniture>)` | 1.x | oui pour le premier niveau ; **-1 pour un ajout ou une suppression dans un groupe** (sans indiquer le groupe) |
| `addRoomsListener` | 1.x | oui |
| `addWallsListener` | 1.x | non (`getWalls()` est une `Collection`) |
| `addPolylinesListener` | 5.0 | non |
| `addDimensionLinesListener` | 1.x | non |
| `addLabelsListener` | 1.x | non |
| `addSelectionListener(SelectionListener)` | 1.x | `SelectionEvent.getOldSelectedItems()` / `getSelectedItems()` |
| `addPropertyChangeListener(Home.Property, …)` | 1.x | |
| `addPropertyChangeListener(String, …)` | 6.4 | propriétés personnalisées du home |

- `CollectionEvent<T>` : `getItem()`, `getIndex()`, `getType()` (`ADD`/`DELETE`). Aucun type « update ».
- Il n'y a **pas** de collection pour la boussole, les caméras, l'environnement ni l'impression. Ces objets sont des champs du home, notifiés par leurs propres événements ou par `Home.Property`.
- `Home.Property` : `NAME, MODIFIED, FURNITURE_SORTED_PROPERTY, FURNITURE_DESCENDING_SORTED, FURNITURE_VISIBLE_PROPERTIES, BACKGROUND_IMAGE, CAMERA, PRINT, BASE_PLAN_LOCKED, STORED_CAMERAS, RECOVERED, REPAIRED, SELECTED_LEVEL, ALL_LEVELS_SELECTION, FURNITURE_ADDITIONAL_PROPERTIES`.

### Événements par objet

Depuis 6.4, le `PropertyChangeSupport` vit dans `HomeObject`. Le nom de propriété est `Enum.name()`, et l'événement porte l'ancienne et la nouvelle valeur.

| Classe | `Property` |
|---|---|
| `Wall` | X_START, Y_START, X_END, Y_END, ARC_EXTENT, WALL_AT_START, WALL_AT_END, THICKNESS, HEIGHT, HEIGHT_AT_END, LEFT_SIDE_COLOR/TEXTURE/SHININESS/BASEBOARD, RIGHT_SIDE_COLOR/TEXTURE/SHININESS/BASEBOARD, PATTERN, TOP_COLOR, LEVEL |
| `Room` | NAME, NAME_X_OFFSET, NAME_Y_OFFSET, NAME_STYLE, NAME_ANGLE, POINTS, AREA_VISIBLE, AREA_X/Y_OFFSET, AREA_STYLE, AREA_ANGLE, FLOOR_COLOR/TEXTURE/VISIBLE/SHININESS, CEILING_COLOR/TEXTURE/VISIBLE/SHININESS, CEILING_FLAT, LEVEL |
| `HomePieceOfFurniture` | CATALOG_ID, NAME, NAME_VISIBLE, NAME_X/Y_OFFSET, NAME_STYLE, NAME_ANGLE, DESCRIPTION, INFORMATION, CREATOR, LICENSE, PRICE, VALUE_ADDED_TAX_PERCENTAGE, CURRENCY, ICON, PLAN_ICON, MODEL, WIDTH, WIDTH_IN_PLAN, DEPTH, DEPTH_IN_PLAN, HEIGHT, HEIGHT_IN_PLAN, COLOR, TEXTURE, MODEL_MATERIALS, MODEL_TRANSFORMATIONS, STAIRCASE_CUT_OUT_SHAPE, SHININESS, VISIBLE, X, Y, ELEVATION, ANGLE, PITCH, ROLL, MODEL_ROTATION, MODEL_FLAGS, MODEL_MIRRORED, BACK_FACE_SHOWN (dépr.), MOVABLE, LEVEL |
| `HomeDoorOrWindow` (+ pièce) | WALL_THICKNESS, WALL_DISTANCE, WALL_WIDTH, WALL_LEFT, WALL_HEIGHT, WALL_TOP, SASHES, CUT_OUT_SHAPE, WALL_CUT_OUT_ON_BOTH_SIDES, WIDTH_DEPTH_DEFORMABLE, BOUND_TO_WALL |
| `HomeLight` | POWER, LIGHT_SOURCES, LIGHT_SOURCE_MATERIAL_NAMES |
| `HomeShelfUnit` (7.2) | SHELF_ELEVATIONS, SHELF_BOXES |
| `Level` | NAME, ELEVATION, HEIGHT, FLOOR_THICKNESS, BACKGROUND_IMAGE, VISIBLE, VIEWABLE, ELEVATION_INDEX |
| `Polyline` | POINTS, THICKNESS, CAP_STYLE, JOIN_STYLE, DASH_STYLE, DASH_OFFSET, DASH_PATTERN, START/END_ARROW_STYLE, CLOSED_PATH, COLOR, LEVEL, ELEVATION, VISIBLE_IN_3D |
| `DimensionLine` | X_START, Y_START, ELEVATION_START, X_END, Y_END, ELEVATION_END, OFFSET, END_MARK_SIZE, PITCH, LENGTH_STYLE, COLOR, VISIBLE_IN_3D, LEVEL |
| `Label` | TEXT, X, Y, ELEVATION, STYLE, COLOR, OUTLINE_COLOR, ANGLE, PITCH, LEVEL |
| `Compass` | X, Y, DIAMETER, VISIBLE, NORTH_DIRECTION, LATITUDE, LONGITUDE, TIME_ZONE |
| `Camera` | NAME, X, Y, Z, YAW, PITCH, FIELD_OF_VIEW, TIME, LENS, RENDERER |
| `ObserverCamera` (+ caméra) | WIDTH, DEPTH, HEIGHT |
| `HomeEnvironment` | OBSERVER_CAMERA_ELEVATION_ADJUSTED, GROUND_COLOR, GROUND_TEXTURE, BACKGROUND_IMAGE_VISIBLE_ON_GROUND_3D, SKY_COLOR, SKY_TEXTURE, LIGHT_COLOR, CEILING_LIGHT_COLOR, WALLS_ALPHA, DRAWING_MODE, SUBPART_SIZE_UNDER_LIGHT, ALL_LEVELS_VISIBLE, PHOTO_WIDTH/HEIGHT/ASPECT_RATIO/QUALITY, VIDEO_WIDTH/ASPECT_RATIO/QUALITY/SPEED/FRAME_RATE, VIDEO_CAMERA_PATH |

- Les propriétés personnalisées (`HomeObject.setProperty`) émettent un événement dont le **nom est celui de la propriété**, sur le même support.
- Valeurs anciennes et nouvelles :
  - `java.beans.PropertyChangeSupport` n'émet rien si les deux valeurs sont égales et non nulles.
  - Les références (`WALL_AT_START`, `LEVEL`) sont livrées comme objets du modèle, pas comme ids.
  - Les tableaux (`POINTS`) sont livrés comme tableaux : `Room.updatePoints` passe l'ancien tableau et le nouveau.
- Les objets « valeur » sont immuables (aucun setter) : `HomeTexture` (sauf exception ci-dessous), `HomeMaterial`, `TextStyle`, `Baseboard`, `BackgroundImage`, `HomePrint`, `Sash`, `LightSource`, `Transformation`. Ils sont remplacés en bloc et l'objet parent émet l'événement.

### Lacunes : setters publics qui n'émettent **pas** d'événement

Repérées par analyse de tous les `public void set*` des classes du modèle.
- `HomePieceOfFurniture.setModelSize(Long)` (5.5), `setModelCenteredAtOrigin(boolean)` (5.5).
- `HomeTexture.setFittingArea(boolean)` (7.0) : c'est le seul objet « valeur » mutable, et il ne notifie rien.
- `Home.setVisualProperty` (déprécié depuis 5.2), `Home.setVersion`. `Home.wallHeight` est `final`.
- `HomeFurnitureGroup.setIcon/setModel/setModelFlags/setStaircaseCutOutShape/…` lèvent `IllegalStateException`.
- `Wall.setWallAtStart/End(Wall)`, `Room/Polyline.setPoints`, `Camera.setCamera` **émettent bien** des événements, via des méthodes privées ou par délégation.
- `Home.deleteWall` remet à `null` le `wallAtStart`/`wallAtEnd` des **autres** murs (événements sur ces murs), mais pas ceux du mur supprimé.

### Glisser-déposer : événements continus

Dans `viewcontroller/PlanController.java` :
- `SelectionMoveState.moveMouse` appelle `moveItems(...)` à chaque mouvement, ce qui déclenche les setters (événements X/Y, ou X_START… pour les murs). `releaseMouse` poste `postItemsMove` / `postPieceOfFurnitureMove`, mais **pas d'edit si l'élément déplacé est une `Camera`**. `escape()` restaure les valeurs par setters directs.
- Le même schéma s'applique à `PieceOfFurnitureRotationState` (`setAngle` à chaque mouvement, `postPieceOfFurnitureRotation` au relâchement) et, d'après le code, aux autres états de redimensionnement (`WallResizeState`, `PieceOfFurnitureResizeState`, `RoomResizeState`…).
- `WallDrawingState` crée le mur avec `createWall` → `home.addWall` (événement `ADD`) dès le début du tracé, appelle `setXEnd`/`setYEnd` à chaque mouvement, et `home.deleteWall` sur Escape. Les edits ne sont postés (`postCreateWalls`) qu'à la fin.
- Le glisser-dupliquer (Alt) ajoute les copies au home en cours de geste, et les supprime sur Escape.
- `PlanController.isModificationState()` vaut `true` dans tous ces états. Le passage est notifié par `PlanController.addPropertyChangeListener(Property.MODIFICATION_STATE, …)`.
- Les caméras de la vue 3D (`HomeController3D`) sont modifiées en continu pendant la navigation, sans **aucun** `postEdit` (0 occurrence dans `HomeController3D.java`).

### Groupes

- `Home.getFurniture()` ne renvoie que le premier niveau. `HomeFurnitureGroup.getAllFurniture()` renvoie toute la hiérarchie, et `Home.getHomeObjects()` (6.4) aplatit tout.
- Les enfants d'un groupe émettent leurs propres événements.
- `HomeFurnitureGroup.setX/setY/setAngle` propagent la modification à chaque enfant (événements X/Y/ANGLE sur les enfants), puis au groupe.
- Un `LocationAndSizeChangeListener` interne recalcule la position et la taille du groupe quand un enfant change (X, Y, ELEVATION, ANGLE, *_IN_PLAN).
- `setColor` et `setTexture` d'un groupe sont relayés aux enfants. Le groupe lui-même n'émet pas COLOR/TEXTURE, car il renvoie `null`.
- `setLevel` est propagé aux enfants.
- **Grouper** (`FurnitureController.doGroupFurniture`) = `DELETE` des pièces + `ADD` du groupe, qui contient **les mêmes instances** (mêmes ids). Dégrouper fait l'inverse.
- `Home.addPieceOfFurnitureToGroup` émet `ADD` avec un index de -1.

## 4. Identité et propriétés personnalisées

- `HomeObject` est apparu en 5.3 (« let developers manage their own properties on home objects », history 5.3). Les ids datent de 6.4 (« Added IDs to home objects which may be modified », history 6.4 ; `@since 6.4` sur `getId`, `createId` et les constructeurs `(String id, …)`).
- Génération : `createId(prefix)` renvoie `prefix + "-" + UUID.randomUUID()`. Préfixes : `wall`, `room`, `pieceOfFurniture`, `doorOrWindow`, `light`, `shelfUnit`, `furnitureGroup`, `level`, `polyline`, `dimensionLine`, `label`, `compass`, `camera`, `observerCamera`, `environment`. `getId()` est `final` et il n'y a pas de setter.
- Ids fixes des objets propres au home : `camera-homeTopCamera`, `observerCamera-homeObserverCamera`, `environment-homeEnvironment`, `compass-homeCompass`. Ils sont réimposés à la lecture des fichiers de version < 6400 (`Home.readObject`).
- Persistance :
  - `HomeXMLExporter` écrit `id` sur camera, level, pieceOfFurniture, wall, room, polyline, dimensionLine, label (`io/HomeXMLExporter.java:316-761`).
  - `HomeXMLHandler` relit l'`id` et appelle le constructeur avec id ; sans `id`, un nouvel id est généré.
  - L'entrée sérialisée `Home` conserve le champ `id`.
  - Pour un fichier antérieur à 5.3 ou 6.4, `readObjectNoData` génère un id aléatoire **à chaque lecture**.
- Comportement des opérations :

| Opération | Effet sur l'id |
|---|---|
| `clone()` | garde l'id (javadoc `HomeObject.clone`) ; remet `level` à `null` pour Wall, Room, Piece, Polyline, DimensionLine, Label ; `Wall.clone` remet aussi `wallAtStart/End` à `null` |
| `duplicate()` (6.4) | nouvel id avec le même préfixe ; récursif pour les groupes (`HomeFurnitureGroup.duplicate`) |
| `Wall.duplicate(List)` / `Wall.clone(List)` | reconstruisent les jonctions à l'intérieur de la liste |
| Copier/coller, glisser | `HomeTransferableList` appelle `Home.duplicate(items)` à la copie **et** à chaque `getTransferData`, donc nouveaux ids ; `Home.duplicate` préserve les jonctions entre murs copiés |
| Dupliquer pendant un glisser | `Home.duplicate` (`PlanController.java:9943`) |
| Undo d'une suppression | ré-ajoute les **mêmes instances** (`PlanController.doAddWalls`, `FurnitureController.doAddFurniture`) : même id, jonctions et niveau restaurés |
| `Home.clone()` (2.3) | copie profonde, ids conservés, niveaux remappés vers les niveaux clonés (`Home.copyHomeData`) |

- Propriétés personnalisées : `getProperty/setProperty(String,String)`, `getPropertyNames()` (5.3), `setProperty(String,Object)` / `getContentProperty` / `isContentProperty` (7.2 ; valeur `String` ou `Content` seulement), et `Home.getProperty/setProperty` (5.2, String seulement).
  - Elles **émettent** un `PropertyChangeEvent` (nom = nom de la propriété).
  - Elles sont persistées dans `Home.xml` (`<property name value type="STRING|CONTENT">`, DTD de `HomeXMLHandler`) et par la sérialisation.
  - `clone()` les copie.
  - Le javadoc recommande de ne pas utiliser de noms entièrement en majuscules.
  - Elles ne passent pas par l'undo.

## 5. Muter le modèle par programme

- **EDT obligatoire** (guide, cité plus haut). Le modèle ne contient aucune synchronisation. L'enregistrement fait d'abord `home.clone()` sur l'EDT, puis écrit le clone dans un thread (`HomeController.java:2583` : « Clone home to save it safely in a threaded task »).
- **Les setters contournent l'undo.** Le guide l'exige : « As soon as you modify a home … you should also post an UndoableEdit … otherwise users won't be able to undo/redo correctly ». Le flag `MODIFIED` est mis à `true` par le listener que `HomeController` attache au support d'undo (`addUndoSupportListener`). Une mutation sans edit ne marque donc pas le home comme modifié (inféré de ce code).
- **Comment les contrôleurs construisent leurs edits** :
  1. ils appliquent la mutation par setters et par `home.add*/delete*` ;
  2. ils postent un `LocalizedUndoableEdit` (package-private, 6.4) dont `undo()`/`redo()` rejouent des méthodes statiques `doXxx` ;
  3. les opérations composites utilisent `undoSupport.beginUpdate()/endUpdate()`, par exemple `PlanController.deleteItems` ou `addItems`.
- Le `UndoableEditSupport` de `HomeController` ignore les `CompoundEdit` non significatifs (`HomeController.java:199-207`).
- **Observer les intentions** : `getUndoableEditSupport().addUndoableEditListener` reçoit chaque edit de premier niveau, avec un `CompoundEdit` unique à `endUpdate`. On n'obtient que `getPresentationName()` / `isSignificant()` : les classes d'edit de `viewcontroller` sont privées (88) ou package-private.
- `HomeController.undo()/redo()` appellent directement `undoManager.undo()/redo()` (`HomeController.java:1458-1495`), un `UndoManager` privé : les listeners du support ne voient rien passer.
- **APIs publiques qui modifient le modèle et postent un edit** (non exhaustif) :
  - `PlanController` : `addItems`, `addWalls`, `addRooms`, `addPolylines`, `addDimensionLines`, `addLabels`, `addFurniture`, `deleteItems`, `moveItems`, `addLevel`, `deleteSelectedLevel`, `joinSelectedWalls` (5.5), `splitSelectedWall`, `flipHorizontally/Vertically` (6.0).
  - `FurnitureController` : `addFurniture(List[, beforePiece 6.3])`, `addFurnitureToGroup`, `deleteFurniture`, `groupSelectedFurniture`, `ungroupSelectedFurniture`.
  - `HomeController` : `paste`, `drop(…, Level, dx, dy, dz)` (7.2), `addFurnitureToGroup` (5.0).
  - Effet de bord : beaucoup de ces méthodes modifient la **sélection** (par exemple `home.setSelectedItems(items)` dans `addItems`) et passent par l'état courant du `PlanController`.
- **Jonctions et niveaux** :
  - `PlanController.addWalls(List<Wall>)` ne fait que `home.addWall` + edit. Les `wallAtStart/End` posés par l'appelant sur les murs fournis sont conservés, mais pas les liens réciproques sur les murs existants. Il faut les poser explicitement, comme `doAddWalls`, qui ajoute puis rejoint dans les deux sens.
  - Chaque `Home.add*` impose `home.getSelectedLevel()` comme niveau. Le code interne rappelle `setLevel(...)` juste après (`doAddWalls`, `doAddFurniture`).
  - `Home.deleteLevel` supprime en cascade tous les objets du niveau, avec un événement `DELETE` pour chacun.
  - `Home.deletePieceOfFurniture` gère les pièces imbriquées dans des groupes. Un groupe ne peut pas devenir vide (`IllegalStateException("Group can't be empty")`).

## 6. Contenus (assets)

- `model/Content` : `InputStream openStream()` + `Serializable`. Implémentations :

| Classe | Package / statut | Rôle |
|---|---|---|
| `URLContent` | `tools`, API publique | `getURL`, `isJAREntry`, `getJAREntryURL`, `getJAREntryName`, `getSize`, `equals` sur l'URL |
| `TemporaryURLContent` | `tools` | fichier temporaire ; `copyToTemporaryURLContent(Content)` |
| `ResourceURLContent` | `tools` | ressource de classe ou de SH3F ; `isMultiPartResource()` |
| `SimpleURLContent` | `tools`, 5.2 | entrée jar sans dépendance à ses voisines |
| `HomeURLContent` | `io`, **package-private** | contenu relu d'un `.sh3d`, sous forme d'URL `jar:file:<copie temporaire du .sh3d>!/N/...` |

- **Modèles multi-parties** :
  - L'assistant d'import réécrit le modèle en OBJ dans un zip temporaire et crée `new TemporaryURLContent(new URL("jar:" + tempZip + "!/" + objFile))` (`swing/ImportedFurnitureWizardStepsPanel.copyToTemporaryOBJContent`). Le MTL et les textures sont des entrées voisines dans ce zip.
  - À l'enregistrement, `DefaultHomeOutputStream.writeZipEntries` copie **toutes** les entrées du zip sous `N/…`. Pour un `HomeURLContent` ou une ressource multi-parties, seules les entrées du même dossier sont copiées.
  - Inféré : pour lire les octets d'un modèle, il faut, si `content instanceof URLContent && isJAREntry()`, ouvrir `getJAREntryURL()` comme un zip et lire toutes les entrées du dossier de `getJAREntryName()`, sinon simplement `openStream()`.
- **Format `.sh3d`** (`io/DefaultHomeOutputStream.writeHome`), un zip qui contient :
  - l'entrée `Home` (Java sérialisé), si `serializedHome` ;
  - l'entrée `Home.xml`, si un `HomeXMLExporter` est fourni ;
  - l'entrée `ContentDigests` (`Name:` / `SHA-1-Digest:` en Base64) ;
  - une entrée par contenu, nommée par un index séquentiel (`savedContentIndex++`) plus un éventuel sous-chemin.
- Détails d'écriture :
  - Les contenus identiques sont dédoublonnés via `ContentDigestManager.equals` (SHA-1 sur les entrées significatives voisines, pour les modèles multi-parties).
  - L'application écrit **les deux** entrées `Home` et `Home.xml`, et relit `Home.xml` en priorité : `new HomeFileRecorder(0, false, prefs, false, /*preferXmlEntry*/ true, true)` (`SweetHome3D.java:200`, `DefaultHomeInputStream.readHome`).
  - Elle enregistre en `INCLUDE_ALL_CONTENT` : les modèles de catalogue sont embarqués aussi.
- Recréer un contenu ailleurs (inféré) : écrire les octets dans un zip ou un fichier local, puis construire `new TemporaryURLContent(new URL("jar:" + zip.toURI().toURL() + "!/" + entry))`, comme l'assistant d'import. `ContentDigestManager` (dans `io`, API non garantie) expose `getContentDigest(Content)` en SHA-1.

## 7. Sérialisation et clonage

- `Home implements Serializable, Cloneable`. `HomeObject implements Serializable, Cloneable`. Les objets « valeur » sont `Serializable`. `serialVersionUID = 1L` partout.
- `Home.writeObject` fixe `version = CURRENT_VERSION` et réécrit certains champs pour la rétrocompatibilité (`KEEP_BACKWARD_COMPATIBLITY`).
- Sérialiser un objet isolé est possible en Java, mais il entraîne tout son graphe : `Wall.wallAtStart/End` → autres murs ; `level` ; contenus. Une `URLContent` sérialise une URL locale, donc non portable (inféré du champ `URL`).
- XML :
  - `HomeXMLExporter extends ObjectXMLExporter<Home>` (apparu en 5.3 avec `Home.xml`) a des méthodes `protected writeWall/writeRoom/writePieceOfFurniture/writeLevel/writeLabel/…` qui prennent un `XMLWriter`.
  - Les références aux niveaux et aux murs passent par `getId(Object)`, rempli dans `writeElement(Home)`. Les noms de contenus passent par `setSavedContentNames` (package-private), et sinon `getExportedContentName` renvoie `null` ou l'URL brute.
  - `HomeXMLHandler` (SAX) construit un `Home` entier. Ses méthodes `protected set*Attributes` sont réutilisables.
  - Inféré : on peut (dé)sérialiser un fragment en l'enveloppant dans `<home>…</home>`, mais c'est du code du package `io`, sans garantie de compatibilité.
- `Home.clone()` est **profond** (meubles, murs avec leurs jonctions, pièces, niveaux, caméras, environnement), ids conservés. Les `clone()` d'objets sont superficiels sur les références : `level` et jonctions remis à `null`, `Content` partagés. `HomeFurnitureGroup.clone()` clone aussi ses enfants.

## 8. Compatibilité selon les versions

| Fonctionnalité | Version (source) |
|---|---|
| Plugins (`Plugin`, `PluginAction`) | 1.5 (history, javadoc) |
| `HomeDoorOrWindow`, `HomeLight` | 1.7 (`@since`) |
| `Home.isBasePlanLocked` | 1.8 |
| `HomeFurnitureGroup`, `Home.clone()` | 2.3 |
| `Compass`, caméras mémorisées, `HomeLight.setPower` | 3.0 |
| `Level`, `Elevatable`, `addLevelsListener`, `setLevel` | 3.4 |
| `Plugin.getHomeController`, `HomePluginController` | 3.5 |
| `HomeMaterial`, `setModelMaterials` | 4.0 |
| `Home.isAllLevelsSelection` | 4.4 |
| `Polyline`, `addPolylinesListener`, `Level.viewable/elevationIndex`, sélection dans un groupe, `addFurnitureToGroup` | 5.0 |
| `Home.get/setProperty` (String) | 5.2 |
| `HomeObject` (propriétés personnalisées), `Home.xml` | 5.3 |
| pitch/roll des meubles, `*InPlan`, `joinSelectedWalls` | 5.5 |
| `Plugin.init()`, `Transformation`, `setModelTransformations`, polylignes 3D, réglages des murs de `HomeDoorOrWindow` | 6.0 |
| **ids** (`getId`, constructeurs avec id, `duplicate()`), `Home.getHomeObjects`, listeners par nom, `LocalizedUndoableEdit` | 6.4 |
| setters des champs catalogue des meubles (`setModel`, `setIcon`, `setCatalogId`…), `setLightSources` | 6.5 |
| `setModelFlags`, `Camera.setRenderer`, `Room.setCeilingFlat`, `HomeTexture.fittingArea` | 7.0 |
| `HomeShelfUnit`, cotes d'élévation et cotes 3D (`DimensionLine` elevation/pitch/color, VISIBLE_IN_3D), propriétés `Content`, `ObjectProperty` | 7.2 |
| `Home.CURRENT_VERSION = 7400` | vérifié en 7.5 et 7.6.1 ; la valeur suggère une introduction en 7.4 (inféré) |

- **Ancien lit récent** : ouverture avec l'avertissement `moreRecentVersionHome`. `confirmSaveNewerHome` prévient que les informations « will be lost » si l'on enregistre (`HomeController.java:379-387, 2578-2580`).
- Inféré : un handler XML plus ancien ignore les attributs et éléments inconnus, car il lit les attributs par nom et teste les balises par `if/else`. La sérialisation Java tolère les champs inconnus quand le `serialVersionUID` est identique.
- Les versions < 5.3 ne lisent que l'entrée `Home`.

## 9. Existant et licence

- **Aucune collaboration en temps réel** dans SH3D :
  - Puybaret, 2017-04-11 : « I wonder which part of the user's guide suggest that it's possible to simultaneously edit a sh3d file, because such a feature doesn't exist. » ([thread 7642](https://www.sweethome3d.com/support/forum/printthread_thread,7642_printall,yes)).
  - Le fil « versioning or collaboration, git for sh3d » (2018) n'a reçu qu'un « +1 », sans réponse officielle ([thread 8786](https://www.sweethome3d.com/support/forum/printthread_thread,8786_printall,yes)).
  - Pour la version Online, les projets d'un compte « peuvent être accédés simultanément depuis plusieurs ordinateurs », mais un compte « est personnel et ne doit pas être partagé » (Puybaret 2022, [thread 11644](https://www.sweethome3d.com/support/forum/printthread_thread,11644_printall,yes)).
  - Aucun plugin de synchronisation ni de collaboration sur la [page officielle des plugins](https://www.sweethome3d.com/plugins/), ni dans les résultats de recherche web.
- **Licence** : « GNU General Public License … either version 2 of the License, or (at your option) any later version » (`LICENSE.TXT`), © 2026 Space Mushrooms.
  - Inféré, et pas un avis juridique : selon la position de la FSF sur les plugins qui partagent l'espace d'adressage ([GPL FAQ](https://www.gnu.org/licenses/gpl-faq.html#GPLPlugins)), un plugin qui étend `Plugin` et appelle le modèle forme une œuvre combinée. Il doit donc être distribué sous une licence compatible GPL.
  - Les bibliothèques embarquées doivent être compatibles avec la GPLv2+, ou avec la GPLv3 si l'on se prévaut du « or later » (cas d'Apache-2.0).

---

## Risques / inconnues

- **Version la plus récente** : 7.6.1 n'apparaît que sur SourceForge. Les pages history et download officielles sont restées à 7.5. Je n'ai trouvé aucune note de version 7.6/7.6.1 au-delà du README SourceForge. Je ne sais pas si une 7.6 a été publiée séparément.
- **Runtimes réellement embarqués** en 7.6.1 : déduits de `build.xml`, pas vérifiés dans les installeurs.
- **Mac App Store / Microsoft Store** : on sait que les plugins tournent sous sandbox macOS avec des écritures restreintes. On ne sait pas si l'accès **réseau sortant** est autorisé (entitlement). Rien n'a été trouvé sur la version Microsoft Store.
- **États de glisser-déposer** : le comportement « mutation à chaque mouvement » a été vérifié dans le code de `SelectionMoveState`, `WallDrawingState` et `PieceOfFurnitureRotationState`. Pour les autres états (resize, élévation, points de pièce, polylignes, cotes, déplacement de la boussole…), c'est inféré du même schéma.
- **Dialogues de modification** (`HomeFurnitureController`, `WallController`…) : non audités en détail. On sait qu'ils appliquent des setters puis postent un edit privé, mais pas si certains champs sont modifiés sans événement.
- **`Class-Path` du manifeste** d'un `.sh3p` : son comportement avec `URLClassLoader` n'a pas été testé.
- **Fragment XML** : la (dé)sérialisation d'un objet isolé via `HomeXMLExporter`/`HomeXMLHandler` n'a pas été testée. C'est de plus une API `io` non garantie.
- **Re-entrance de `getView()` dans `init()`** : déduite de la lecture du code, non testée.
- **SH3D JS / Online / Mobile** : inféré qu'ils ne chargent pas les plugins Java. Un pair qui les utiliserait ne pourrait pas participer.
- **Sémantique d'ordre** : `walls`, `dimensionLines`, `labels` et `polylines` n'exposent pas d'index dans leurs événements. L'ordre de `furniture` et de `rooms` (indexés) a un effet visible (ordre de liste, superposition des sols). Je n'ai pas vérifié l'ordre d'affichage des autres collections.
- **Fichiers antérieurs à 6.4** : les ids sont régénérés à chaque ouverture. Une session partagée doit partir d'un fichier réenregistré avec une version ≥ 6.4, sinon les pairs n'auront pas les mêmes ids (inféré).
