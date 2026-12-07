# Sweet Home 3D 7.6.1: inventory of the model to synchronise

Research of 2026-12-05 (ticket `04-model-inventory`). Complements `sh3d-plugin-api.md` without repeating its facts. Sources: official archive `SweetHome3D-7.6.1-src`. Paths are relative to `src/com/eteks/sweethome3d/` (for example `model/Wall.java`). "deduced" = conclusion drawn from reading, not written as such in the code.

Table conventions:
- **Evt**: name of the `*.Property` constant fired by the setter ("—" = no event).
- **Nature**: **doc** = document data to synchronise; **view** = view state specific to each participant; **local** = specific to the window or the file; **derived** = recomputed, do not synchronise as a source of truth.
- A setter that compares before assigning fires nothing if the value does not change. In addition, `java.beans.PropertyChangeSupport` fires nothing if the old and new values are `equals` and non-null.

## Summary

1. **Persisted classes**:
   - 15 `HomeObject` classes: `Level`, `Wall`, `Room`, `Polyline`, `DimensionLine`, `Label`, `HomePieceOfFurniture` and its subclasses `HomeDoorOrWindow`, `HomeLight`, `HomeShelfUnit`, `HomeFurnitureGroup`, then `Compass`, `Camera`, `ObserverCamera`, `HomeEnvironment`.
   - `Home`, which is not a `HomeObject`.
   - 11 value types: `HomeTexture`, `HomeMaterial`, `TextStyle`, `Baseboard`, `BackgroundImage`, `HomePrint`, `Sash`, `LightSource`, `Transformation`, `BoxBounds` and `Content`.
   - A wall's pattern (`TextureImage`) is persisted only by its **name**, resolved on load in the `PatternsCatalog` of the local preferences (`io/HomeXMLHandler.java`, `wall.setPattern(preferences.getPatternsCatalog().getPattern(name))`).
2. **Event bug**: `HomePieceOfFurniture.setModelTransformations` fires `MODEL_MATERIALS`, not `MODEL_TRANSFORMATIONS`. No line of the code fires `MODEL_TRANSFORMATIONS`. `getModelTransformations()` must therefore be reread on every `MODEL_MATERIALS` event.
3. **Silent mutations** (setter that changes state without firing an event):
   - `HomeDoorOrWindow.setX/setY/setAngle/setDepth` reset `boundToWall` to `false` without firing `BOUND_TO_WALL`.
   - `Polyline.setVisibleIn3D(false)` resets the elevation to `null` (read as 0) without firing `ELEVATION`. `Polyline.setElevation` is ignored if the polyline is not visible in 3D.
   - `Home.deleteLevel` rewrites `print` (printed levels) without firing `PRINT`.
   - Setters that never fire anything: `setModelSize`, `setModelCenteredAtOrigin`, `HomeTexture.setFittingArea`, `Home.setVersion`, `Home.setVisualProperty`.
   - `ObserverCamera.setFixedSize` fires only `WIDTH/DEPTH/HEIGHT`, and only if those dimensions change.
4. **`Home` has no global listener**: only `addPropertyChangeListener(Home.Property, …)` and `addPropertyChangeListener(String name, …)`. A custom home property whose name is unknown is therefore **unobservable** other than by comparing `getPropertyNames()` / `getProperty()`. `HomeObject`s, on the other hand, have a global listener (`HomeObject.addPropertyChangeListener(PropertyChangeListener)`) that also sees their custom properties.
5. **The home's custom properties mix document and view**. SH3D stores its window state there:
   - `com.eteks.sweethome3d.SweetHome3D.PlanScale` (rewritten on every zoom, `PlanController.setScale`);
   - `PlanViewportX/Y`, `FrameX/Y/Width/Height/Maximized`, `ScreenWidth/Height`, `*DividerLocation`, `ExpandedGroups`, `ColumnWidths`, `FurnitureViewportY`;
   - the `*.detachedView*` keys and the position of the photo/video dialogs.

   These keys must be filtered (list in §16).
6. **View state persisted in the `.sh3d`** (deduced: not to be synchronised):
   - `Home.selectedLevel` (XML attribute `selectedLevel`);
   - `Home.camera`, which designates the "top" or "observer" view;
   - the position of `topCamera` and `observerCamera`;
   - the sorting and columns of the furniture table;
   - `HomeEnvironment.allLevelsVisible`;
   - `Level.visible`, recomputed locally by `HomeController3D` from `selectedLevel` and `allLevelsVisible`.
7. **Local cascades**: listeners installed by the controllers **modify the model** in reaction to an event. Applying a remote operation therefore triggers other local mutations, which must not go back out to the network.
   - `PlanController.furnitureSizeChangeListener` recomputes `widthInPlan/depthInPlan/heightInPlan` on WIDTH/DEPTH/HEIGHT/PITCH/ROLL/MODEL/MODEL_MIRRORED/MODEL_ROTATION.
   - `HomeController` automatically selects any added level: `home.setSelectedLevel(ev.getItem())` on a level's `ADD`.
   - `HomeController3D` adjusts `observerCamera.z` and `Level.visible`.
   - `PlanController` updates `observerCamera.fixedSize` according to the number of levels.
   - `HomeFurnitureGroup` recomputes its position and size when a child moves.
8. **Relations**:
   - The only references between objects are `level` (all `Elevatable`s), `Wall.wallAtStart/wallAtEnd`, the children of a `HomeFurnitureGroup`, `HomePrint.printedLevels` and `Home.selectedLevel/camera`.
   - A door or window references **no** wall. The wall cut-out is **computed** at render time (`j3d/Wall3D`), and `boundToWall` is only a magnetism flag.
   - A room (`Room`) references no wall: its points are copied at creation time.
