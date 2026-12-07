# Sweet Home 3D: reusing the XML format (`HomeXMLExporter` / `HomeXMLHandler`) as a network codec

Research of 2026-12-05 for the host-guests protocol ticket. Question: for the transmitted values (object snapshots at creation, property groups on modification), can SH3D's XML format be reused by applying it to fragments wrapped in `<home>…</home>` (option A), or is a hand-written binary codec needed (option B)? Reminder: Java serialization is excluded (RCE on deserialization).

Sources: official archive `SweetHome3D-7.6.1-src.zip` (SourceForge, `SweetHome3D-source/SweetHome3D-7.6.1-src/`), read without executing anything. Paths are relative to `src/com/eteks/sweethome3d/`, line numbers from 7.6.1. Complements `sh3d-plugin-api.md` §7, `sh3d-model-inventory.md` and `sh3d-contents.md`, without repeating them. "inferred" = conclusion drawn from reading, not tested with SH3D. The measurements of §5 were made with the JDK alone (OpenJDK 21, macOS), without SH3D code.

## Summary

1. **Writing an isolated object: yes**, through a subclass of `HomeXMLExporter`. All per-type write methods are `protected` (`writePieceOfFurniture`, `writeWall`, `writeRoom`, `writePolyline`, `writeDimensionLine`, `writeLabel`, `writeLevel`, `writeCamera`, `writeCompass`, `writeEnvironment`, `writeBackgroundImage`, `writePrint`, `writeTexture`, `writeMaterial`, `writeTextStyle`, `writeBaseboard`) and `XMLWriter` is public. Two overrides are **mandatory**:
   - `getId(Object)` (protected): without it, an object that has a level causes a **`NullPointerException`** (`writeAttribute("level", null)`), and wall junctions are **silently lost**;
   - `getExportedContentName(Object, Content)` (protected): without it, `savedContentNames` (package-private) is `null` and **all content attributes (`model`, `icon`, `planIcon`, `image`) are silently omitted**. Overriding it lets us write our asset identifier (SHA-1 digest).
2. **Reading a fragment back: yes, but through post-processing.** `HomeXMLHandler` always builds a **temporary** `Home` and adds the objects read to it. The `createXxx` factories are **`private`** (except `createPrint`). The usable hooks are:
   - `resolveObject(object, element, attributes)` (protected), called for **each** object created, values included. It gives access to the raw attributes (`level`, `wallAtStart`, `wallAtEnd`);
   - `parseContent(element, attributes, attributeName)` (protected), through which **all** contents go: this is where our digest resolver plugs in;
   - `set*Attributes` (protected), which apply **all** attributes, default values included.

   References to objects absent from the document are **reset to `null`** (level) or ignored (joined walls): they must then be linked to the objects of the live home, by id.
3. **Coverage**: the format covers **all** the "doc" properties of `sh3d-model-inventory.md`, including custom properties (`String` and `Content`) and the fields fixed at creation (`resizable`, `deformable`, `texturable`, `horizontallyRotatable`, `doorOrWindow`, `dropOnTopElevation`). Gaps:
   - the **price** and **`movable`** of a **group** are written but not read back;
   - the **name**, the **`renderer`** and the custom properties of the **top and observer** cameras are written but not read back;
   - **control characters** in a string are not escaped (malformed XML), and `\t`/`\r` in an attribute come back as a space;
   - a piece of furniture of a **foreign subclass** (another plugin) is written under an unknown tag and ignored on reading.
4. **Safety**:
   - SH3D parses with `SAXParserFactory.newInstance()` **without any hardening** (`io/DefaultHomeInputStream.java:370`). Under the JDK, external entities are resolved by default (checked on JDK 21: an entity `SYSTEM 'file:///etc/hosts'` is read).
   - **We can harden it ourselves**: we create the parser and call `parse(in, handler)`. `disallow-doctype-decl` does no harm, since the exporter never writes a DOCTYPE.
   - **No class instantiation by name** in the XML path: no `class` attribute, no reflection. The class is chosen by an `if/else` on 5 literal tag names, and enums go through `valueOf`.
   - **But** `parseContent` does `new URLContent(new URL(value))` on **any URL** in the document (`file:`, `http:`, `jar:http:`, UNC on Windows). Without an override, a malicious peer makes the receiver read local files or contact arbitrary hosts (SSRF, NTLM leak). It is not an RCE, but **overriding `parseContent` is mandatory**.
