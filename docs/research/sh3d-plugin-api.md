# Sweet Home 3D: facts about the plugin API and the model (basis for realtime editing)

Research of 2026-12-05. Primary sources only. Code sources: official archive `SweetHome3D-7.6.1-src.zip` (SourceForge, `SweetHome3D-source/SweetHome3D-7.6.1-src/`, published on 2026-10-20). The `src/...` paths below are relative to this archive. "inferred" = deduced, not read as such.

The `model`, `plugin`, `viewcontroller` and `io` packages of 7.5 and 7.6.1 are identical, apart from the copyright header (diff of the two source archives). Everything below therefore also holds for 7.5.

## Summary of key facts

1. **Version**: the latest version is 7.6.1 (SourceForge, 2026-10-20), with no API change from 7.5 (2024-08-21). `Home.CURRENT_VERSION = 7400`: same value in 7.5, which suggests a format unchanged since 7.4 (inferred) (`src/com/eteks/sweethome3d/model/Home.java`).
2. **One `Plugin` instance per open home and per plugin.** It is created when the home's window is built. `init()` (since 6.0) is called at that moment, without user action. `destroy()` is called when the home is removed from the application (`PluginManager.getPlugins`).
3. **Class loading**: one `URLClassLoader` per plugin, whose parent is SH3D's class loader (parent-first delegation). It does not handle nested jars: dependencies must be "shaded" at the root of the `.sh3p` (`PluginManager.loadPlugins`).
4. **Threading**: "Sweet Home 3D model isn't thread safe […] All modifications […] should be done in the Event Dispatch Thread" ([Plugin developer guide](https://www.sweethome3d.com/pluginDeveloperGuide.jsp)). Listeners are called synchronously, in the thread that performs the mutation (`CollectionChangeSupport.fireCollectionChanged`).
5. **Notifications**: `Home` exposes 7 `CollectionListener`s (levels, furniture, rooms, walls, polylines, dimensionLines, labels), plus `SelectionListener` and `PropertyChangeListener`. Each `HomeObject` sends `PropertyChangeEvent`s carrying the old and new value. `Home` does **not** relay property changes of its objects: one must subscribe object by object, including to the children of groups.
6. **Drag and drop modifies the model on every mouse move** (X/Y, angle…). The `UndoableEdit` is posted only on release. Escape restores the values through direct setters, without any edit. Walls being drawn are added to the home from the start, then deleted if the user cancels (`PlanController.SelectionMoveState`, `WallDrawingState`). `PlanController.Property.MODIFICATION_STATE` indicates that an interaction is in progress.
7. **Identity**: `HomeObject.getId()` exists since 6.4. The id is `<prefix>-<random UUID>`. It is persisted in `Home.xml` (`id` attribute) and in the serialised `Home` entry. All types have public `(String id, …)` constructors since 6.4. `clone()` keeps the id, `duplicate()` creates a new one. Copy-paste creates new ids. An undo of a deletion re-adds **the same instance**, with the same id.
8. **Objects without a stable id**: files saved before 6.4 (or a `Home.xml` without `id`) receive a new random UUID **on every open** (`HomeObject.readObjectNoData`). Ids are stable only once the file has been resaved with a version ≥ 6.4. Compass, environment and cameras have fixed ids (`compass-homeCompass`…). `Home` itself is not a `HomeObject` and has no id.
9. **Undo/redo**: `getUndoableEditSupport()` is the support shared by all the home's controllers. An `UndoableEditListener` sees all posted edits, but the edit classes are opaque (88 `private static` classes + package-private `LocalizedUndoableEdit`, in `viewcontroller`). `HomeController.undo()` and `redo()` go directly through a private `UndoManager`: **no undo/redo event** is fired on the `UndoableEditSupport` side. Only model events reveal them.
10. **Mutating the model**: a direct setter bypasses undo (the guide asks to post an `UndoableEdit`). `Home.addWall`, `addRoom`, `addPieceOfFurniture`… **force the object's level** to `home.getSelectedLevel()`. It must be corrected afterwards with `setLevel`, as the internal code does.
11. **Contents**: `Content` is only `openStream()` + `Serializable`. A multi-part model (OBJ+MTL+textures) is a `jar:` `URLContent` pointing to an entry of a zip. Its "sibling" files in the same folder are part of the model. The `.sh3d` stores contents under numbered entries (`0`, `1/model.obj`…). These numbers are not stable from one save to the next. The file also contains a `ContentDigests` entry (SHA-1 in Base64).
12. **(De)serialisation**: all model objects are `Serializable`, but a `URLContent` serialises a local URL (temporary file), hence not portable. `HomeXMLExporter` exposes `protected` methods per type (`writeWall`, `writePieceOfFurniture`…), but it lives in `io`, which is **not** a guaranteed API for plugins (developer guide).
13. **File compatibility**: an older version opens a newer file, warning that the added information "won't appear … and could be lost if this home is saved" (`viewcontroller/package.properties`, `moreRecentVersionHome`). Saving over the file asks for confirmation.
14. **Existing collaboration**: none. The creator wrote in 2017: "such a feature doesn't exist" ([forum](https://www.sweethome3d.com/support/forum/printthread_thread,7642_printall,yes)). No collaboration plugin appears on the [plugins page](https://www.sweethome3d.com/plugins/).
15. **Licence**: GPL v2 or later (`LICENSE.TXT`). Copyright belongs to Space Mushrooms since 7.5.

---

## 1. Version, date, Java

- **Latest version: 7.6.1.** Folders `SweetHome3D-7.6.1` and `SweetHome3D-7.6.1-src` on SourceForge, dated 2026-10-20 ([listing](https://sourceforge.net/projects/sweethome3d/files/SweetHome3D-source/)). `build.xml` contains `<property name="version" value="7.6.1"/>`. The [release README](https://sourceforge.net/projects/sweethome3d/files/SweetHome3D/SweetHome3D-7.6.1/README.TXT/download) lists only two installers: Windows ("bundled with private Java and OpenJDK runtimes") and macOS (Intel 10.9 to 26, ARM 11 to 26). 7.6.1 has **no** Linux, JAR or portable deliverable.
- **The official site lags behind SourceForge**: [history](https://www.sweethome3d.com/history/) stops at 7.5.2 (2024-08-29) and [download](https://www.sweethome3d.com/download.jsp) offers 7.5 ("Last update: May 5, 2025"). The Mac App Store version is listed as "7.5.17". The change of owner is dated 7.5: "Changed copyright notices after Space Mushrooms taking over Sweet Home 3D project" (history).
- **Java**:
  - The sources are "compatible with Java SE 5" (README). `build.xml` compiles with `source/target 1.5` with a JDK ≤ 8, otherwise with **1.8**.
  - Bundled runtimes according to `build.xml` 7.6.1: JRE 1.8.0_202 (Windows x86, Linux), Zulu 11 (Windows x64), Zulu 15 (macOS x86_64/arm64). This matches the history: 6.5 "Replaced Oracle JRE 8u202 … by Azul OpenJDK 11.0.10 under Windows 64 bit and Azul OpenJDK 15.0.2 under Mac OS X ≥ 10.9", 7.1 "Azul OpenJDK 11.0.18 / 15.0.10".
  - The developer guide asks to target Java 5 if possible, otherwise to "try to target at least Java 1.8", and to fill in `javaMinimumVersion`.
  - Inferred: the lowest common denominator of the bundled runtimes is **Java 8**. A plugin compiled beyond Java 8 is ignored under Win32 or Linux 7.5. `java.net.http` (Java 11+) is not available under Java 8.
- **Versions still widespread (hints)**:
  - Debian: trixie/forky/sid 7.5, bookworm 7.0.2, bullseye 6.4.2, buster 6.1.2 ([sources.debian.org](https://sources.debian.org/api/src/sweethome3d/)).
  - Flathub: 7.5.
  - The official site still offers 7.5.
  - Inferred: under Linux, 7.5 and earlier versions are the norm, since 7.6.1 has no Linux deliverable.
- **Online javadoc**: generated for 7.5 ([Plugin.html](https://www.sweethome3d.com/javadoc/com/eteks/sweethome3d/plugin/Plugin.html)).

## 2. Plugin mechanism

### `com.eteks.sweethome3d.plugin.Plugin` API (`src/com/eteks/sweethome3d/plugin/Plugin.java`)

`public abstract class Plugin`. Plugins exist since 1.5 (class javadoc; history 1.5: "Developed a plug-in architecture").

| Method | Since | Note |
|---|---|---|
| `final ClassLoader getPluginClassLoader()` | 1.5 | loader specific to the plugin |
| `final String getName()`, `getDescription()`, `getVersion()`, `getLicense()`; `String getProvider()` | 1.5 | read from `ApplicationPlugin.properties` |
| `final UserPreferences getUserPreferences()` | 1.5 | |
| `final Home getHome()` | 1.5 | the home of *this* instance |
| `HomeController getHomeController()` | 3.5 | not final |
| `final UndoableEditSupport getUndoableEditSupport()` | 1.5 | that of the `HomeController` |
| `void init()` | 6.0 | called once, after the properties are injected |
| `void destroy()` | 1.5 | "called when the home referenced by this plug-in will be deleted" |
| `abstract PluginAction[] getActions()` | 1.5 | |

`PluginAction` (`plugin/PluginAction.java`):
- `enum Property {NAME, SHORT_DESCRIPTION, SMALL_ICON, MNEMONIC, TOOL_BAR, MENU, ENABLED}`
- `execute()` is abstract. It is wrapped in a Swing `ActionAdapter` (`swing/HomePane.createPluginActions`).

### `.sh3p` packaging

A `.sh3p` is a zip or jar. It contains, at the root or in a subfolder, a family of `ApplicationPlugin.properties` files (localisable through `ResourceBundle`).

- **Mandatory** keys: `name`, `class`, `description`, `version`, `license`, `provider`, `applicationMinimumVersion`, `javaMinimumVersion`.
- **Optional** key: `id`, used for update checking.

Source: `Plugin` javadoc, `PluginManager` constants. Checks made on load (`PluginManager.readPlugin` / `getPluginClass`):
- The Java version is compared with `javaMinimumVersion`. The application version is compared on its first two digits, derived from `Home.CURRENT_VERSION`.
- The class must be public, non-abstract, a subclass of `Plugin`, with a public no-argument constructor.
- Errors are written to `System.err` and the plugin is ignored.
- If two plugins have the **same `name`**, only the first is kept. Files are scanned in descending version order (`Arrays.sort(…, reverseOrder(getFileVersionComparator()))`).

### Installation location

`plugins` subfolder of the application folders (`SweetHome3D.getPluginManager`, `APPLICATION_PLUGINS_SUB_FOLDER = "plugins"`):

| System | Folder |
|---|---|
| Windows | `%USERPROFILE%\Application Data\eTeks\Sweet Home 3D\plugins` (in practice `AppData\Roaming\…`) |
| macOS | `~/Library/Application Support/eTeks/Sweet Home 3D/plugins` |
| Unix | `~/.eteks/sweethome3d/plugins` |

Sources: `tools/OperatingSystem.getDefaultApplicationFolder` and `OperatingSystem.properties`, confirmed by the [guide](https://www.sweethome3d.com/pluginDeveloperGuide.jsp).
- The folders can be overridden by the system properties `com.eteks.sweethome3d.applicationFolders` and `com.eteks.sweethome3d.preferencesFolder` (`SweetHome3D` javadoc).
- Installation by double-click, or `SweetHome3D plugin.sh3p` (guide).
- Plugins **are taken into account only at the next launch** (`PluginManager.addPlugin`: "available at next application start").
- **Mac App Store (sandbox)**: a plugin can only write under `~/Library/Containers/com.eteks.sweethome3d.SweetHome3D/Data` (Puybaret, [2023](https://www.sweethome3d.com/support/forum/printpost_post,57309), [2020](https://www.sweethome3d.com/support/forum/printpost_post,47769)). YafaRay "doesn't work with the Mac App Store version 7.0.1 and above for security reasons" ([2022](https://www.sweethome3d.com/support/forum/printpost_post,53372)).

### Class loading

- `PluginManager.loadPlugins` creates `new URLClassLoader(new URL[]{pluginUrl}, getClass().getClassLoader())`, i.e. one loader **per `ApplicationPlugin.properties` entry** found.
- Standard parent-first delegation: a class present in SH3D always wins.
- Libraries provided by SH3D (`lib/`): Java3D (`j3dcore`, `j3dutils`, `vecmath`), iText 2.1.7, FreeHEP SVG, Batik svgpathparser, Sunflow, JMF, jeksparser. **No JSON or WebSocket library.** Inferred: there is little risk of version conflict for a shaded JSON or WebSocket library, provided its packages are relocated to avoid any collision with another plugin, since each plugin has its own loader.
- A `URLClassLoader` on a zip does not read nested jars. Dependencies must therefore be flattened ("fat jar").
- Inferred, not verified: a `Class-Path` in the manifest would be resolved by `URLClassLoader` relative to the `plugins` folder.

### Lifecycle

- `HomeFrameController` creates a `HomePluginController` (`HomeFrameController.java:74`).
- The `HomePane` constructor calls `((HomePluginController)controller).getPlugins()` (`swing/HomePane.java:285`), then `PluginManager.getPlugins(...)`:
  - if the home is not yet in `homePlugins`, it instantiates **one instance per plugin for this home**;
  - it injects the properties, then calls `init()` on each instance;
  - it adds a `HomesListener` that calls `destroy()` on each instance when the application fires `DELETE` for this home (window closing).
- `getActions()` is called once, right after.
- Several open homes = several independent instances. Static fields are shared, because the class loader is: it is created once per file at startup.
- **Running code when a home opens**: yes, through `init()` (≥ 6.0) or the constructor. The `HomePane` is created on the home's `ADD` in the application (`SweetHome3D.java:437-453`), after the file has been fully read (`HomeController.addHomeToApplication`). The home is therefore already loaded when `init()` runs.
- **Pitfall (inferred)**: `init()` and `getActions()` run *during* `HomeController.getView()` → `createHomeView`. `homeView` is still `null` at that moment (`HomeController.java:373-376`). Calling `getHomeController().getView()` in `init()` would cause a second view to be created. It must be deferred with `EventQueue.invokeLater`.

## 3. Model change notifications

### Listeners on `Home` (`model/Home.java`)

| Mechanism | Since | Index in the event |
|---|---|---|
| `addLevelsListener(CollectionListener<Level>)` | 3.4 | yes (elevation order) |
| `addFurnitureListener(CollectionListener<HomePieceOfFurniture>)` | 1.x | yes for the top level; **-1 for an addition or deletion inside a group** (without indicating the group) |
| `addRoomsListener` | 1.x | yes |
| `addWallsListener` | 1.x | no (`getWalls()` is a `Collection`) |
| `addPolylinesListener` | 5.0 | no |
| `addDimensionLinesListener` | 1.x | no |
| `addLabelsListener` | 1.x | no |
| `addSelectionListener(SelectionListener)` | 1.x | `SelectionEvent.getOldSelectedItems()` / `getSelectedItems()` |
| `addPropertyChangeListener(Home.Property, …)` | 1.x | |
| `addPropertyChangeListener(String, …)` | 6.4 | custom home properties |

- `CollectionEvent<T>`: `getItem()`, `getIndex()`, `getType()` (`ADD`/`DELETE`). No "update" type.
- There is **no** collection for the compass, cameras, environment or print. These objects are fields of the home, notified by their own events or by `Home.Property`.
- `Home.Property`: `NAME, MODIFIED, FURNITURE_SORTED_PROPERTY, FURNITURE_DESCENDING_SORTED, FURNITURE_VISIBLE_PROPERTIES, BACKGROUND_IMAGE, CAMERA, PRINT, BASE_PLAN_LOCKED, STORED_CAMERAS, RECOVERED, REPAIRED, SELECTED_LEVEL, ALL_LEVELS_SELECTION, FURNITURE_ADDITIONAL_PROPERTIES`.

### Per-object events

Since 6.4, the `PropertyChangeSupport` lives in `HomeObject`. The property name is `Enum.name()`, and the event carries the old and new value.

| Class | `Property` |
|---|---|
| `Wall` | X_START, Y_START, X_END, Y_END, ARC_EXTENT, WALL_AT_START, WALL_AT_END, THICKNESS, HEIGHT, HEIGHT_AT_END, LEFT_SIDE_COLOR/TEXTURE/SHININESS/BASEBOARD, RIGHT_SIDE_COLOR/TEXTURE/SHININESS/BASEBOARD, PATTERN, TOP_COLOR, LEVEL |
| `Room` | NAME, NAME_X_OFFSET, NAME_Y_OFFSET, NAME_STYLE, NAME_ANGLE, POINTS, AREA_VISIBLE, AREA_X/Y_OFFSET, AREA_STYLE, AREA_ANGLE, FLOOR_COLOR/TEXTURE/VISIBLE/SHININESS, CEILING_COLOR/TEXTURE/VISIBLE/SHININESS, CEILING_FLAT, LEVEL |
| `HomePieceOfFurniture` | CATALOG_ID, NAME, NAME_VISIBLE, NAME_X/Y_OFFSET, NAME_STYLE, NAME_ANGLE, DESCRIPTION, INFORMATION, CREATOR, LICENSE, PRICE, VALUE_ADDED_TAX_PERCENTAGE, CURRENCY, ICON, PLAN_ICON, MODEL, WIDTH, WIDTH_IN_PLAN, DEPTH, DEPTH_IN_PLAN, HEIGHT, HEIGHT_IN_PLAN, COLOR, TEXTURE, MODEL_MATERIALS, MODEL_TRANSFORMATIONS, STAIRCASE_CUT_OUT_SHAPE, SHININESS, VISIBLE, X, Y, ELEVATION, ANGLE, PITCH, ROLL, MODEL_ROTATION, MODEL_FLAGS, MODEL_MIRRORED, BACK_FACE_SHOWN (depr.), MOVABLE, LEVEL |
| `HomeDoorOrWindow` (+ piece) | WALL_THICKNESS, WALL_DISTANCE, WALL_WIDTH, WALL_LEFT, WALL_HEIGHT, WALL_TOP, SASHES, CUT_OUT_SHAPE, WALL_CUT_OUT_ON_BOTH_SIDES, WIDTH_DEPTH_DEFORMABLE, BOUND_TO_WALL |
| `HomeLight` | POWER, LIGHT_SOURCES, LIGHT_SOURCE_MATERIAL_NAMES |
| `HomeShelfUnit` (7.2) | SHELF_ELEVATIONS, SHELF_BOXES |
| `Level` | NAME, ELEVATION, HEIGHT, FLOOR_THICKNESS, BACKGROUND_IMAGE, VISIBLE, VIEWABLE, ELEVATION_INDEX |
| `Polyline` | POINTS, THICKNESS, CAP_STYLE, JOIN_STYLE, DASH_STYLE, DASH_OFFSET, DASH_PATTERN, START/END_ARROW_STYLE, CLOSED_PATH, COLOR, LEVEL, ELEVATION, VISIBLE_IN_3D |
| `DimensionLine` | X_START, Y_START, ELEVATION_START, X_END, Y_END, ELEVATION_END, OFFSET, END_MARK_SIZE, PITCH, LENGTH_STYLE, COLOR, VISIBLE_IN_3D, LEVEL |
| `Label` | TEXT, X, Y, ELEVATION, STYLE, COLOR, OUTLINE_COLOR, ANGLE, PITCH, LEVEL |
| `Compass` | X, Y, DIAMETER, VISIBLE, NORTH_DIRECTION, LATITUDE, LONGITUDE, TIME_ZONE |
| `Camera` | NAME, X, Y, Z, YAW, PITCH, FIELD_OF_VIEW, TIME, LENS, RENDERER |
| `ObserverCamera` (+ camera) | WIDTH, DEPTH, HEIGHT |
| `HomeEnvironment` | OBSERVER_CAMERA_ELEVATION_ADJUSTED, GROUND_COLOR, GROUND_TEXTURE, BACKGROUND_IMAGE_VISIBLE_ON_GROUND_3D, SKY_COLOR, SKY_TEXTURE, LIGHT_COLOR, CEILING_LIGHT_COLOR, WALLS_ALPHA, DRAWING_MODE, SUBPART_SIZE_UNDER_LIGHT, ALL_LEVELS_VISIBLE, PHOTO_WIDTH/HEIGHT/ASPECT_RATIO/QUALITY, VIDEO_WIDTH/ASPECT_RATIO/QUALITY/SPEED/FRAME_RATE, VIDEO_CAMERA_PATH |

- Custom properties (`HomeObject.setProperty`) fire an event whose **name is that of the property**, on the same support.
- Old and new values:
  - `java.beans.PropertyChangeSupport` fires nothing if both values are equal and non-null.
  - References (`WALL_AT_START`, `LEVEL`) are delivered as model objects, not as ids.
  - Arrays (`POINTS`) are delivered as arrays: `Room.updatePoints` passes the old array and the new one.
- "Value" objects are immutable (no setter): `HomeTexture` (except for the exception below), `HomeMaterial`, `TextStyle`, `Baseboard`, `BackgroundImage`, `HomePrint`, `Sash`, `LightSource`, `Transformation`. They are replaced as a whole and the parent object fires the event.

### Gaps: public setters that do **not** fire an event

Found by analysing every `public void set*` of the model classes.
- `HomePieceOfFurniture.setModelSize(Long)` (5.5), `setModelCenteredAtOrigin(boolean)` (5.5).
- `HomeTexture.setFittingArea(boolean)` (7.0): it is the only mutable "value" object, and it notifies nothing.
- `Home.setVisualProperty` (deprecated since 5.2), `Home.setVersion`. `Home.wallHeight` is `final`.
- `HomeFurnitureGroup.setIcon/setModel/setModelFlags/setStaircaseCutOutShape/…` throw `IllegalStateException`.
- `Wall.setWallAtStart/End(Wall)`, `Room/Polyline.setPoints`, `Camera.setCamera` **do fire** events, through private methods or by delegation.
- `Home.deleteWall` resets to `null` the `wallAtStart`/`wallAtEnd` of the **other** walls (events on those walls), but not those of the deleted wall.

### Drag and drop: continuous events

In `viewcontroller/PlanController.java`:
- `SelectionMoveState.moveMouse` calls `moveItems(...)` on every move, which triggers the setters (X/Y events, or X_START… for walls). `releaseMouse` posts `postItemsMove` / `postPieceOfFurnitureMove`, but **no edit if the moved item is a `Camera`**. `escape()` restores the values through direct setters.
- The same pattern applies to `PieceOfFurnitureRotationState` (`setAngle` on every move, `postPieceOfFurnitureRotation` on release) and, according to the code, to the other resize states (`WallResizeState`, `PieceOfFurnitureResizeState`, `RoomResizeState`…).
- `WallDrawingState` creates the wall with `createWall` → `home.addWall` (`ADD` event) from the start of the drawing, calls `setXEnd`/`setYEnd` on every move, and `home.deleteWall` on Escape. Edits are posted (`postCreateWalls`) only at the end.
- Drag-duplicate (Alt) adds the copies to the home during the gesture, and deletes them on Escape.
- `PlanController.isModificationState()` is `true` in all these states. The transition is notified through `PlanController.addPropertyChangeListener(Property.MODIFICATION_STATE, …)`.
- The 3D view's cameras (`HomeController3D`) are modified continuously during navigation, without **any** `postEdit` (0 occurrences in `HomeController3D.java`).

### Groups

- `Home.getFurniture()` returns only the top level. `HomeFurnitureGroup.getAllFurniture()` returns the whole hierarchy, and `Home.getHomeObjects()` (6.4) flattens everything.
- A group's children fire their own events.
- `HomeFurnitureGroup.setX/setY/setAngle` propagate the modification to each child (X/Y/ANGLE events on the children), then to the group.
- An internal `LocationAndSizeChangeListener` recomputes the group's position and size when a child changes (X, Y, ELEVATION, ANGLE, *_IN_PLAN).
- A group's `setColor` and `setTexture` are relayed to the children. The group itself does not fire COLOR/TEXTURE, since it returns `null`.
- `setLevel` is propagated to the children.
- **Grouping** (`FurnitureController.doGroupFurniture`) = `DELETE` of the pieces + `ADD` of the group, which contains **the same instances** (same ids). Ungrouping does the reverse.
- `Home.addPieceOfFurnitureToGroup` fires `ADD` with an index of -1.

## 4. Identity and custom properties

- `HomeObject` appeared in 5.3 ("let developers manage their own properties on home objects", history 5.3). Ids date from 6.4 ("Added IDs to home objects which may be modified", history 6.4; `@since 6.4` on `getId`, `createId` and the `(String id, …)` constructors).
- Generation: `createId(prefix)` returns `prefix + "-" + UUID.randomUUID()`. Prefixes: `wall`, `room`, `pieceOfFurniture`, `doorOrWindow`, `light`, `shelfUnit`, `furnitureGroup`, `level`, `polyline`, `dimensionLine`, `label`, `compass`, `camera`, `observerCamera`, `environment`. `getId()` is `final` and there is no setter.
- Fixed ids of the home's own objects: `camera-homeTopCamera`, `observerCamera-homeObserverCamera`, `environment-homeEnvironment`, `compass-homeCompass`. They are reimposed when reading files of version < 6400 (`Home.readObject`).
- Persistence:
  - `HomeXMLExporter` writes `id` on camera, level, pieceOfFurniture, wall, room, polyline, dimensionLine, label (`io/HomeXMLExporter.java:316-761`).
  - `HomeXMLHandler` reads back the `id` and calls the constructor with id; without `id`, a new id is generated.
  - The serialised `Home` entry keeps the `id` field.
  - For a file prior to 5.3 or 6.4, `readObjectNoData` generates a random id **on every read**.
- Behaviour of operations:

| Operation | Effect on the id |
|---|---|
| `clone()` | keeps the id (`HomeObject.clone` javadoc); resets `level` to `null` for Wall, Room, Piece, Polyline, DimensionLine, Label; `Wall.clone` also resets `wallAtStart/End` to `null` |
| `duplicate()` (6.4) | new id with the same prefix; recursive for groups (`HomeFurnitureGroup.duplicate`) |
| `Wall.duplicate(List)` / `Wall.clone(List)` | rebuild the joins within the list |
| Copy/paste, drag | `HomeTransferableList` calls `Home.duplicate(items)` on copy **and** on every `getTransferData`, hence new ids; `Home.duplicate` preserves the joins between copied walls |
| Duplicate during a drag | `Home.duplicate` (`PlanController.java:9943`) |
| Undo of a deletion | re-adds the **same instances** (`PlanController.doAddWalls`, `FurnitureController.doAddFurniture`): same id, joins and level restored |
| `Home.clone()` (2.3) | deep copy, ids kept, levels remapped to the cloned levels (`Home.copyHomeData`) |

- Custom properties: `getProperty/setProperty(String,String)`, `getPropertyNames()` (5.3), `setProperty(String,Object)` / `getContentProperty` / `isContentProperty` (7.2; `String` or `Content` value only), and `Home.getProperty/setProperty` (5.2, String only).
  - They **fire** a `PropertyChangeEvent` (name = property name).
  - They are persisted in `Home.xml` (`<property name value type="STRING|CONTENT">`, `HomeXMLHandler` DTD) and by serialisation.
  - `clone()` copies them.
  - The javadoc recommends not using fully upper-case names.
  - They do not go through undo.

## 5. Mutating the model programmatically

- **EDT mandatory** (guide, quoted above). The model contains no synchronisation. Saving first does `home.clone()` on the EDT, then writes the clone in a thread (`HomeController.java:2583`: "Clone home to save it safely in a threaded task").
- **Setters bypass undo.** The guide requires it: "As soon as you modify a home … you should also post an UndoableEdit … otherwise users won't be able to undo/redo correctly". The `MODIFIED` flag is set to `true` by the listener that `HomeController` attaches to the undo support (`addUndoSupportListener`). A mutation without an edit therefore does not mark the home as modified (inferred from this code).
- **How the controllers build their edits**:
  1. they apply the mutation through setters and `home.add*/delete*`;
  2. they post a `LocalizedUndoableEdit` (package-private, 6.4) whose `undo()`/`redo()` replay static `doXxx` methods;
  3. composite operations use `undoSupport.beginUpdate()/endUpdate()`, for example `PlanController.deleteItems` or `addItems`.
- `HomeController`'s `UndoableEditSupport` ignores non-significant `CompoundEdit`s (`HomeController.java:199-207`).
- **Observing intentions**: `getUndoableEditSupport().addUndoableEditListener` receives every top-level edit, with a single `CompoundEdit` at `endUpdate`. Only `getPresentationName()` / `isSignificant()` are available: the edit classes of `viewcontroller` are private (88) or package-private.
- `HomeController.undo()/redo()` call `undoManager.undo()/redo()` directly (`HomeController.java:1458-1495`), a private `UndoManager`: the support's listeners see nothing go by.
- **Public APIs that modify the model and post an edit** (not exhaustive):
  - `PlanController`: `addItems`, `addWalls`, `addRooms`, `addPolylines`, `addDimensionLines`, `addLabels`, `addFurniture`, `deleteItems`, `moveItems`, `addLevel`, `deleteSelectedLevel`, `joinSelectedWalls` (5.5), `splitSelectedWall`, `flipHorizontally/Vertically` (6.0).
  - `FurnitureController`: `addFurniture(List[, beforePiece 6.3])`, `addFurnitureToGroup`, `deleteFurniture`, `groupSelectedFurniture`, `ungroupSelectedFurniture`.
  - `HomeController`: `paste`, `drop(…, Level, dx, dy, dz)` (7.2), `addFurnitureToGroup` (5.0).
  - Side effect: many of these methods modify the **selection** (for example `home.setSelectedItems(items)` in `addItems`) and go through the current state of the `PlanController`.
- **Joins and levels**:
  - `PlanController.addWalls(List<Wall>)` only does `home.addWall` + edit. The `wallAtStart/End` set by the caller on the supplied walls are kept, but not the reciprocal links on existing walls. They must be set explicitly, like `doAddWalls`, which adds then joins in both directions.
  - Each `Home.add*` imposes `home.getSelectedLevel()` as the level. The internal code calls `setLevel(...)` again right after (`doAddWalls`, `doAddFurniture`).
  - `Home.deleteLevel` deletes in cascade all the objects of the level, with a `DELETE` event for each.
  - `Home.deletePieceOfFurniture` handles pieces nested in groups. A group cannot become empty (`IllegalStateException("Group can't be empty")`).

## 6. Contents (assets)

- `model/Content`: `InputStream openStream()` + `Serializable`. Implementations:

| Class | Package / status | Role |
|---|---|---|
| `URLContent` | `tools`, public API | `getURL`, `isJAREntry`, `getJAREntryURL`, `getJAREntryName`, `getSize`, `equals` on the URL |
| `TemporaryURLContent` | `tools` | temporary file; `copyToTemporaryURLContent(Content)` |
| `ResourceURLContent` | `tools` | class or SH3F resource; `isMultiPartResource()` |
| `SimpleURLContent` | `tools`, 5.2 | jar entry without dependency on its siblings |
| `HomeURLContent` | `io`, **package-private** | content read back from a `.sh3d`, as a `jar:file:<temporary copy of the .sh3d>!/N/...` URL |

- **Multi-part models**:
  - The import wizard rewrites the model as OBJ in a temporary zip and creates `new TemporaryURLContent(new URL("jar:" + tempZip + "!/" + objFile))` (`swing/ImportedFurnitureWizardStepsPanel.copyToTemporaryOBJContent`). The MTL and the textures are sibling entries in this zip.
  - On save, `DefaultHomeOutputStream.writeZipEntries` copies **all** the zip's entries under `N/…`. For a `HomeURLContent` or a multi-part resource, only the entries of the same folder are copied.
  - Inferred: to read a model's bytes, if `content instanceof URLContent && isJAREntry()`, open `getJAREntryURL()` as a zip and read all the entries of `getJAREntryName()`'s folder, otherwise simply `openStream()`.
- **`.sh3d` format** (`io/DefaultHomeOutputStream.writeHome`), a zip containing:
  - the `Home` entry (serialised Java), if `serializedHome`;
  - the `Home.xml` entry, if a `HomeXMLExporter` is provided;
  - the `ContentDigests` entry (`Name:` / `SHA-1-Digest:` in Base64);
  - one entry per content, named by a sequential index (`savedContentIndex++`) plus an optional sub-path.
- Writing details:
  - Identical contents are deduplicated through `ContentDigestManager.equals` (SHA-1 over the significant sibling entries, for multi-part models).
  - The application writes **both** the `Home` and `Home.xml` entries, and reads `Home.xml` first: `new HomeFileRecorder(0, false, prefs, false, /*preferXmlEntry*/ true, true)` (`SweetHome3D.java:200`, `DefaultHomeInputStream.readHome`).
  - It saves with `INCLUDE_ALL_CONTENT`: catalogue models are embedded too.
- Recreating a content elsewhere (inferred): write the bytes into a local zip or file, then build `new TemporaryURLContent(new URL("jar:" + zip.toURI().toURL() + "!/" + entry))`, like the import wizard. `ContentDigestManager` (in `io`, non-guaranteed API) exposes `getContentDigest(Content)` as SHA-1.

## 7. Serialisation and cloning

- `Home implements Serializable, Cloneable`. `HomeObject implements Serializable, Cloneable`. "Value" objects are `Serializable`. `serialVersionUID = 1L` everywhere.
- `Home.writeObject` sets `version = CURRENT_VERSION` and rewrites some fields for backward compatibility (`KEEP_BACKWARD_COMPATIBLITY`).
- Serialising an isolated object is possible in Java, but it drags its whole graph along: `Wall.wallAtStart/End` → other walls; `level`; contents. A `URLContent` serialises a local URL, hence not portable (inferred from the `URL` field).
- XML:
  - `HomeXMLExporter extends ObjectXMLExporter<Home>` (introduced in 5.3 with `Home.xml`) has `protected writeWall/writeRoom/writePieceOfFurniture/writeLevel/writeLabel/…` methods that take an `XMLWriter`.
  - References to levels and walls go through `getId(Object)`, filled in `writeElement(Home)`. Content names go through `setSavedContentNames` (package-private), and otherwise `getExportedContentName` returns `null` or the raw URL.
  - `HomeXMLHandler` (SAX) builds an entire `Home`. Its `protected set*Attributes` methods are reusable.
  - Inferred: a fragment can be (de)serialised by wrapping it in `<home>…</home>`, but this is code from the `io` package, without compatibility guarantee.
- `Home.clone()` is **deep** (furniture, walls with their joins, rooms, levels, cameras, environment), ids kept. Objects' `clone()` are shallow on references: `level` and joins reset to `null`, `Content`s shared. `HomeFurnitureGroup.clone()` also clones its children.

## 8. Compatibility across versions

| Feature | Version (source) |
|---|---|
| Plugins (`Plugin`, `PluginAction`) | 1.5 (history, javadoc) |
| `HomeDoorOrWindow`, `HomeLight` | 1.7 (`@since`) |
| `Home.isBasePlanLocked` | 1.8 |
| `HomeFurnitureGroup`, `Home.clone()` | 2.3 |
| `Compass`, stored cameras, `HomeLight.setPower` | 3.0 |
| `Level`, `Elevatable`, `addLevelsListener`, `setLevel` | 3.4 |
| `Plugin.getHomeController`, `HomePluginController` | 3.5 |
| `HomeMaterial`, `setModelMaterials` | 4.0 |
| `Home.isAllLevelsSelection` | 4.4 |
| `Polyline`, `addPolylinesListener`, `Level.viewable/elevationIndex`, selection within a group, `addFurnitureToGroup` | 5.0 |
| `Home.get/setProperty` (String) | 5.2 |
| `HomeObject` (custom properties), `Home.xml` | 5.3 |
| furniture pitch/roll, `*InPlan`, `joinSelectedWalls` | 5.5 |
| `Plugin.init()`, `Transformation`, `setModelTransformations`, 3D polylines, `HomeDoorOrWindow` wall settings | 6.0 |
| **ids** (`getId`, constructors with id, `duplicate()`), `Home.getHomeObjects`, listeners by name, `LocalizedUndoableEdit` | 6.4 |
| setters of furniture catalogue fields (`setModel`, `setIcon`, `setCatalogId`…), `setLightSources` | 6.5 |
| `setModelFlags`, `Camera.setRenderer`, `Room.setCeilingFlat`, `HomeTexture.fittingArea` | 7.0 |
| `HomeShelfUnit`, elevation dimension lines and 3D dimension lines (`DimensionLine` elevation/pitch/color, VISIBLE_IN_3D), `Content` properties, `ObjectProperty` | 7.2 |
| `Home.CURRENT_VERSION = 7400` | checked in 7.5 and 7.6.1; the value suggests an introduction in 7.4 (inferred) |

- **Old reads new**: opens with the `moreRecentVersionHome` warning. `confirmSaveNewerHome` warns that the information "will be lost" on save (`HomeController.java:379-387, 2578-2580`).
- Inferred: an older XML handler ignores unknown attributes and elements, since it reads attributes by name and tests tags with `if/else`. Java serialisation tolerates unknown fields when the `serialVersionUID` is identical.
- Versions < 5.3 read only the `Home` entry.

## 9. Existing work and licence

- **No realtime collaboration** in SH3D:
  - Puybaret, 2017-04-11: "I wonder which part of the user's guide suggest that it's possible to simultaneously edit a sh3d file, because such a feature doesn't exist." ([thread 7642](https://www.sweethome3d.com/support/forum/printthread_thread,7642_printall,yes)).
  - The thread "versioning or collaboration, git for sh3d" (2018) received only a "+1", with no official answer ([thread 8786](https://www.sweethome3d.com/support/forum/printthread_thread,8786_printall,yes)).
  - For the Online version, an account's projects "can be accessed simultaneously from several computers", but an account "is personal and must not be shared" (Puybaret 2022, [thread 11644](https://www.sweethome3d.com/support/forum/printthread_thread,11644_printall,yes)).
  - No synchronisation or collaboration plugin on the [official plugins page](https://www.sweethome3d.com/plugins/), nor in web search results.
- **Licence**: "GNU General Public License … either version 2 of the License, or (at your option) any later version" (`LICENSE.TXT`), © 2026 Space Mushrooms.
  - Inferred, and not legal advice: according to the FSF's position on plugins that share the address space ([GPL FAQ](https://www.gnu.org/licenses/gpl-faq.html#GPLPlugins)), a plugin that extends `Plugin` and calls the model forms a combined work. It must therefore be distributed under a GPL-compatible licence.
  - Bundled libraries must be compatible with GPLv2+, or with GPLv3 if one relies on the "or later" (the case of Apache-2.0).

---

## Risks / unknowns

- **Most recent version**: 7.6.1 appears only on SourceForge. The official history and download pages have stayed at 7.5. I found no 7.6/7.6.1 release notes beyond the SourceForge README. I do not know whether a 7.6 was released separately.
- **Runtimes actually bundled** in 7.6.1: deduced from `build.xml`, not checked in the installers.
- **Mac App Store / Microsoft Store**: plugins are known to run under the macOS sandbox with restricted writes. It is unknown whether **outbound network** access is allowed (entitlement). Nothing was found on the Microsoft Store version.
- **Drag-and-drop states**: the "mutation on every move" behaviour was checked in the code of `SelectionMoveState`, `WallDrawingState` and `PieceOfFurnitureRotationState`. For the other states (resize, elevation, room points, polylines, dimension lines, compass move…), it is inferred from the same pattern.
- **Modification dialogs** (`HomeFurnitureController`, `WallController`…): not audited in detail. They are known to apply setters then post a private edit, but not whether some fields are modified without an event.
- **Manifest `Class-Path`** of a `.sh3p`: its behaviour with `URLClassLoader` has not been tested.
- **XML fragment**: (de)serialising an isolated object through `HomeXMLExporter`/`HomeXMLHandler` has not been tested. It is moreover a non-guaranteed `io` API.
- **Re-entrance of `getView()` in `init()`**: deduced from reading the code, not tested.
- **SH3D JS / Online / Mobile**: inferred that they do not load Java plugins. A peer using them could not take part.
- **Order semantics**: `walls`, `dimensionLines`, `labels` and `polylines` expose no index in their events. The order of `furniture` and `rooms` (indexed) has a visible effect (list order, stacking of floors). I have not checked the display order of the other collections.
- **Files prior to 6.4**: ids are regenerated on every open. A shared session must start from a file resaved with a version ≥ 6.4, otherwise the peers will not have the same ids (inferred).