9. **Wall joins**: each wall holds its own pointer, with no reciprocity guaranteed by the model. `Wall.setWallAtStart(w)` detaches the previously joined wall (event on that wall) but **does not set** the back link on `w`. The controllers set both sides explicitly (`PlanController.createWall`). Both pointers on each side must therefore be synchronised as two separate properties.
10. **Groups**:
    - A group's `setX/Y/Angle/Width/Depth/Height/Elevation/ModelMirrored/Visible/Level/Color/Texture/ModelMaterials/Shininess/ModelTransformations` are **propagated to the children**, with relative deltas.
    - The children fire their events first, then the group (except for color, texture, materials, shininess and transformations, which the group does not fire).
    - The group's geometry is derived from its children. Replaying both the children's and the group's values is safe only if the group is replayed **after** its children, in which case its setter becomes a no-op (deduced).
11. **Defensive copies**:
    - The points of `Room`/`Polyline`, `modelRotation`, `modelMaterials`, `modelTransformations`, `sashes`, `lightSources`, `shelfElevations`/`shelfBoxes` and `dashPattern` are copied on input **and** on output.
    - But the *new value* carried by the event is often the **caller's array**, and the *old value* may share rows with the internal state (`Room.addPoint/removePoint`). Values received in an event must never be modified.
    - Three exceptions without a defensive copy: `Transformation` keeps the matrix passed to the constructor, `HomePrint` wraps the list of levels without copying it, and `getPropertyNames()` returns the live `keySet`.
12. **Normalisation in setters**:
    - Furniture angles (`angle`, `pitch`, `roll`, `nameAngle`), `Room` angles (`nameAngle`, `areaAngle`) and `Label` angles (`angle`, `pitch`) are brought back into [0, 2π).
    - `Polyline.setDashPattern` may turn into `setDashStyle`.

    A value read back may therefore differ from the value sent: compare after applying.
13. **Intermediate gestures**:
    - `Wall.move`, `DimensionLine.move` and `Label.move` fire 2 or 4 successive events, with inconsistent intermediate states (the wall translated in X only).
    - The drawing in progress really adds the object to the home from the first click, for walls but also for **rooms, polylines and dimension lines**, then deletes it on Escape.
    - A property group (ADR 0002) must therefore be sent as a batch. Coalescing must at least wait for the end of processing of the current Swing event, ideally the end of the gesture via `PlanController.MODIFICATION_STATE` (deduced).
14. **Properties fixed at creation** (no setter): `resizable`, `deformable`, `texturable`, `horizontallyRotatable`, `doorOrWindow` and `dropOnTopElevation` of furniture. If `resizable`, `texturable` or `horizontallyRotatable` is `false`, `setWidth`, `setColor`, `setPitch`, etc. throw `IllegalStateException`. A remote creation must therefore carry these properties in the snapshot.
15. **`Home.wallHeight` is `final`** (constructor only). It can only come from the initial snapshot.

---

## 1. Persisted classes

`io/HomeXMLExporter.writeChildren(Home)` writes, in order: home properties, `furnitureVisibleProperty`, `environment`, `backgroundImage`, `print`, `compass`, `observerCamera`, `topCamera`, `storedCamera`*, `level`*, furniture, walls, rooms, polylines, dimension lines, labels.

| Class | Role | Id | Container | Notifications |
|---|---|---|---|---|
| `Home` | root | none | — | `Home.Property` + 7 `CollectionListener` + `SelectionListener` |
| `Level` | level | `level-…` | `Home.levels` (sorted by elevation, then `elevationIndex`) | `Level.Property` |
| `Wall` | wall | `wall-…` | `Home.walls` (no index) | `Wall.Property` |
| `Room` | room | `room-…` | `Home.rooms` (meaningful index: stacking order) | `Room.Property` |
| `Polyline` | polyline | `polyline-…` | `Home.polylines` | `Polyline.Property` |
| `DimensionLine` | dimension line | `dimensionLine-…` | `Home.dimensionLines` | `DimensionLine.Property` |
| `Label` | label | `label-…` | `Home.labels` | `Label.Property` |
| `HomePieceOfFurniture` | piece of furniture | `pieceOfFurniture-…` | `Home.furniture` (indexed) or children of a group | `HomePieceOfFurniture.Property` |
| `HomeDoorOrWindow` | door/window | `doorOrWindow-…` | same | + `HomeDoorOrWindow.Property` |
| `HomeLight` | light | `light-…` | same | + `HomeLight.Property` |
| `HomeShelfUnit` (7.2) | shelf unit | `shelfUnit-…` | same | + `HomeShelfUnit.Property` |
| `HomeFurnitureGroup` | group | `furnitureGroup-…` | same, recursive | `HomePieceOfFurniture` events |
| `Compass` | compass | `compass-homeCompass` (fixed) | field `Home.compass`, no setter | `Compass.Property` |
| `Camera` | top camera, stored cameras, video path | `camera-homeTopCamera` (fixed) / `camera-…` | `Home.topCamera`, `Home.storedCameras`, `HomeEnvironment.cameraPath` | `Camera.Property` |
| `ObserverCamera` | visitor | `observerCamera-homeObserverCamera` (fixed) | `Home.observerCamera` | + `ObserverCamera.Property` |
| `HomeEnvironment` | sky, ground, light, photo/video settings | `environment-homeEnvironment` (fixed) | field `Home.environment`, no setter | `HomeEnvironment.Property` |

Value objects are listed in §14. `ObjectProperty` (definitions of displayable furniture properties) **is not persisted**: `Home.furnitureAdditionalProperties` is `transient`, and `SweetHome3D.java` reloads it from the system property `com.eteks.sweethome3d.additionalFurnitureProperties` on every open.

## 2. Common mechanics (`model/HomeObject.java`)

- `firePropertyChange(name, old, new)` delegates to a `PropertyChangeSupport` created on demand. It is not copied by `clone()`: listeners do not follow clones.
- Custom properties: `setProperty(String, Object)` accepts a `String` or `Content` value (otherwise `IllegalArgumentException`), and `null` removes the property.
  - The event carries the **raw name** of the property, on the same support as the object's `Property` events. A property named `X` therefore collides with `Property.X` (hence the javadoc's recommendation to avoid upper-case names).
  - `getPropertyNames()` returns the `keySet` of the internal map, without copying. Removing a key through this view bypasses the event.
  - Custom properties are **not** undoable: `HomeFurnitureController` applies them by direct setter in its edit.
- `equals` is not overridden: an object's identity is the instance, and the id is used for exchange.