5. **Size and cost**:
   - a typical furniture snapshot is **~0.5 KB** in XML;
   - a move (x, y, angle) **cannot** go through `HomeXMLHandler`, which requires a complete element. In ad hoc XML, it is **~105 bytes**; in binary, **30 bytes** with a 16-byte UUID, less with a session handle;
   - SAX parse with a reused parser: **~2 to 4 µs** per message (measured, JDK 21), versus ~45 to 100 µs if the factory is recreated each time. Binary decoding: ~0.02 µs;
   - with 30 ms batches and 5 participants, both options are **negligible** in throughput as in CPU.
6. **Binary codec**: it takes about **12 composite value types**, **9 enums**, **6 array shapes**, **3 kinds of references** and `Content` (list in §6), plus a **per-class table** of ~200 properties, and one constructor per class for the snapshots.
7. **Main consequence** (inferred): **modifications** require a property → getter/setter table on the plugin side anyway, because `HomeXMLHandler` cannot apply a subset of attributes to an existing object. Option A therefore only saves the encoding of **snapshots** (15 classes) and **value types**. The rest of the codec has to be written in both cases.

---

## 1. Writing an isolated `HomeObject` with `HomeXMLExporter`

### 1.1 What is accessible

- `ObjectXMLExporter<T>` (`io/ObjectXMLExporter.java`) is a public abstract class. It has a public `writeElement(XMLWriter, T)`, as well as protected `getTag`, `writeAttributes` and `writeChildren`. `getTag` derives the tag from the **simple class name**, without the `Home` prefix: `HomeDoorOrWindow` → `doorOrWindow`, `HomeShelfUnit` → `shelfUnit`, `ObserverCamera` → `observerCamera`.
- `HomeXMLExporter` (`io/HomeXMLExporter.java`) is a public class, with an implicit public constructor. Its protected write methods:

| Method | Line | Notes |
|---|---|---|
| `writePieceOfFurniture(XMLWriter, HomePieceOfFurniture)` | 369 | delegates to the protected inner class `PieceOfFurnitureExporter`; recursive for groups (nested children) |
| `writeWall`, `writeRoom`, `writePolyline`, `writeDimensionLine`, `writeLabel` | 579-784 | |
| `writeLevel` | 344 | background image included |
| `writeCamera(XMLWriter, Camera, String attribute)` | 308 | `id` written only if `attribute` ∉ {`observerCamera`, `topCamera`} |
| `writeCompass`, `writeEnvironment` | 284, 182 | **without `id`**: fixed ids (`sh3d-plugin-api.md` §4) |
| `writeBackgroundImage`, `writePrint` | 224, 246 | |
| `writeTexture(…, String attribute)`, `writeMaterial(…, Content model)`, `writeTextStyle`, `writeBaseboard` | 832, 555, 789, 809 | value types only |

- `writeProperties(XMLWriter, HomeObject)` and `writeProperty(…)` are **private** (l. 859, 873). They are called inside each `writeXxx`: an object's custom properties are therefore written automatically. The **home's** properties, however, are only written by `writeChildren(Home)`: to transmit them on their own, we must write them ourselves (`<property name value/>`, trivial with `XMLWriter`).
- `XMLWriter` (`io/XMLWriter.java`): `public XMLWriter(OutputStream)` writes the `<?xml version='1.0'?>` header and encodes in UTF-8. `writeStartElement`, `writeEndElement` and `writeAttribute` are public, and `flush()` must be called at the end.

Recipe (inferred): subclass `FragmentExporter extends HomeXMLExporter`; `w.writeStartElement("home"); w.writeAttribute("version", "7400"); writePieceOfFurniture(w, piece); w.writeEndElement(); w.flush();`, to be run on the EDT, since the exporter reads the model.

To avoid: `writeElement(XMLWriter, Home)` on the live home. Its `writeAttributes` calls `home.setVersion(CURRENT_VERSION)` (l. 114), a silent mutation, and it writes the whole home.

### 1.2 What breaks without an override

| Point | Code | Effect on a fragment | Fix |
|---|---|---|---|
| Level and wall ids | `getId(Object)` (l. 81) reads `levelIds`/`wallIds`, filled **only** by `writeElement(Home)` (l. 97-107) | `level`: `writer.writeAttribute("level", null)` → `replaceByEntities(null)` → **NPE** (furniture l. 384, walls, rooms, polylines, dimension lines, labels; `printedLevel` l. 272). `wallAtStart`/`wallAtEnd`: guarded by `if (id != null)` (l. 590, 597) → **junction lost without error** | override `getId`: `return object == null ? null : ((HomeObject)object).getId();` |
| Content names | `getExportedContentName` (l. 907) returns `null` if `savedContentNames == null`; the setter is **package-private** (l. 73) | attributes `model`, `icon`, `planIcon`, `image` (textures, background images) and `value` of `Content` properties **omitted**; on reading, `image` is `#REQUIRED` in the DTD, but `parseContent` then returns `null` without error | override `getExportedContentName(owner, content)`: return the asset identifier (for example `sha1:<base64>`). The owner is provided (piece of furniture, texture, background image, `HomeObject`) |
| Version | the handler's `createHome` reads `version`; otherwise `new Home()` is `CURRENT_VERSION` (`model/Home.java:432`) | no consequence; writing `version` documents the format | write `version='7400'` |

### 1.3 Useful writing details

- Floats go through `String.valueOf(float)` (`XMLWriter.writeFloatAttribute`), which round-trips exactly with `Float.parseFloat`. Only the coefficients of `modelRotation` and of `Transformation` matrices are rounded to 0, 1 or -1 below 1E-6 (`floatToString`, l. 892).
- Colours are written as `%08X`, and read back with `Long.parseLong(…, 16)`.
- Default values are not written (`writeBooleanAttribute(name, v, default)`…). The handler then applies **its** default value (§2.3).
- The escaping of `XMLWriter.replaceByEntities` (l. 217) covers `& < ' "` and `\n`. **It escapes neither `\t`, nor `\r`, nor the control characters U+0000-U+001F** (see §3.2).

## 2. Reading a fragment back with `HomeXMLHandler`

### 2.1 How it works

`HomeXMLHandler extends org.xml.sax.helpers.DefaultHandler` (`io/HomeXMLHandler.java:470`):
- `startElement("home")` → `createHome` (**private**, l. 900) → `new Home(...)`, passed through `resolveObject` → `setHome`.
- At the end of each element, `endElement` (l. 594) does `createXxx` (private) → `resolveObject` → `setXxxAttributes` (protected), then `this.home.addXxx(obj)` and `obj.setLevel(this.levels.get(levelId))` (l. 657-714).
- `endDocument` (l. 844) links `printedLevels` and wall junctions, **only between objects of the document** (`this.joinedWalls`, `this.home.getLevels()`).
- `getHome()` (public) returns the built home.

Available protected hooks:

| Hook | Called for | Use for a fragment |
|---|---|---|
| `resolveObject(Object, String element, Map attributes)` (l. 892) | `Home`, `Level`, `Camera`, furniture and groups, `Wall`, `Room`, `Polyline`, `DimensionLine`, `Label`, and the values `HomeTexture`, `HomeMaterial`, `TextStyle`, `Baseboard`, `BackgroundImage`, `HomePrint`, `Sash`, `LightSource`, `Transformation` | **record** the referenced ids (`level`, `wallAtStart`, `wallAtEnd`); also retrieve isolated values (§2.4) |
| `parseContent(String element, Map attributes, String attributeName)` (l. 1929) | each content: icons and model of furniture, `image` of textures and background images, `type="CONTENT"` properties | **asset resolver** (§2.3) |
| `setHomeAttributes`, `setCompassAttributes`, `setCameraAttributes`, `setLevelAttributes`, `setPieceOfFurnitureAttributes`, `setWallAttributes`, `setRoomAttributes`, `setPolylineAttributes`, `setDimensionLineAttributes`, `setLabelAttributes` | after creation | of little use: they read **private** state stacks (`textures`, `materials`, `textStyles`, `properties`) |
| `createPrint` | `print` | only protected factory |
| `setHome(Home)` | | change the root element |
| `startElement` / `endElement` / `endDocument` (public, SAX) | | interception possible before or after `super` |