## 3. `Home` (`model/Home.java`)

| Field | Setter | Type | Evt | XML | Nature |
|---|---|---|---|---|---|
| `name` | `setName` | String | `NAME` | `name` | **local**: file path (`HomeController.open` / `updateSavedHome` do `home.setName(homeName)`) |
| `modified`, `recovered`, `repaired` | `setModified/…` | boolean | `MODIFIED`, `RECOVERED`, `REPAIRED` | transient | local |
| `version` | `setVersion` | long | **—** | `version` | local; rewritten on save (`Home.writeObject`, `HomeXMLExporter.writeAttributes`) |
| `wallHeight` | none (`final`) | float | — | `wallHeight` | immutable doc (default height of old walls) |
| `furnitureSortedProperty` / `…Name` | `setFurnitureSortedProperty(SortableProperty)` / `setFurnitureSortedPropertyName(String)` | enum / String | `FURNITURE_SORTED_PROPERTY`; the values carried are an **enum or a String** depending on the setter called | `furnitureSortedProperty` | view (deduced: neither edit nor `MODIFIED`, `FurnitureController.toggleFurnitureSort`) |
| `furnitureDescendingSorted` | `setFurnitureDescendingSorted` | boolean | `FURNITURE_DESCENDING_SORTED` | yes | view (deduced) |
| `furnitureVisibleProperties` / `…Names` | `setFurnitureVisibleProperties(List<SortableProperty>)` / `…Names(List<String>)` | copied List | `FURNITURE_VISIBLE_PROPERTIES` (values of type `List<String>` or `List<enum>` depending on the setter) | `furnitureVisibleProperty`* | view (table columns, deduced) |
| `furnitureAdditionalProperties` | `setFurnitureAdditionalProperties` | List<ObjectProperty> | `FURNITURE_ADDITIONAL_PROPERTIES`; may also truncate the visible columns and the sorting | transient | local (application configuration) |
| `backgroundImage` | `setBackgroundImage` | `BackgroundImage` | `BACKGROUND_IMAGE` | `backgroundImage` | doc (used when there is no level; otherwise see `Level`) |
| `camera` | `setCamera` | `Camera` (top or observer) | `CAMERA` | `camera="observerCamera"/"topCamera"` | view |
| `topCamera`, `observerCamera` | none: fixed instances modified in place | `Camera` | camera events | `topCamera`/`observerCamera` elements | view (§13) |
| `storedCameras` | `setStoredCameras(List<Camera>)` (copy; `null` → empty list then NPE in `firePropertyChange`) | List<Camera> | `STORED_CAMERAS` | `storedCamera`* | doc: `HomeController.addNotUndoableModificationListeners` counts them as a home modification |
| `environment`, `compass` | none | objects | their own events | yes | doc (§12, §15) |
| `print` | `setPrint` | `HomePrint` | `PRINT`; **silent** in `deleteLevel` | `print` | doc (`PageSetupController` posts an edit) |
| `basePlanLocked` | `setBasePlanLocked` | boolean | `BASE_PLAN_LOCKED` | yes | ambiguous: toggled by the user, but also **as a side effect** by the add and modify controllers (`PlanController` l. ~5977, 6299, 6363…), with restoration in their undo |
| `selectedLevel` | `setSelectedLevel` | Level | `SELECTED_LEVEL` | **`selectedLevel` persisted** | view, but structuring: `Home.add*` imposes this level on added objects |
| `allLevelsSelection` | `setAllLevelsSelection` | boolean | `ALL_LEVELS_SELECTION` | transient | view |
| `selectedItems` | `setSelectedItems`, `deselectItem` | List<Selectable> | `SelectionListener` | transient | view |
| `properties` | `setProperty(String, String)` | Map<String,String> | event named after the property, **only through a named listener** | `property`* | mixed doc/view (§16) |
| `visualProperties` | `setVisualProperty` (deprecated) | Map<String,Object> | **—** | serialised `Home` entry only | local |

Collections (`add*` / `delete*`):
- `addLevel` computes `elevationIndex` if it is < 0 and inserts the level at its sorted place.
- `addPieceOfFurniture(piece[, index])`, `addRoom(room[, index])` and `addPolyline(polyline[, index])` accept an index.
- `addWall`, `addDimensionLine` and `addLabel` append at the end of the list, without index.
- Deletions deselect the object, reset its `level` to `null` (`LEVEL` event) and fire `DELETE`.
- `deleteWall` detaches the other walls joined to it (`WALL_AT_START`/`WALL_AT_END` events on those walls).
- `deleteLevel` deletes in cascade, may change `selectedLevel` and rewrites `print` without an event.
- Changing a level's `ELEVATION` or `ELEVATION_INDEX` **re-sorts `Home.levels` without a `CollectionEvent`** (listener of `Home.addModelListeners`). The order of levels is therefore derived.

## 4. `Level` (`model/Level.java`)

| Property | Setter | Type | Evt | Nature |
|---|---|---|---|---|
| name | `setName` | String | `NAME` | doc |
| elevation | `setElevation` | float | `ELEVATION` | doc; re-sorts the home's levels |
| floorThickness | `setFloorThickness` | float | `FLOOR_THICKNESS` | doc |
| height | `setHeight` | float | `HEIGHT` | doc |
| backgroundImage | `setBackgroundImage` | `BackgroundImage` | `BACKGROUND_IMAGE` | doc |
| visible | `setVisible` | boolean | `VISIBLE` | **derived/view**: recomputed by `HomeController3D` (listener of `SELECTED_LEVEL` and `ALL_LEVELS_VISIBLE`), `LevelController.modifyLevels` and the OBJ export (`HomePane`) |
| viewable | `setViewable` | boolean | `VIEWABLE` | doc (deduced: undoable, `PlanController.toggleSelectedLevelViewability` posts `LevelViewabilityModificationUndoableEdit`) |
| elevationIndex | `setElevationIndex` | int | `ELEVATION_INDEX` | doc; may be set by `Home.addLevel` (if < 0) and by `Home.readObject` |

`isViewableAndVisible()` is derived.

## 5. `Wall` (`model/Wall.java`)