`setEnvironmentAttributes`, all other `createXxx` factories, `setProperties` and the `parse*` methods are **private**.

### 2.2 References to the live home

- **Level**: `this.levels` (private) is only filled by the document's `<level>` elements. For a piece of furniture or a wall whose level is not in the fragment, `setLevel(this.levels.get(id))` sets **`null`**.
  - Solution (inferred): in `resolveObject`, record `object → attributes.get("level")`; after the parse, find the live level by id and do `setLevel` when inserting into the live home. This is done anyway, since `Home.add*` imposes `selectedLevel` (`sh3d-plugin-api.md` §5).
- **Joined walls**: `joinedWalls` (private) is only resolved between walls of the document (l. 868-884). An absent id is ignored without error. Solution: record `wallAtStart`/`wallAtEnd` in `resolveObject`, then link to the live walls by id. Reciprocity must be set explicitly (`sh3d-model-inventory.md` §9).
- **Children of a group**: they are **nested** in the group's element and built by the handler (stack `groupsFurniture`, l. 568 and 663). A group snapshot therefore contains complete snapshots of its children, not references.
  - Grouping existing furniture (in SH3D: `DELETE` of the pieces then `ADD` of a group containing **the same instances**, `sh3d-plugin-api.md` §3) would give the receiver **new instances, with the same ids**. The old ones must then be deleted (inferred).
  - Substituting the live instance in `resolveObject` is possible, but `setPieceOfFurnitureAttributes` would modify it (events on the live model) and the `HomeFurnitureGroup` constructor would remove its level. It is not advised (inferred).
- **Do not return the live home from `resolveObject(home, "home", …)`**: at the end, `setHomeAttributes` would overwrite `name`, `selectedLevel`, `camera`, `basePlanLocked`, the sort and `backgroundImage` (set to `null` if absent, l. 934). The temporary home must be kept, then the object transplanted: `clone()` keeps the id and resets `level` and the junctions to `null`, or else delete the object from the temporary home before adding it to the live home. The temporary home sets a listener on its levels (`model/Home.java:450-476`): do not reuse its `Level` instances as they are (inferred).
- **Singleton objects** (`environment`, `compass`, cameras `topCamera`/`observerCamera`): the handler applies them to the instances of the **temporary home** (l. 606, 608, 632-642). The values must then be copied into the live home, through setters.

### 2.3 Contents: plugging in our resolver

- Default behaviour of `parseContent` (l. 1929-1979):
  1. `new URLContent(new URL(value))` if the value is an absolute URL, **whatever it is**;
  2. otherwise `contentContext.lookupContent(name)`, but `setContentContext` and `HomeContentContext` are **package-private** (l. 516), hence inaccessible;
  3. otherwise, lookup of a catalog resource with the same `catalogId` (`isSameContent`, by jar entry name);
  4. otherwise `SAXException("Missing URL base")`.
- **Override** (inferred): `parseContent` receives `attributes`, which includes `catalogId`. It returns the local `Content` associated with the digest, reusing **the same instance** per digest (`sh3d-contents.md` §5.1). If the asset is not there yet, it throws a `SAXException`. Since the parse is synchronous, **the asset must be available before applying the snapshot**. The alternative (provisional content then replacement) requires rebuilding the `HomeTexture`, `HomeMaterial` and `BackgroundImage` instances, which are immutable.
- **Wall pattern**: resolved by name in `preferences.getPatternsCatalog()` (l. 1506-1513), and ignored if unknown. The plugin's preferences must be passed to the constructor. `new HomeXMLHandler()` without preferences creates a `DefaultUserPreferences(false, null)` (l. 510), which does not read the catalogs (`io/DefaultUserPreferences.java:61-75`).

### 2.4 No partial update

- The `set*Attributes` methods apply **all** properties. An absent attribute becomes the default value, for example:
  - `setNameVisible("true".equals(null))` → `false`, `setVisible(true)` (l. 1346, 1359);
  - `room.setFloorColor(null)`, `setFloorTexture(null)` (l. 1565-1566);
  - `wall.setHeight(null)`, `setArcExtent(null)` (l. 1490-1492).

  And the factories **require** the mandatory attributes (`parseFloat` raises "Missing float attribute": `width`, `depth`, `height` of a piece of furniture, coordinates of a wall…).
- Consequence: a "group of modified properties" cannot be applied by `HomeXMLHandler` to an existing object. To apply it, a complete temporary object would have to be parsed, then the wanted properties copied through their getters and setters. A **property → getter/setter table** is therefore needed on the plugin side, whatever the option chosen (inferred).
- Possible reuse for **values** (inferred, not tested): `resolveObject` is called for `HomeTexture`, `HomeMaterial`, `TextStyle`, `Baseboard`, `Sash`, `LightSource` and `Transformation`, even when the element is directly under `<home>` (the `textures` and `textStyles` stacks already exist). The value of a complex property (for example `LEFT_SIDE_TEXTURE`) can therefore be encoded with `writeTexture` on the sender side, and captured in `resolveObject` on the receiver side. Points (`<point>`) do not go through `resolveObject`.

### 2.5 Reusing an instance

`startDocument` (l. 521) clears neither `printedLevelIds`, nor `textures`, nor the `properties`/`textStyles` stacks. `printedLevelIds` is **never** cleared. **One handler per message** must therefore be created, which is cheap if it is given the preferences (inferred).

## 3. Coverage of persisted properties

### 3.1 Comparison with `sh3d-model-inventory.md`

| Class | Covered (written **and** read back) | Gaps |
|---|---|---|
| `Home` | `version`, `name`, `camera`, `selectedLevel`, `wallHeight`, `basePlanLocked`, `furnitureSortedProperty`, `furnitureDescendingSorted`, `String` properties, `furnitureVisibleProperty`, `backgroundImage`, `print`, `storedCamera` | `Home.setProperty` only accepts `String`s; the handler ignores a `Content` property of the home (l. 927) |
| `Level` | everything (`id`, `name`, `elevation`, `floorThickness`, `height`, `elevationIndex`, `visible`, `viewable`, background image, properties) | — |
| `Wall` | everything, including `pattern` (by name), nullable `height`/`heightAtEnd`/`arcExtent`, baseboards, `topColor` | `symmetric` (not persisted, already noted in the inventory) |
| `Room`, `Polyline`, `DimensionLine`, `Label` | everything (for a polyline, `visibleIn3D` = presence of `elevation`; `dashPattern` only if `CUSTOMIZED`) | — |
| `HomePieceOfFurniture` | everything, including `catalogId`, `creator`, `license`, `information`, `modelSize`, `modelCenteredAtOrigin`, `modelFlags`, `modelRotation`, `modelTransformations`, `*InPlan`, `price`, `valueAddedTaxPercentage`, `currency`, `staircaseCutOutShape`, `dropOnTopElevation` and the **fields fixed at creation** `resizable`, `deformable`, `texturable`, `horizontallyRotatable`, `doorOrWindow` (passed to the `Catalog*` constructor, l. 1250-1316) | `pitch`/`roll` are only read back if `isHorizontallyRotatable()` (consistent with the model) |
| `HomeDoorOrWindow` | `wallThickness`, `wallDistance`, `wallWidth/Left/Height/Top`, `cutOutShape`, `wallCutOutOnBothSides`, `widthDepthDeformable`, `boundToWall` (set **after** x/y/angle, hence preserved), `sashes` | `horizontallyRotatable` is not written: it is always `false` (`model/CatalogDoorOrWindow.java:789`) |
| `HomeLight`, `HomeShelfUnit` | `power`, `lightSources`, `lightSourceMaterialNames`; `shelfElevations`, `shelfBoxes` | — |
| `HomeFurnitureGroup` | children, `name`, `angle`, `modelMirrored`, `visible`, `catalogId`, `description`, `information`, `license`, `creator`, name style, properties; the geometry is recomputed from the children | **`price`**: written (l. 433-441) but **not read back**. The own price of a group without priced children (`HomeFurnitureGroup.setPrice`) is lost. **`movable`**: written but **not read back** for a group, recomputed as the AND of the children (`model/HomeFurnitureGroup.java:114`), whereas `setMovable` (3.1) allows another value |
| `Camera` (stored, video path) | everything (`id`, `name`, `lens`, x/y/z, `yaw`, `pitch`, `fieldOfView`, `time`, `renderer`, properties) | — |
| `topCamera`, `observerCamera` | position, `time`, `lens`, `fixedSize` | **`name`, `renderer` and custom properties**: written but **not read back**. The handler only copies `setCamera` (6 fields), `time`, `lens` and `fixedSize` (l. 632-642; `model/Camera.java:351`). This is view state according to the inventory (§13), so probably without consequence |
| `Compass`, `HomeEnvironment` | everything | — |
| Values | `HomeTexture` (including `fittingArea`, `leftToRightOriented`, `catalogId`, `creator`), `HomeMaterial`, `TextStyle`, `Baseboard`, `BackgroundImage`, `HomePrint`, `Sash`, `LightSource`, `Transformation`, `BoxBounds` | — |
| Custom properties of `HomeObject`s | `String` and `Content` (`type="CONTENT"`), on all objects, including environment, compass and cameras | see §3.2 |