| Property | Setter | Type | Evt | Note |
|---|---|---|---|---|
| xStart, yStart, xEnd, yEnd | `setXStart`… | float | `X_START`, `Y_START`, `X_END`, `Y_END` | `move(dx,dy)` = 4 events |
| arcExtent | `setArcExtent` | Float (null = straight) | `ARC_EXTENT` | |
| wallAtStart / wallAtEnd | `setWallAtStart/End(Wall)` | Wall | `WALL_AT_START` / `WALL_AT_END` | detaches the **previously** joined wall (event on it); does not set the back link |
| thickness | `setThickness` | float | `THICKNESS` | |
| height | `setHeight` | Float | `HEIGHT` | null for old files; replaced by `Home.wallHeight` on read (`Home.readObject`) |
| heightAtEnd | `setHeightAtEnd` | Float (null = rectangular wall) | `HEIGHT_AT_END` | |
| left/rightSideColor | `setLeftSideColor`… | Integer | `LEFT_SIDE_COLOR`, `RIGHT_SIDE_COLOR` | |
| left/rightSideTexture | `setLeftSideTexture`… | `HomeTexture` | `*_TEXTURE` | |
| left/rightSideShininess | | float | `*_SHININESS` | |
| left/rightSideBaseboard | | `Baseboard` | `*_BASEBOARD` | |
| pattern | `setPattern(TextureImage)` | catalogue pattern | `PATTERN` | compared by identity; XML = name, resolved in the local preferences |
| topColor | `setTopColor` | Integer | `TOP_COLOR` | |
| level | `setLevel` | Level | `LEVEL` | |
| symmetric | none | boolean | — | always `true` except for old deserialised walls (comment in `Wall.getPoints`) |

Derived: `getPoints()`, which depends on the joined walls (whose joins are taken into account), as well as the shape, `getLength()`, `isTrapezoidal()`, `isAtLevel()` and the arc centre. `clone()` resets `wallAtStart/End` and `level` to `null`. `Wall.clone(List)` and `duplicate(List)` restore the joins internal to the list.

## 6. `Room` (`model/Room.java`)

| Property | Setter | Type | Evt |
|---|---|---|---|
| name, nameXOffset, nameYOffset, nameStyle, nameAngle (normalised) | `setName`… | String / float / `TextStyle` | `NAME`, `NAME_X_OFFSET`, `NAME_Y_OFFSET`, `NAME_STYLE`, `NAME_ANGLE` |
| points | `setPoints(float[][])`, `addPoint(x,y[,i])`, `setPoint(x,y,i)`, `removePoint(i)`, `move` | float[][] (at least 2 points in the constructor, at least 1 in `removePoint`) | `POINTS` (full array) |
| areaVisible, areaXOffset, areaYOffset, areaStyle, areaAngle (normalised) | | boolean / float / `TextStyle` | `AREA_*` |
| floorVisible, floorColor, floorTexture, floorShininess | | boolean / Integer / `HomeTexture` / float | `FLOOR_*` |
| ceilingVisible, ceilingColor, ceilingTexture, ceilingShininess, ceilingFlat | | same / boolean | `CEILING_*`, `CEILING_FLAT` |
| level | `setLevel` | Level | `LEVEL` |

Constructor defaults: `areaVisible`, `floorVisible`, `ceilingVisible`, `ceilingFlat` = true; `nameYOffset` = -40. Area and shape are derived (caches).

## 7. `Polyline` (`model/Polyline.java`)

| Property | Setter | Type | Evt | Note |
|---|---|---|---|---|
| points | `setPoints`, `addPoint`, `setPoint`, `removePoint`, `move` | float[][] | `POINTS` | |
| thickness | | float | `THICKNESS` | |
| capStyle, joinStyle, startArrowStyle, endArrowStyle | | enums (persisted by name) | `CAP_STYLE`, `JOIN_STYLE`, `START_ARROW_STYLE`, `END_ARROW_STYLE` | |
| dashStyle | `setDashStyle` | enum | `DASH_PATTERN` **then** `DASH_STYLE` | resets `dashPattern` to null if the style is not CUSTOMIZED |
| dashPattern | `setDashPattern(float[])` | float[] (copied) | `DASH_PATTERN` + `DASH_STYLE` (→ CUSTOMIZED) | turns into `setDashStyle` if the pattern matches a predefined style |
| dashOffset | | float | `DASH_OFFSET` | |
| closedPath | | boolean | `CLOSED_PATH` | |
| color | | int | `COLOR` | |
| elevation | `setElevation` | float (`Float` field) | `ELEVATION` | **ignored** if the polyline is not visible in 3D (`elevation == null`) |
| visibleIn3D | `setVisibleIn3D` | boolean (= `elevation != null`) | `VISIBLE_IN_3D` | sets the elevation to 0 or `null` **without** `ELEVATION`; `VISIBLE_IN_3D` must be applied before `ELEVATION` |
| level | | Level | `LEVEL` | |

## 8. `DimensionLine` (`model/DimensionLine.java`)

| Property | Type | Evt |
|---|---|---|
| xStart, yStart, elevationStart, xEnd, yEnd, elevationEnd | float | `X_START`, `Y_START`, `ELEVATION_START`, `X_END`, `Y_END`, `ELEVATION_END` |
| offset, endMarkSize, pitch | float | `OFFSET`, `END_MARK_SIZE`, `PITCH` |
| lengthStyle | `TextStyle` | `LENGTH_STYLE` |
| color | Integer | `COLOR` |
| visibleIn3D | boolean | `VISIBLE_IN_3D` |
| level | Level | `LEVEL` |

No reference to the measured piece of furniture or wall: only coordinates. `move` fires 4 events.

## 9. `Label` (`model/Label.java`)

| Property | Type | Evt | Note |
|---|---|---|---|
| text | String | `TEXT` | |
| x, y, elevation | float | `X`, `Y`, `ELEVATION` | |
| style | `TextStyle` | `STYLE` | null = default style from the preferences (deduced) |
| color, outlineColor | Integer | `COLOR`, `OUTLINE_COLOR` | |
| angle | float (normalised) | `ANGLE` | |
| pitch | Float (null = not visible in 3D; normalised) | `PITCH` | |
| level | Level | `LEVEL` | |