### 3.2 Fidelity gaps of the format itself

- **Control characters**: `replaceByEntities` only escapes `& < ' "` and `\n`. A string containing U+0001…U+001F (except `\t`, `\n`, `\r`), for example in a plugin property or a label text, produces **malformed** XML: the parse fails at the receiver. In an attribute, `\t` and `\r` are normalized to a space by any XML parser (attribute value normalization). In the text of a `Label`, `\r\n` becomes `\n` (inferred from the XML 1.0 rules). Lone surrogates become `?` (`OutputStreamWriter`).
- **Foreign subclasses**: the tag comes from `getClass().getSimpleName()` (`ObjectXMLExporter.getTag`). A piece of furniture of a subclass defined by another plugin is written under a tag that the handler ignores (`if/else` on 5 names, l. 648-652). The object is lost. It is rare, but SH3D behaves the same way on a `.sh3d` (inferred).
- **Old files**: the handler still converts legacy attributes (`backFaceShown`, `doorOrWindow='true'` on `pieceOfFurniture`, `version` < 5500 for `modelCenteredAtOrigin`). This has no effect on fragments written by 7.x.

## 4. Safety of the XML path

### 4.1 Parser

- SH3D: `SAXParserFactory.newInstance().newSAXParser()` **without any option** (`io/DefaultHomeInputStream.java:370-372`). This is also the case in `j3d/DAELoader.java:182` (Collada models) and in `viewcontroller/HomeController.java:3298`, which only does `setValidating(false)`. `lib/` contains no third-party XML parser and no `META-INF/services/javax.xml.parsers.*`: the JDK implementation (internal Xerces) is the one used.
- Measured (JDK 21, default factory): an external entity `<!ENTITY e SYSTEM 'file:///etc/hosts'>` is **resolved** and its content delivered to `characters`. The default behaviour of the embedded JDKs 8/11/15 should be the same (inferred, not checked). The JDK's `jdk.xml.*` limits (entity expansion) apply by default (inferred from the JAXP documentation, not checked here).
- **Hardening on the plugin side**: we create the `SAXParser` and call `parse(InputStream, handler)`, so everything is under our control:
  - `factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)`, plus `external-general-entities` and `external-parameter-entities` at `false`, `XMLConstants.FEATURE_SECURE_PROCESSING` at `true`, `setXIncludeAware(false)`. Measured on JDK 21: a DOCTYPE is then **rejected**. The exporter never writes a DOCTYPE (`XMLWriter`, l. 43), so this hardening costs nothing;
  - defence in depth: `DefaultHandler` implements `EntityResolver`, and the subclass can override `resolveEntity` to throw an exception;
  - bound the message size **before** the parse. `characters` accumulates into an unbounded `StringBuilder` (l. 589).

### 4.2 Instantiation by name

- None: no `class` attribute in the DTD (l. 79-464), no `Class.forName`, `newInstance` or reflection in `HomeXMLHandler`, `HomeXMLExporter`, `ObjectXMLExporter` or `XMLWriter` (search in the code). The instantiated classes form a closed set, chosen by literal tag name. Enums go through `valueOf`, and an unknown value is ignored (`try/catch IllegalArgumentException`). The pattern is looked up by name in the local catalog.
- **Residual surface (inferred)**:
  - **Arbitrary URLs** through `parseContent`. A `Content` pointing to `file:`, `http:`, `jar:http:` or `file://host/share` (UNC) would be opened by the rendering (`ModelManager`, `TextureManager`), which opens the way to SSRF, NTLM hash leaks on Windows and reading local files. These files would then be embedded in the host's `.sh3d` (`INCLUDE_ALL_CONTENT`) or sent back by our asset layer. **Overriding `parseContent` closes this path**, since all contents go through it.
  - **Unvalidated values**: `Float.parseFloat` accepts `NaN`, `Infinity` and hexadecimal floats. Array sizes (`point`, `sash`, `material`…) are not bounded. Business validation remains to be done, in both options.
  - **Outside the codec**: received assets are parsed by SH3D's loaders. `DAELoader` uses the same unhardened parser: a `.dae` model received from a peer can contain an XXE (local file read at loading, or outgoing request). To be handled in the assets ticket, for example by rejecting DTDs in received `.dae` files before handing them to SH3D (inferred).

## 5. Size and parse cost

Sample files written by hand, in the order and with the attributes that `PieceOfFurnitureExporter.writeAttributes` emits for a catalog piece of furniture (UUID ids, contents named `sha1:<base64>`):

| Message | Size |
|---|---|
| Furniture snapshot (`<?xml…?><home version='7400'><pieceOfFurniture id level catalogId name creator model icon planIcon x y angle width depth height modelSize license/></home>`) | **491 bytes** (387 gzipped); more with materials, transformations, properties or texture |
| Move in ad hoc XML (`<set id='pieceOfFurniture-<uuid>' x y angle/>`), **not readable by `HomeXMLHandler`** | **105 bytes** |
| Move in binary (`DataOutputStream`: op 1 B + UUID 16 B + mask 1 B + 3 `float`) | **30 bytes**; ~18 with a 4-byte session handle |

Micro-benchmark (JDK 21, hardened `SAXParser` reused with `reset()`, handler that copies the attributes into a `HashMap` like `HomeXMLHandler.startElement`; 3 × 200,000 iterations after warm-up):

| Operation | Cost per message |
|---|---|
| SAX, furniture snapshot | ~3.6 µs |
| SAX, ad hoc XML move | ~2.1 µs |
| SAX with `SAXParserFactory.newInstance()` + `newSAXParser()` on each message | ~45 to 100 µs |
| Binary decoding of the move | ~0.02 µs |

- `HomeXMLHandler` adds the construction of the objects: a `Catalog*`, the piece of furniture and about twenty setters, on a temporary `Home`. Inferred: a few more µs, and still under 20 µs with a reused parser.
- **Order of magnitude for the session** (inferred):
  - 5 participants moving continuously, with one batch every 30 ms, make ~170 messages/s;
  - in ad hoc XML, that is ~18 KB/s and < 1 ms of CPU per second;
  - in binary, ~5 KB/s and a negligible cost.

  Both are **negligible on a LAN**. The only measurable pitfall is recreating the SAX factory on each message (~×20).

## 6. Option B: types to encode

Based on `sh3d-model-inventory.md` and the constructors re-read here.

**Scalars**: `boolean`, `int`, `long` (`Camera.time`), `float`, nullable `Float`/`Integer`/`Long` (wall heights, colours, `shininess`, `modelSize`, `pitch` of a `Label`), nullable `String`, `BigDecimal` (`price`, `valueAddedTaxPercentage`).