## 10. `HomePieceOfFurniture` (`model/HomePieceOfFurniture.java`)

| Property | Setter | Type | Evt | Constraint / note |
|---|---|---|---|---|
| catalogId | `setCatalogId` (6.5) | String | `CATALOG_ID` | |
| name, nameVisible, nameXOffset, nameYOffset, nameStyle, nameAngle | | String / boolean / float / `TextStyle` | `NAME`, `NAME_VISIBLE`, `NAME_X_OFFSET`, `NAME_Y_OFFSET`, `NAME_STYLE`, `NAME_ANGLE` | nameAngle normalised |
| description, information, creator, license | | String | `DESCRIPTION`, `INFORMATION`, `CREATOR`, `LICENSE` | |
| icon, planIcon, model | `setIcon`… (6.5) | `Content` | `ICON`, `PLAN_ICON`, `MODEL` | compared by `equals` (URL); the note on local URLs in `sh3d-plugin-api.md` applies (§6) |
| modelSize | `setModelSize` | Long | **—** | computed on load (`io/DefaultHomeInputStream`) |
| width, depth, height | `setWidth`… / `scale(f)` | float | `WIDTH`, `DEPTH`, `HEIGHT` | `IllegalStateException` if `!isResizable()` |
| widthInPlan, depthInPlan, heightInPlan | `set*InPlan` | float | `WIDTH_IN_PLAN`… | **derived but persisted**: recomputed by `PlanController.furnitureSizeChangeListener` from the 3D model (§11) |
| elevation | | float | `ELEVATION` | |
| x, y, angle | | float | `X`, `Y`, `ANGLE` | angle normalised; `move` = 2 events |
| pitch, roll | | float | `PITCH`, `ROLL` | normalised; `IllegalStateException` if `!isHorizontallyRotatable()` |
| movable, visible | | boolean | `MOVABLE`, `VISIBLE` | |
| color | | Integer | `COLOR` | `IllegalStateException` if `!isTexturable()` |
| texture | | `HomeTexture` | `TEXTURE` | same |
| modelMaterials | `setModelMaterials(HomeMaterial[])` | copied array | `MODEL_MATERIALS` | same |
| shininess | | Float | `SHININESS` | same |
| modelRotation | `setModelRotation(float[][])` | 3×3, deep copy | `MODEL_ROTATION` | |
| modelFlags | `setModelFlags(int)` (7.0); `setBackFaceShown` (deprecated) delegates | int | `MODEL_FLAGS` | |
| modelMirrored | | boolean | `MODEL_MIRRORED` | `IllegalStateException` if `!isResizable()` |
| modelCenteredAtOrigin | `setModelCenteredAtOrigin` | boolean | **—** | set on load (`HomeXMLHandler`) |
| modelTransformations | `setModelTransformations(Transformation[])` | copied array | **`MODEL_MATERIALS`** (bug) | |
| staircaseCutOutShape | | String (SVG path) | `STAIRCASE_CUT_OUT_SHAPE` | |
| price, valueAddedTaxPercentage | | BigDecimal | `PRICE`, `VALUE_ADDED_TAX_PERCENTAGE` | |
| currency | | String | `CURRENCY` | |
| level | | Level | `LEVEL` | |
| doorOrWindow, resizable, deformable, texturable, horizontallyRotatable, dropOnTopElevation | **none** | boolean / float | — | copied from the catalogue in the constructor, persisted in XML |

Derived: `getPoints()`, `getGroundElevation()`, `isAtLevel()`, `isHorizontallyRotated()`, `getValueAddedTax()`, `getPriceValueAddedTaxIncluded()`, `isBottomLeftPointAt()` and so on. `clone()` resets `level` to `null`.

### 10.1 `HomeDoorOrWindow` (`model/HomeDoorOrWindow.java`)