**Enums (9)**: `Polyline.CapStyle`, `JoinStyle`, `DashStyle`, `ArrowStyle`; `TextStyle.Alignment`; `Camera.Lens`; `HomeEnvironment.DrawingMode`; `AspectRatio`; `HomePrint.PaperOrientation`. The furniture table sort is a name (`String`). Encoding by name is recommended, for compatibility between versions (inferred).

**Arrays (6 shapes)**:
- `float[][]` of points (`Room`, `Polyline`, at least 1 or 2 points);
- `float[3][3]` `modelRotation`;
- `float[]` (`dashPattern`, `shelfElevations`);
- `String[]` (`lightSourceMaterialNames`);
- `List<String>` (`furnitureVisibleProperties`);
- `List<Camera>` (`storedCameras`, `cameraPath`).

**Composite value types (12)**:

| Type | Fields |
|---|---|
| `HomeTexture` | catalogId, name, creator, image (`Content`), width, height, xOffset, yOffset, angle, scale, fittingArea, leftToRightOriented |
| `HomeMaterial` (array) | name, key, color?, texture?, shininess? |
| `TextStyle` | fontName?, fontSize, bold, italic, alignment |
| `Baseboard` | thickness, height, color?, texture? |
| `BackgroundImage` | image, scaleDistance, 4 scale coordinates, xOrigin, yOrigin, visible |
| `HomePrint` | orientation, 6 paper dimensions, 3 booleans, `printedLevels` (references), planScale?, header?, footer? |
| `Sash` (array) | 5 floats |
| `LightSource` (array) | x, y, z, color, diameter? |
| `Transformation` (array) | name, 3×4 matrix |
| `BoxBounds` (array) | 6 floats |
| `Camera` (in the lists) | id, name, lens, x, y, z, yaw, pitch, fieldOfView, time, renderer, properties |
| custom properties | `Map<String, String | Content>` |

**References (3 + 1)**: level (id), wall (id, for junctions), children of a group (nested snapshots). Contents are added to these, designated by their digest (`sh3d-contents.md` §4). The wall pattern (`TextureImage`) is designated by its name in the local catalog.

**Snapshots**: 15 classes, each to be built with the right constructor. The fields fixed at creation go through `Catalog*` (`CatalogPieceOfFurniture`, `CatalogDoorOrWindow`, `CatalogLight`, `CatalogShelfUnit`, with 25 to 30 arguments each, l. 1274-1316), and the order of the setters matters (`boundToWall` last, `visibleIn3D` before `elevation`, pitch and roll only if horizontal rotation is allowed).

Size of the work (inferred): ~12 value encoders plus a table of about 200 properties. The property tables and the application order must be written **also** with option A (§2.4). What option A actually spares: the 15 snapshot constructors, the 12 value encoders, and keeping up with future SH3D fields (the XML format evolves with the application).

---

## Unknowns

- **Nothing was executed with SH3D**: the exporter subclass, the handler subclass (`resolveObject` + `parseContent` + relinking by id), the transplant through `clone()` and the capture of isolated values in `resolveObject` (§2.4) are deduced from reading. A first prototype should do the round trip export → parse → field-by-field comparison, for each class of §3.1.
- **Stability of `HomeXMLExporter`/`HomeXMLHandler` between versions**: not compared (only the classes of `sh3d-contents.md` §8 were). These are `io` classes, with no API guarantee. A 7.5 peer and a 7.6.1 peer have the same format (`sh3d-plugin-api.md`, header), but a version gap between the host and a guest is not covered.
- **XML defaults of the embedded JDKs 8/11/15** (resolution of external entities, `jdk.xml.*` limits): measured only on JDK 21. The proposed hardening makes the question moot for our parser, not for SH3D's (`DefaultHomeInputStream`, `DAELoader`).
- **Actual cost of `HomeXMLHandler`** (construction of the `Catalog*` and setters): not measured, only estimated.
- **Order of the events** triggered at the receiver by the transplant (`clone`, `add`, `setLevel`, junctions): not audited. It interacts with the cascades described in `sh3d-model-inventory.md` §11.