| Property | Type | Evt | Note |
|---|---|---|---|
| wallThickness, wallDistance, wallWidth, wallLeft, wallHeight, wallTop | float (ratios to the door's size) | `WALL_THICKNESS`… | set by the dialog (`HomeFurnitureController`), not by the walls |
| sashes | `Sash[]` (copied) | `SASHES` | |
| cutOutShape | String (SVG) | `CUT_OUT_SHAPE` | |
| wallCutOutOnBothSides | boolean | `WALL_CUT_OUT_ON_BOTH_SIDES` | |
| widthDepthDeformable | boolean | `WIDTH_DEPTH_DEFORMABLE` | |
| boundToWall | boolean | `BOUND_TO_WALL` | **reset to `false` without an event** by `setX/setY/setAngle/setDepth` when the value changes; `duplicate()` sets it to `false` |

`boundToWall` is set by `PlanController.adjustPieceOfFurnitureOnWallAt`, which does `setAngle/setX/setY` then `setBoundToWall(...)`, and by `moveItems`, which recomputes it by geometric intersection with the walls. It is used for magnetism. Nothing in the model makes a door follow a wall.

### 10.2 `HomeLight` (`model/HomeLight.java`)

`power` (float, `POWER`); `lightSources` (copied `LightSource[]`, `LIGHT_SOURCES`); `lightSourceMaterialNames` (copied `String[]`, `LIGHT_SOURCE_MATERIAL_NAMES`, 7.0). The latter designates material names of the 3D model: it is a textual reference internal to the piece's `Content`.

### 10.3 `HomeShelfUnit` (7.2, `model/HomeShelfUnit.java`)

`shelfElevations` (copied `float[]`, `SHELF_ELEVATIONS`); `shelfBoxes` (copied `BoxBounds[]`, `SHELF_BOXES`).

### 10.4 `HomeFurnitureGroup` (`model/HomeFurnitureGroup.java`)

- **Own fields, all derived and recomputed by `updateLocationAndSize`**: `furniture`, `resizable`, `deformable`, `texturable`, `doorOrWindow`, `fixedWidth/Depth/Height`, `dropOnTopElevation`, `currency`.
- **Constructor**: removes each child's `level` and recomputes its elevation relative to the lowest level (`ELEVATION`/`LEVEL` events on the children, before the group is added to the home).
- **Propagation to children**: `setX/Y`, `setAngle`, `setWidth/Depth/Height`, `scale`, `setElevation` and `setModelMirrored` modify the children by relative delta. The internal listener is removed during the operation, then the group's setter fires its own event. `setVisible` and `setLevel` propagate the absolute value.
- **Relayed without a group event**: `setColor`, `setTexture`, `setModelMaterials`, `setShininess` and `setModelTransformations` are relayed to the children (if `texturable`, or `deformable` for transformations). The group's getters return `null`.
- **Refused operations**: `setIcon`, `setPlanIcon`, `setModel`, `setModelSize`, `setModelRotation`, `setModelFlags`, `setBackFaceShown` and `setStaircaseCutOutShape` throw `IllegalStateException`. `setPrice` throws `UnsupportedOperationException` if a child has a price.
- **Automatic recomputation**: `LocationAndSizeChangeListener` recomputes the group when a child fires X, Y, ELEVATION, ANGLE or `*_IN_PLAN`. The group then fires X/Y/ELEVATION/WIDTH… as a side effect.
- **Adding and removing children**: `addPieceOfFurniture` and `deletePieceOfFurniture` are **package-private**. Go through `Home.addPieceOfFurnitureToGroup` and `Home.deletePieceOfFurniture`. A group cannot become empty.

## 11. Cascades: controller listeners that modify the model

These are local mutations triggered by any modification, including a remote operation.

| Source | Trigger | Mutation |
|---|---|---|
| `viewcontroller/PlanController` (`furnitureSizeChangeListener`) | piece of furniture: `MODEL`, `MODEL_MIRRORED`, `MODEL_ROTATION`, `WIDTH`, `DEPTH`, `HEIGHT`, `ROLL`, `PITCH` | `setWidthInPlan/DepthInPlan/HeightInPlan` (3D computation, otherwise proportional for WIDTH) |
| `PlanController` (constructor) | `CollectionEvent` on levels | `observerCamera.setFixedSize(levels.size() >= 2)` |
| `PlanController.wallChangeListener` | a wall's geometry | deselects the wall if it is no longer at the selected level |
| `HomeController` (levels listener) | `ADD` of a level | `home.setSelectedLevel(newLevel)` |
| `HomeController3D` | `SELECTED_LEVEL`, elevation of the selected level | `observerCamera.setZ(...)` if `observerCameraElevationAdjusted` |
| `HomeController3D` | `SELECTED_LEVEL`, `ALL_LEVELS_VISIBLE` | `Level.setVisible` on all levels |
| `Home.addModelListeners` | a level's `ELEVATION`/`ELEVATION_INDEX` | silent re-sort of `Home.levels` |
| `HomeFurnitureGroup.LocationAndSizeChangeListener` | a child's X, Y, ELEVATION, ANGLE, `*_IN_PLAN` | the group's geometry |

Consequence (deduced): while applying a remote operation, mutations must be marked as "remote", cascades ignored, and `selectedLevel` restored (`Home.add*` uses `selectedLevel`, and adding a level changes it).

## 12. `HomeEnvironment` (`model/HomeEnvironment.java`)

| Property | Type | Evt | Nature |
|---|---|---|---|
| groundColor, groundTexture | int / `HomeTexture` | `GROUND_COLOR`, `GROUND_TEXTURE` | doc |
| backgroundImageVisibleOnGround3D | boolean | `BACKGROUND_IMAGE_VISIBLE_ON_GROUND_3D` | doc |
| skyColor, skyTexture | int / `HomeTexture` | `SKY_COLOR`, `SKY_TEXTURE` | doc |
| lightColor | int | `LIGHT_COLOR` | doc |
| ceilingLightColor (`setCeillingLightColor`, sic) | int | `CEILING_LIGHT_COLOR` | doc (photo rendering) |
| wallsAlpha | float | `WALLS_ALPHA` | doc (wall transparency in 3D; arguable) |
| drawingMode | enum | `DRAWING_MODE` | doc |
| subpartSizeUnderLight | float | `SUBPART_SIZE_UNDER_LIGHT` | doc |
| allLevelsVisible | boolean | `ALL_LEVELS_VISIBLE` | **view** (`HomeController3D.displayAllLevels/displaySelectedLevel`, no edit) |
| observerCameraElevationAdjusted | boolean | `OBSERVER_CAMERA_ELEVATION_ADJUSTED` | doc or view (marks `MODIFIED`) |
| photoWidth, photoHeight, photoAspectRatio, photoQuality | int / enum | `PHOTO_*` | rendering settings; with `VIEW_3D_RATIO`, the size depends on the local 3D view (`HomeController` then ignores these changes) |
| videoWidth, videoAspectRatio, videoQuality, videoSpeed, videoFrameRate | int / enum / float | `VIDEO_*` | rendering settings |
| cameraPath | `setVideoCameraPath(List<Camera>)` (copy) | `VIDEO_CAMERA_PATH` | doc (`duplicate()` cameras, new ids, `VideoPanel.recordCameraLocation`) |

`HomeController.addNotUndoableModificationListeners` marks the home modified for `STORED_CAMERAS`, `OBSERVER_CAMERA_ELEVATION_ADJUSTED`, `VIDEO_*`, `CEILING_LIGHT_COLOR`, `PHOTO_QUALITY`, `PHOTO_ASPECT_RATIO`, `PHOTO_WIDTH/HEIGHT` (except with `VIEW_3D_RATIO`) and `TIME`/`LENS` of the top and observer cameras. It is the most reliable indicator of what SH3D considers "document" without undo.

## 13. `Camera` / `ObserverCamera` (`model/Camera.java`, `model/ObserverCamera.java`)

| Property | Type | Evt | Note |
|---|---|---|---|
| name | String | `NAME` | stored cameras |
| x, y, z, yaw, pitch, fieldOfView | float | `X`, `Y`, `Z`, `YAW`, `PITCH`, `FIELD_OF_VIEW` | `setCamera(Camera)` = 6 setters |
| time | long (UTC) | `TIME` | rendering time (sun) |
| lens | enum (persisted by name) | `LENS` | |
| renderer | String | `RENDERER` | |
| fixedSize (`ObserverCamera`) | boolean | `WIDTH`/`DEPTH`/`HEIGHT` only if they change | derived from the number of levels (§11) |
| planScale (`ObserverCamera`) | float, transient | `WIDTH`/`DEPTH`/`HEIGHT` | view: follows the plan zoom (`PlanController.setScale`) |

`ObserverCamera.setZ` also fires `WIDTH/DEPTH/HEIGHT`, which are derived from z, `fixedSize` and `planScale`.

Nature (deduced): the active camera's position is modified continuously by 3D navigation without any edit (`HomeController3D`), and does not mark `MODIFIED`. It is **view**, per participant. Time and lens (`time`, `lens`) mark `MODIFIED`: a rendering setting, ambiguous. The visitor is selectable and movable in the plan (`PlanController.moveItems` posts no edit for a camera).

## 14. Value objects

| Class | Fields | Mutable? | Copies |
|---|---|---|---|
| `HomeTexture` | catalogId, name, creator, image (`Content`), width, height, xOffset, yOffset, angle, scale, fittingArea, leftToRightOriented | **`setFittingArea` (7.0) without event and without caller in SH3D**; `scale` is assigned only on read | `equals` ignores catalogId and creator |
| `HomeMaterial` | name, key, color, texture, shininess | no (`final`) | |
| `TextStyle` | fontName, fontSize, bold, italic, alignment | no (`alignment` is assigned only in the constructor and on read); `derive*Style` creates a new instance | internal instance cache |
| `Baseboard` | thickness, height, color, texture | no | `getInstance` + cache |
| `BackgroundImage` | image (`Content`), scaleDistance, scale points, xOrigin, yOrigin, invisible | no | |
| `HomePrint` | orientation, paper, margins, furniture/plan/view3DPrinted, **printedLevels (List<Level>)**, planScale, header/footerFormat | no, but `printedLevels` is an `unmodifiableList` **not copied** from the caller's list | references `Level`s |
| `Sash` | xAxis, yAxis, width, startAngle, endAngle | no | |
| `LightSource` | x, y, z, color, diameter | no | |
| `Transformation` | name, matrix (4×3) | `final`, but **the constructor keeps the caller's array**; `getMatrix()` copies | |
| `BoxBounds` | xLower … zUpper | no | |
| `Content` (`tools/URLContent`…) | URL | no | `equals` on the URL: local to each machine |

These objects are shared between several model objects (same texture, same 3D model `Content`). They must be replaced, never modified.

## 15. `Compass` (`model/Compass.java`)

`x`, `y`, `diameter`, `visible`, `northDirection`, `latitude`, `longitude` (float/boolean, event of the same name); `timeZone` (String id, `TIME_ZONE`, `IllegalArgumentException` if null). The constructor initialises `timeZone = TimeZone.getDefault()` and the latitude/longitude from that time zone. A `new Home()` therefore differs from one machine to another: the compass must come from the host's snapshot (deduced).

## 16. Custom home properties that are view state

All are written by `controller.setHomeProperty(...)` → `Home.setProperty`, and persisted in `Home.xml` (`<property>`). They go through the same mechanism as plugin properties.

| Key | Written by |
|---|---|
| `com.eteks.sweethome3d.SweetHome3D.PlanScale` | `PlanController.setScale` (on every zoom) |
| `…SweetHome3D.PlanViewportX/Y`, `…FurnitureViewportY`, `…MainPaneDividerLocation`, `…CatalogPaneDividerLocation`, `…PlanPaneDividerLocation` | `swing/HomePane` |
| `<3D view class>.detachedView`, `.detachedViewX/Y/Width/Height`, `.detachedViewDividerLocation` | `swing/HomePane` |
| `…SweetHome3D.FrameX/Y/Width/Height/Maximized`, `…ScreenWidth/Height` | `HomeFramePane` |
| `…SweetHome3D.ExpandedGroups`, `…SweetHome3D.ColumnWidths` | `swing/FurnitureTable` |
| `com.eteks.sweethome3d.swing.PhotoPanel.PhotoDialogX/Y/Width/Height`, `…PhotosPanel.PhotoDialogX/Y`, `…VideoPanel.VideoDialogX/Y/Width/Height` | photo/video panels |

Deduced: filtering by the `com.eteks.sweethome3d.` prefix (plus the `.detachedView*` suffixes) is enough for SH3D's keys. Keys set by other plugins are of unknown nature.

## 17. Relations between objects

| Relation | Stored? | Where | Notes |
|---|---|---|---|
| object → level | yes | `level` of Wall, Room, Polyline, DimensionLine, Label, furniture | imposed by `Home.add*` = `selectedLevel`; `null` without levels; a group's children have the group's level |
| wall ↔ wall | yes, two independent pointers | `Wall.wallAtStart/wallAtEnd` | XML: `wallAtStart`/`wallAtEnd` = id; reciprocity depends on the controller |
| group → children | yes | `HomeFurnitureGroup.furniture` (ordered list, nestable) | collection events with index -1 and without the group (`sh3d-plugin-api.md`) |
| door/window → wall | **no** | — | cut-out computed at render time (`j3d/Wall3D`, intersection of shapes); `boundToWall` is only a flag |
| room → walls | **no** | — | points copied at creation (`PlanController.computeRoomPointsAt`) |
| dimension line → measured object | **no** | — | coordinates only |
| print → levels | yes | `HomePrint.printedLevels` | XML `printedLevel level=id` |
| home → selected level, active camera | yes | `Home.selectedLevel`, `Home.camera` | view |
| light → materials | by name | `HomeLight.lightSourceMaterialNames` | names internal to the 3D model |
| wall → pattern | by name | `Wall.pattern` | catalogue of the local preferences |
| everything → `Content` | yes | textures, models, icons, background images, `Content` properties | shared; local URLs |

## 18. Derived values not to be synchronised as a source

- **Shapes and metrics**: `getPoints()` of all objects, areas, lengths, `isAtLevel`, `getGroundElevation` and the `*Cache` caches.
- **Order of `Home.levels`**: derived from `elevation` then `elevationIndex`.
- **`Level.visible`** and `Level.isViewableAndVisible()`.
- **A group's geometry and properties** (x, y, width, depth, height, elevation, resizable, …). Only the name, angle and non-geometric properties of the group belong to the group itself (deduced).
- **`widthInPlan/depthInPlan/heightInPlan`**: recomputed locally, but with a proportional fallback if the 3D model is not loaded (`PlanController`). Synchronising them from the host, while ignoring the local cascade, avoids divergences (deduced).
- **`ObserverCamera.fixedSize`, `planScale` and its dimensions**.
- **`modelSize`** (size of the `Content`) and **`modelCenteredAtOrigin`** (set on load).
- **`Home.version`, `name`, `modified`, `recovered`, `repaired`, `furnitureAdditionalProperties`, `visualProperties`**.

## 19. Unnotified changes and detection

| Change | Possible detection (deduced) |
|---|---|
| `HomeDoorOrWindow.boundToWall` reset to false by `setX/Y/Angle/Depth` | reread `isBoundToWall()` on every `X`/`Y`/`ANGLE`/`DEPTH` event of the door |
| `modelTransformations` (`MODEL_MATERIALS` event) | on `MODEL_MATERIALS`, compare `getModelTransformations()` and `getModelMaterials()` with the last known state |
| `Polyline.setVisibleIn3D(false)` resets the elevation to `null` | on `VISIBLE_IN_3D`, reread `getElevation()` |
| `Home.deleteLevel` rewrites `print` | on a level's `DELETE`, reread `home.getPrint()` |
| `setModelSize`, `setModelCenteredAtOrigin`, `setFittingArea`, `setVersion`, `setVisualProperty` | no caller during editing (load only), except `setVersion` on save: ignore |
| home properties with an unknown name | compare `getPropertyNames()`/`getProperty()` on every `UndoableEditEvent`, on every home event, or by periodic polling on the EDT |
| silent re-sort of `Home.levels` | recomputable: do not synchronise the order |
| modifications through `getPropertyNames().remove(...)` or mutation of a shared array (`Transformation`, `HomePrint.printedLevels`) | no reliable detection apart from periodic comparison; non-standard usage |

## 20. Per-participant view state

Not to be synchronised (deduced, unless stated):
- **Selection**: `selectedItems`, `allLevelsSelection`.
- **Selected level**: `selectedLevel`. It is persisted, but it is navigation state; it conditions `Home.add*`.
- **Cameras**: `camera` (top or visitor), position of `topCamera` and `observerCamera`, `ObserverCamera.planScale`. Stored cameras and the video path, on the other hand, are document.
- **3D visibility**: `HomeEnvironment.allLevelsVisible`, `Level.visible`.
- **Furniture table**: `furnitureSortedProperty`, `furnitureDescendingSorted`, `furnitureVisibleProperties`.
- **Home properties**: view keys listed in §16.
- **`PlanController`**: `MODE`, `SCALE` (zoom), `MODIFICATION_STATE`.
- **`UserPreferences`** (outside the `.sh3d`): unit, magnetism, grid, rulers, default font, defaults for new walls and rooms (thickness, height, pattern, floor colour), `AERIAL_VIEW_CENTERED_ON_SELECTION_ENABLED` (which moves the top camera according to the selection), `EDITING_IN_3D_VIEW_ENABLED`, and so on. These values are copied into the object at its creation (`PlanController.createWall` and `createRoom`), then become part of its state.

To be decided: `basePlanLocked`, `Level.viewable`, `observerCameraElevationAdjusted`, photo/video settings, cameras' `time`/`lens`. SH3D persists them and marks some of them as modifying the document.

## 21. Objects created by the controllers

- **Drawing**: `WallDrawingState`, `RoomDrawingState`, `PolylineDrawingState` and `DimensionLineDrawingState` (`PlanController`) call `createWall`/`createRoom`/`createPolyline`/`createDimensionLine`. These methods **add the object to the home** from the first segment, modify it on every mouse move and delete it on Escape, or on validation if a room has fewer than 3 points. The edit is posted only at the end.
- **Properties set after the `ADD`**: wall joins in `createWall`, `ceilingVisible` in `createAndSelectRoom`.
- **Drag and drop from the catalogue** (`DragAndDropState`): visual feedback only (`setDraggedItemsFeedback`), without model mutation.
- **Drag-duplicate**: adds copies during the gesture (`sh3d-plugin-api.md`).
- **Mutations outside gestures**: stored cameras are created by `HomeController3D.storeCamera` (via `duplicate()`), video path cameras by `VideoPanel.recordCameraLocation`. No undo in either case. The visibility states of levels and of the visitor belong to the cascades of §11.

---

## Unknowns

- **Modification dialogs** (`HomeFurnitureController`, `WallController`, `RoomController`…): the exact order of setters has not been audited. For example, the furniture dialog restores `boundToWall` after moving the door. Intermediate states visible to listeners remain possible.
- **`*_IN_PLAN` after a remote operation**: not checked whether the computation by `getView().getPieceOfFurnitureSizeInPlan` is synchronous in all cases (3D model not yet loaded, `ModelManager`), nor whether two machines obtain identical values down to the float.
- **Replaying a group's geometry**: the idempotence of "children then group" is deduced from reading (no-op if the value is equal). It is not tested, notably for `setWidth/Depth/Height`, whose children do not fire `*_IN_PLAN` directly.
- **Order of collections whose events have no index** (`walls`, `dimensionLines`, `labels`, `polylines`; `addPolyline(p, index)` does insert at an index): not checked whether the order has a visible effect (stacking in the plan).
- **`PatternsCatalog`**: not checked whether it can differ from one installation to another (pattern not found → ignored by `HomeXMLHandler`).
- **Custom properties set by other plugins**: their nature (document or view) is unknown by construction.
- **`HomeTexture.fittingArea`**: no caller of `setFittingArea` in SH3D 7.6.1. Unknown whether SH3D JS or Online use it.
- **`io` package classes** (`HomeXMLHandler`, `DefaultHomeInputStream`): only the points cited have been read. Other silent corrections on load are possible.
