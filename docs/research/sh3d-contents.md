# Sweet Home 3D: reading, identifying, transmitting and recreating contents (assets)

Research of 2026-12-05 for ticket `06-contents-in-session`. Primary sources only, read-only:
- the official archive `SweetHome3D-7.6.1-src.zip`. The `src/...` paths are relative to `SweetHome3D-7.6.1-src/`, under `src/com/eteks/sweethome3d/` unless stated otherwise;
- for signature stability: the same files extracted from the official archives `SweetHome3D-5.3-src.zip` (2016) and `SweetHome3D-6.4-src.zip` (SourceForge, `SweetHome3D-source/`).

This document complements `sh3d-plugin-api.md` §6 and does not repeat what is established there. "deduced" = conclusion drawn from reading the code, not tested.

## Summary

1. **All contents actually present in a model are `URLContent`s.** There are 6 such classes in 7.6.1:
   - `URLContent`, `TemporaryURLContent`, `ResourceURLContent` and `SimpleURLContent` (package `tools`, guaranteed API);
   - `HomeURLContent` (`io`, package-private);
   - `FileUserPreferences.PreferencesURLContent` (`io`, `private static`).

   No other implementation of `Content` exists in the sources (search for `implements Content`, `extends *URLContent` and `new Content()`).
2. **A content's byte unit is not always a single stream.** `DefaultHomeOutputStream.writeHome` applies 4 rules:
   - (a) multi-part `ResourceURLContent` in a jar: all the entries of the entry's **folder**;
   - (b) `HomeURLContent` whose entry contains a `/`: all the entries of the **first segment** (`N/`);
   - (c) any other `jar:` `URLContent` that is not a `SimpleURLContent` (the case of `TemporaryURLContent`, `PreferencesURLContent`, `URLContent`): **all the entries of the zip**;
   - (d) otherwise, `openStream()` alone.

   A plugin that wants the same bytes must apply the same rules.
3. **SH3D's SHA-1 digest is invariant from one machine to another and from one representation to another** (deduced, with strong presumption):
   - it covers only the **concatenated bytes** of the "significant" entries, sorted by name;
   - it excludes `LICENSE.TXT` and includes neither names nor lengths;
   - the same model gives the same digest whether it is a catalogue `ResourceURLContent`, an imported `TemporaryURLContent`, or a `HomeURLContent` read back from a `.sh3d`.

   Indirect proof: on every open, `HomeContentContext.lookupContent` compares the digest recomputed on the `HomeURLContent` with the one written in the `ContentDigests` entry, which had been computed on the original representation. If they differed, every file would be declared damaged.
4. **The digest is accessible** through `ContentDigestManager.getInstance().getContentDigest(content)` (public, but in `io`, not guaranteed). It can also be recomputed with the `tools` classes alone. The only difficulty is recognising `HomeURLContent`, which is package-private: the class name must be tested (deduced).
5. **Recreating a content at another participant's** (deduced):
   - write the bytes into a temporary file (simple content) or into a temporary zip containing **only** the content's entries, with relative names;
   - then build `new TemporaryURLContent(url)`, or `new TemporaryURLContent(new URL("jar:" + zipUrl + "!/" + entry))` for a zip.

   This is exactly what the import wizard does (`swing/ImportedFurnitureWizardStepsPanel.copyToTemporaryOBJContent`). SH3D displays it, then embeds it on save, in `INCLUDE_ALL_CONTENT` as well as in `INCLUDE_TEMPORARY_CONTENT`. The digest of the recreated content equals that of the original (deduced from point 3).
6. **The application always saves with `INCLUDE_ALL_CONTENT`** (`SweetHome3D.getHomeRecorder`: `new HomeFileRecorder(0, false, prefs, false, true, true)`). **Everything** is therefore embedded in the `.sh3d`, including the default catalogue's `ResourceURLContent`s. Nothing is only referenced. A guest's local copy is therefore self-contained as soon as they save it with SH3D.
7. **The default catalogue's contents exist on every 7.6.1 installation.** They are `ResourceURLContent`s pointing to `Furniture.jar` or `Textures.jar`, but their URL contains the installation path, which varies. To avoid transferring their bytes, send `catalogId` + digest, then look locally for the piece or texture with the same id and check its digest (deduced). This is the mechanism of `HomeContentContext.findUserPreferencesContent`, which compares by digest.
8. **A whole home can be written to a stream and read back from a stream** with `DefaultHomeOutputStream` and `DefaultHomeInputStream` (`io`, public):
   - reading **copies the whole stream into a temporary file**, then creates `HomeURLContent`s pointing into it;
   - it reads the stream **until EOF**, since `CopiedInputStream.close` copies the rest. On a socket, a bounded stream (length framing) must therefore be supplied (deduced).
9. **There is no guaranteed access to the application's `HomeRecorder`**: `Plugin` does not expose `HomeApplication`, and `HomeController` has no `application` getter. `HomeFileRecorder` works only with file names or URLs. On the other hand, `HomeController.open(String)` (`viewcontroller`, guaranteed) reads with the application's recorder, which accepts a URL (`acceptUrl = true`).
10. **Stability**: between 6.4 and 7.6.1, the files concerned are identical code-wise, except for 6 robustness lines in `DefaultHomeInputStream` and an `isSignificant` added in a development-only case in `ContentDigestManager`. Between 5.3 and 7.6.1, the changes are **purely additive** for public signatures, and the digest semantics are already the same in 5.3.
11. **Temporary files**: `OperatingSystem.createTemporaryFile` (`tools`, guaranteed) creates the file in SH3D's session temporary folder and calls it with `deleteOnExit`. Session folders older than 7 days are purged by subsequent launches. A content referenced by the model or by the undo stack must not be deleted during the session (deduced).

---

## 1. Where `Content`s appear in the model

Fields of type `Content` or carrying `Content`s (`grep` of the fields of `model/*.java`, excluding the catalogue):

| Holder | Field | Typical origin → class |
|---|---|---|
| `HomePieceOfFurniture` | `icon`, `planIcon`, `model` | default catalogue → `ResourceURLContent`; import → `TemporaryURLContent`; "My furniture" → `PreferencesURLContent`; file read back → `HomeURLContent` |
| `HomeTexture` (left/right walls, `Room` floor and ceiling, `Baseboard`, `HomeEnvironment` ground/sky, `HomePieceOfFurniture.texture`, `HomeMaterial.texture`) | `image` | textures catalogue → `ResourceURLContent`; import → `TemporaryURLContent`; texture extracted from a model → `SimpleURLContent`; read back → `HomeURLContent` |
| `BackgroundImage` (`Home`, `Level`) | `image` | import → `TemporaryURLContent` (`swing/BackgroundImageWizardStepsPanel`) |
| `HomeObject` (7.2) | `Content` properties (`setProperty(String,Object)`) | additional properties dialog → `TemporaryURLContent` (`swing/HomeFurniturePanel`, line ~1646); plugin |
| `Home.groundTexture` | `HomeTexture` (field kept for backward compatibility) | — |

Places where contents are created (`grep "new TemporaryURLContent|copyToTemporaryURLContent|new SimpleURLContent|new ResourceURLContent"`):

- **Imported model, single file** (OBJ+MTL on disk, 3DS, DAE…): loaded, then rewritten as OBJ into a temporary zip `import*.zip` with its MTL and textures (`OBJWriter.writeNodeInZIPFile`). Result: `TemporaryURLContent("jar:<import.zip>!/<name>.obj")` (`ImportedFurnitureWizardStepsPanel.updateController` → `copyToTemporaryOBJContent`).
- **Model imported from a zip**: the user's zip is copied as is (`copyToTemporaryURLContent`). The content becomes `TemporaryURLContent("jar:<copy>!/<first loadable entry>")`. The **whole** zip, including files unrelated to the model, then becomes part of the content (same method, `zipIn.getNextEntry` loop).
- **Icon of an imported piece of furniture**: PNG generated in `icon*.png` → `TemporaryURLContent` (`swing/ModelPreviewComponent.getIcon`). Import does **not** create a `planIcon` (`ImportedFurnitureWizardController`, l. 197-203).
- **Texture coming from a model**, when its materials are modified: `new SimpleURLContent(textureImageUrl)`, where the URL points to an entry of the model's zip (`j3d/ModelManager.getMaterials`, l. ~1579). It is wrapped in `new HomeTexture(new CatalogTexture(null, name, image, -1, -1, creator))`.
- **Default catalogue**: `ResourceURLContent(DefaultFurnitureCatalog.class, "/com/eteks/sweethome3d/io/resources/…", multiPartModel)`. The constructor takes `multiPartModel#N=true` for models stored in a folder (`io/DefaultFurnitureCatalog.getContent`). For a `.sh3f` library: `ResourceURLContent(new URL("jar:" + sh3f + "!" + file), multiPart)`, where the `.sh3f` is copied to a temporary file if it is modifiable (`readPluginFurnitureCatalog`). Same pattern for textures (`DefaultTexturesCatalog.getContent`, never multi-part).
- **"My furniture" and imported textures kept in the catalogue**: copied into the preferences folder → `PreferencesURLContent`. For a `jar:`, **the whole zip** is copied (`io/FileUserPreferences.putContent`).
- **`.sh3d` file read back**: `HomeURLContent("jar:<temporary copy of the .sh3d>!/N[/…]")` (`io/HomeContentContext.lookupContent`).
- **Repair contents**: if an entry is damaged, `HomeController` replaces it with `REPAIRED_IMAGE_CONTENT`, `REPAIRED_ICON_CONTENT` or `REPAIRED_MODEL_CONTENT`, internal `ResourceURLContent`s.

## 2. The `Content` classes and how they are handled

| Class | Package, visibility | Byte unit on save (`DefaultHomeOutputStream.writeHome`) | Entry name in the `.sh3d` (`HomeContentObjectsTracker.replaceObject`) | Embedded with `INCLUDE_TEMPORARY_CONTENT`? |
|---|---|---|---|---|
| `TemporaryURLContent`, not `jar:` | `tools`, public | the stream (`writeZipEntry`) | `N` | yes |
| `TemporaryURLContent`, `jar:` | same | **all** the zip's entries (`writeZipEntries`) | `N/<full entry name>` | yes |
| `URLContent` / `PreferencesURLContent`, `jar:` | `tools` public / `io` private | **all** the zip's entries | `N/<entry name>` | **no** (raw URL in `Home.xml`) |
| `URLContent` / `PreferencesURLContent`, other | same | the stream | `N` | no |
| `ResourceURLContent`, multi-part, `jar:`, entry in a folder | `tools`, public | entries starting with the entry's folder, **subfolders included** (`writeResourceZipEntries`) | `N/<file name>` | no |
| `ResourceURLContent`, other | same | the stream | `N` | no |
| `SimpleURLContent` (5.2) | `tools`, public | the stream, **even if `jar:`** | `N` | yes |
| `HomeURLContent`, entry `N/…` | `io`, package-private | entries starting with the **first** segment `N/` (`writeHomeZipEntries`) | `N'/<rest>` | yes |
| `HomeURLContent`, entry `N` | same | the stream | `N'` | yes |

Notes drawn from the same code:
- The inclusion condition is: `TemporaryURLContent || HomeURLContent || SimpleURLContent || (INCLUDE_ALL_CONTENT && Content)`. In `INCLUDE_ALL_CONTENT` mode, even a `Content` implementation foreign to SH3D is embedded, as a single stream.
- A non-embedded content is written into `Home.xml` by `HomeXMLExporter.getExportedContentName` as its raw URL: `jar:` + `getFile()`, or `toString()`. In the `Home` entry, it is serialised as is.
- **Deduplication**: before assigning a new index, `replaceObject` looks for an already-seen content for which `ContentDigestManager.equals` is true. If so, it reuses the same entry name. Two `Content`s with identical bytes are therefore written only once.
- In the serialised `Home` entry, each embedded content is replaced by `new URLContent("jar:file:temp!/" + name)` (`HomeObjectOutputStream.replaceObject`). On read, `HomeObjectInputStream.resolveObject` recognises this prefix and calls `HomeContentContext.lookupContent(name)`.
- `HomeXMLHandler.parseContent` first tries `new URL(value)`, which gives a `URLContent` for an absolute URL. Otherwise it calls `lookupContent`. Without a context, it looks for a catalogue resource with the same `catalogId`.

## 3. Reading a content's bytes (plugin)

`Content` offers only `openStream()`. The other information comes from `URLContent` (`tools`, guaranteed): `getURL()`, `isJAREntry()`, `getJAREntryURL()`, `getJAREntryName()`, `getSize()`. `ResourceURLContent.isMultiPartResource()` completes it.

Algorithm that reproduces SH3D's byte unit (deduced from the rules of §2, without resorting to `io`):

```
if !(c instanceof URLContent) || !u.isJAREntry() || c instanceof SimpleURLContent
    → a single stream: c.openStream()
zip = u.getJAREntryURL()          // file:… in practice
e   = URLDecoder.decode(u.getJAREntryName(), "UTF-8")   // getJAREntryName does not decode (javadoc)
if c instanceof ResourceURLContent
    if r.isMultiPartResource() && e.contains("/") → entries starting with e[0..lastIndexOf('/')+1]
    else → a single stream
else if c.getClass().getName().equals("com.eteks.sweethome3d.io.HomeURLContent")
    if e.indexOf('/') > 0 → entries starting with e[0..indexOf('/')+1]
    else → a single stream
else → all the zip's entries
```

Useful details:
- **Listing and reading entries**: open `new ZipFile(new File(zip.toURI()))`, as SH3D does (`ContentDigestManager.getZipURLEntries`, faster than `ZipInputStream`), with a fallback to `ZipInputStream(zip.openStream())` for non-`file:` URLs. The `jar:` URLs built by SH3D encode entry names with `URLEncoder.encode(...).replace("+", "%20")`, `/` included. Comparisons must therefore be made against the zip's **decoded** names.
- **Underlying file by class**:
  - `HomeURLContent`: the **temporary copy** of the `.sh3d` (`open*.sweethome3d`), not the user's file. `HomeFileRecorder.readHome` indeed passes a `FileInputStream`, and `DefaultHomeInputStream.readHome` copies the stream into `OperatingSystem.createTemporaryFile("open", ".sweethome3d")`.
  - `TemporaryURLContent`: an `import*.zip`, `temp*.ext` or `icon*.png` file in the temporary folder.
  - Catalogue `ResourceURLContent`: the installation's `Furniture.jar` or `Textures.jar` (`build.xml`, targets `furniture` and `textures`, moved into `lib/` or `Contents/app`).
- `URLContent.openStream` disables `JarURLConnection` caches when the zip is writable, so that the file can be closed and deleted, notably under Windows (comment in `URLContent.openStream`).
- **Size before transfer**:
  - `URLContent.getSize()` returns, for a `jar:` entry, **the uncompressed size of the whole zip**. For a `HomeURLContent`, that is therefore the size of **the whole `.sh3d`**.
  - `ContentDigestManager.getContentSize(Content)` (public, `io`) applies the folder rules.
  - For a furniture model, `HomePieceOfFurniture.getModelSize()` (5.5, `model` API) directly gives the uncompressed size of the model's files. It is filled in on read (`DefaultHomeInputStream.checkModelSizes`) and on import.
- **Thread**: a content is immutable, so its bytes can be read off the EDT (deduced). SH3D does so itself: saving writes a clone in a thread (`HomeController`, "Clone home to save it safely in a threaded task").

## 4. Identifying: `ContentDigestManager`'s SHA-1 digest

Source: `io/ContentDigestManager.java`.

- `getContentDigest(Content)` is `public synchronized`. The instance is a singleton (`getInstance()`). Results are cached in a `WeakHashMap<Content, byte[]>`, whose key uses `URLContent.equals`, that is URL equality.
- **Computation**: `MessageDigest("SHA-1")` is fed the bytes of each selected entry, one after another, with no name or separator (`updateMessageDigest`). The order is that of the entries **sorted by name** (`Collections.sort(zipUrlEntries)` in `getZipURLEntries`, `ZipEntryData.compareTo` on the name).
  - Multi-part `ResourceURLContent` in a jar: entries of the folder, subfolders included, except the folder itself, filtered by `isSignificant` (`getResourceContentDigest`).
  - `HomeURLContent` whose entry contains a `/`: entries of `N/`, filtered by `isSignificant` (`getHomeContentDigest`).
  - Other `jar:` `URLContent` that is not a `SimpleURLContent`: **all** the zip's significant entries (`getZipContentDigest`).
  - Otherwise: the stream (`computeContentDigest`).
  - `isSignificant` excludes only `LICENSE.TXT`, at the root or at the end of a path, case-insensitively.
- **Invariance** (deduced):
  - For each rule, the entries selected on save become exactly the `N/…` entries read back. Their sort order is preserved, since all names receive the same `N/` prefix, and their bytes are identical.
  - A `SimpleURLContent` or a simple content becomes a single `N` entry, with the same bytes.
  - The digest depends neither on the URL, nor on the installation path, nor on the entry names. It is therefore **identical on all machines** for the same bytes.
- **Internal uses**:
  - deduplication on save (§2);
  - `ContentDigests` entry: `Name: N…` / `SHA-1-Digest: <Base64>`, written by `writeHome` and read back by `HomeContentContext.readContentDigests`. It is used to detect a damaged entry, to replace it with a catalogue content with the same digest (`findUserPreferencesContent`), and to share it with the catalogue when `preferPreferencesContent` is `true`;
  - `setContentDigest` allows a digest to be pre-filled. The catalogue does so if the key `iconDigest#N` / `modelDigest#N` / `planIconDigest#N` exists, which is **the case for no entry** of the default `.properties` (0 occurrences of `Digest#`). A plugin could call it on a received content to avoid rereading the bytes (deduced). It would then trust the sender.
- **Pitfalls**:
  - an `IOException` during computation caches `INVALID_CONTENT_DIGEST` (an empty array). `equals` then returns `false`;
  - the method is `synchronized` on the singleton, so computing a large digest blocks all other calls, including those of an SH3D save (deduced);
  - `getZipURLEntries` is package-private.
- **Quality of the identifier** (deduced): SHA-1 over a concatenation without delimiters. A different split of the same bytes into entries gives the same digest. This is of no consequence for recognising contents, but it is not a security fingerprint.
- **Access without `io`**: the algorithm above can be recoded with `tools` + `java.security.MessageDigest` + `java.util.zip`, provided `HomeURLContent` is recognised by its class name (deduced).

## 5. Transmitting and recreating an equivalent content

### 5.1 `TemporaryURLContent` recipe (guaranteed API)

Deduced from the import wizard's code and from §2:
- **Simple content** (image, icon, OBJ without dependency): write the bytes into `OperatingSystem.createTemporaryFile("x", ext)` (`tools`, public), **keeping the extension**, like `TemporaryURLContent.copyToTemporaryURLContent`. Then `new TemporaryURLContent(file.toURI().toURL())`.
- **Multi-part content**: write a temporary zip containing **only** the unit's entries, with relative names (`N/` prefix or resource folder removed). Then `new TemporaryURLContent(new URL("jar:" + zip.toURI().toURL() + "!/" + URLEncoder.encode(primary, "UTF-8").replace("+", "%20").replace("%2F", "/")))`. The encoding is that of `ImportedFurnitureWizardStepsPanel` (line ~1301).
  - *Primary*: the entry pointed to by the original URL, stripped of the same prefix. It must be transmitted with the bytes, since it is the one `ModelManager` loads. The MTL and textures are resolved relative to it.
  - For a "whole zip" source (`jar:` `TemporaryURLContent` or `PreferencesURLContent`), send the whole zip. It may contain files unrelated to the model (§1).
- **Rendering**: `ModelManager.loadModel` accepts any `URLContent`, and copies any other `Content` to a temporary file. The rendering caches (`ModelManager.loadedModelNodes`, `TextureManager.contentTextures`, `IconManager.icons`) are `WeakHashMap<Content, …>`s. Reusing **the same instance** for the same digest avoids duplicate loads and files (deduced).
- **Saving**: a `TemporaryURLContent` is embedded in both modes. The zip is copied whole under `N/…`. On reading back, a `HomeURLContent` with the same digest is obtained (§4).
- **Do not build a home-made `Content` implementation** (for example in memory) (deduced):
  - it would be embedded only with `INCLUDE_ALL_CONTENT`;
  - it would always be a single stream, hence impossible for a multi-part model;
  - `ModelManager` would copy it to disk anyway.

### 5.2 Default catalogue contents: do not transfer the bytes

Deduced:
- `HomePieceOfFurniture.getCatalogId()` and `HomeTexture.getCatalogId()` (`model` API) give the catalogue id, for example `eTeks#bed140x190` (`id#1` of `io/DefaultFurnitureCatalog.properties`). The default catalogue has 178 `model#` entries and 26 texture `image#` entries.
- On the receiver side, go through `getUserPreferences().getFurnitureCatalog()` / `getTexturesCatalog()`, find the item with the same id, then compare the digest of its `getModel()` / `getIcon()` / `getPlanIcon()` / `getImage()` with the received digest.
- If they are equal, reuse this local `ResourceURLContent`. It will be embedded normally on save, since the application uses `INCLUDE_ALL_CONTENT`.
- Otherwise, request the bytes: modified catalogue, different `.sh3f` libraries, content modified by the user.
- Checking only the item found by id avoids computing the digests of the whole catalogue. The `io/resources` resources weigh 110 MB in the sources.

### 5.3 Variant: wrapping a content with the `.sh3d` format (`io`, not guaranteed)

Deduced from the code, not tested:
1. Create `new Home()` with a `Label` carrying `setProperty("c", content)` (`Content` properties, 7.2).
2. Write it with `new DefaultHomeOutputStream(out, 0, ContentRecording.INCLUDE_ALL_CONTENT, true, null)`. The resulting stream contains the `Home` entry, the `ContentDigests` and `0[/…]` entries: the exact unit SH3D would have written, with its digest.
3. Read it back with `new DefaultHomeInputStream(in, ContentRecording.INCLUDE_ALL_CONTENT, null, null, false).readHome()`. You get `label.getContentProperty("c")`, which is a **`HomeURLContent`**, as for an opened file.

Advantages: no rule to recode, and integrity is checked by `ContentDigests` on read (`HomeContentContext.lookupContent` → `DamagedHomeIOException` or `setRepaired`).

Drawbacks:
- depends on `io`;
- produces one temporary file `open*.sweethome3d` per received content;
- reads the stream until EOF (§7).

### 5.4 Plugging the content into the model

Only furniture has setters. "Value" objects are immutable (`sh3d-plugin-api.md` §3):
- **Furniture**: `HomePieceOfFurniture.setModel`, `setIcon` and `setPlanIcon` (6.5, fire MODEL, ICON and PLAN_ICON).
- **`HomeTexture`**: must be rebuilt. `new HomeTexture(TextureImage, xOffset, yOffset, angle, scale, fittingArea, leftToRightOriented)` copies the `catalogId` only if the argument is a `HomeTexture` or a `CatalogTexture`. To change the image while keeping the id, go through `new CatalogTexture(id, name, image, width, height, creator)` (`model/HomeTexture.java`, constructor l. 114).
- **`BackgroundImage`** and **`HomeMaterial`**: to be rebuilt the same way.

## 6. Saving the `.sh3d` at the host's and at the guest's

- **Application recorder**: `SweetHome3D.getHomeRecorder()` returns `new HomeFileRecorder(0, false, prefs, false, true, true)`:
  - compression 0;
  - `includeOnlyTemporaryContent = false`, hence `INCLUDE_ALL_CONTENT`;
  - `preferences` is used to repair damaged contents;
  - `preferPreferencesContent = false`;
  - `preferXmlEntry = true`, so the `Home` + `Home.xml` entries are written and `Home.xml` is read first;
  - `acceptUrl = true`.

  "Save and compress" uses the same configuration at level 9 (`getHomeRecorder(Type.COMPRESSED)`). Auto-save also uses `application.getHomeRecorder()` (`io/AutoRecoveryManager`, l. 264).
- **`HomeFileRecorder.writeHome(home, name)`**:
  1. writes into `save*.sweethome3d` (temporary file) with `DefaultHomeOutputStream`;
  2. checks disk space;
  3. copies the result **over** the target file, to keep its permissions;
  4. rereads the prefix to check the file (`isPrefixCorrect`).
- **No rewiring after saving**: `HomeController` saves a `home.clone()`, and the live home's `Content`s are not replaced. After a save, the host keeps its `TemporaryURLContent`s and `HomeURLContent`s, which point to the temporary files, and re-embeds them on every save. These files therefore remain readable throughout the session (deduced).
- **Consequences for the session** (deduced):
  - At **the host's**: a content received as a `TemporaryURLContent` is written into their real `.sh3d` on their next save, whatever the mode.
  - At **the guest's**: their local copy is saved by the same recorder. It embeds everything, including the catalogue's `ResourceURLContent`s, and is therefore self-contained.
  - A catalogue content (`ResourceURLContent`) is never "only referenced" by the application. It would be only with a recorder configured with `INCLUDE_TEMPORARY_CONTENT`, which the application never does.
- **Multi-part `jar:` cases**:
  - an imported zip is copied **whole** under `N/<name>`;
  - a multi-part catalogue model is reduced to its folder, under `N/<file>`;
  - a `HomeURLContent` `N/…` is copied with its folder;
  - a `SimpleURLContent` (texture extracted from a model) is written alone under `N`.

## 7. A whole home to or from a stream

- **Writing**: `new DefaultHomeOutputStream(out, level, ContentRecording.INCLUDE_ALL_CONTENT, true, new HomeXMLExporter()).writeHome(clone)`.
  - All these classes are public in `io`. `HomeXMLExporter` has an implicit public constructor.
  - `writeHome` opens a `ZipOutputStream` on `out`, ends with `zipOut.finish()` and **does not close** `out`.
  - The clone is made with `home.clone()` on the EDT, then written in another thread, as in `HomeController` (deduced for a plugin).
  - Contents are read through 8 KB buffers. No content is loaded entirely into memory.
- **Reading**: `new DefaultHomeInputStream(in, ContentRecording.INCLUDE_ALL_CONTENT, new HomeXMLHandler(prefs), prefs, false).readHome()`.
  - If the stream starts with `PK`, it is **copied whole** into `open*.sweethome3d` (`CopiedInputStream`). Validity is checked by reading each entry, and if necessary a file reduced to the valid entries is created (`part*.sh3d`).
  - The home is then read from `Home.xml`, or from `Home` if no handler is provided. Its contents become `HomeURLContent`s pointing to this copy.
  - **EOF required**: `isZipFileValidUsingInputStream` closes the `ZipInputStream`. This close calls `CopiedInputStream.close()`, which does "Copy remaining bytes" up to `-1`, then closes the underlying stream. On a socket, a stream bounded to the announced size, which does not close the socket, must therefore be passed (deduced).
  - The `DefaultHomeInputStream(File, …)` constructor reads the file **without copying**. The `HomeURLContent`s would then point to that file, which would break the contents if it were overwritten or deleted. The application does not use it (deduced).
- **`HomeRecorder` / `HomeFileRecorder`**:
  - `HomeRecorder` (`model`, guaranteed) works only with names (`writeHome(Home, String)`, `readHome(String)`, `exists`);
  - `HomeFileRecorder.writeHome` necessarily writes a `File`;
  - `readHome` accepts a URL if `acceptUrl` is `true`, the 6-argument constructor not existing in 5.3;
  - a plugin cannot obtain the application's recorder through the API: `Plugin` has no `getApplication`, `HomeController.application` is private with no getter (search for `getApplication` in `plugin`, `viewcontroller` and `model`). It can only instantiate its own `HomeFileRecorder` (`io`).
- **Lead for a guest's arrival** (tickets 07/09, deduced, not tested):
  - `HomeController.open(String)` (`viewcontroller`, guaranteed) reads with `application.getHomeRecorder()`, which has `acceptUrl = true`, then opens a **new window**;
  - a guest could therefore open a received `.sh3d` written to a file, or even an `http://host/...` URL;
  - but `home.getName()` is then that name, and a plain "Save" would write `new File(name)`. For a URL, that path is absurd.

## 8. Guaranteed API or not, and stability

- The developer guide allows only `plugin`, `model`, `tools` and `viewcontroller`: "Don't rely on their API [swing, j3d, io, …], as it may still change in the future with no guarantee of upward compatibility" ([Plugin developer guide](https://www.sweethome3d.com/pluginDeveloperGuide.jsp)).
- **Guaranteed**:
  - `Content`, `HomeRecorder`, `HomeApplication`, `Home.clone` (`model`);
  - `URLContent`, `TemporaryURLContent` (`copyToTemporaryURLContent`), `ResourceURLContent`, `SimpleURLContent`, `OperatingSystem.createTemporaryFile` (`tools`);
  - `HomeController.open(String)` (`viewcontroller`).
- **Not guaranteed (`io`)**: `ContentDigestManager`, `DefaultHomeOutputStream`, `DefaultHomeInputStream`, `ContentRecording`, `HomeFileRecorder`, `HomeXMLExporter`, `HomeXMLHandler`. `HomeURLContent`, `HomeContentContext` and `PreferencesURLContent` are not even accessible.
- **Measured diff** (lines of code excluding comments, files extracted from the official archives):

| File | 6.4 → 7.6.1 | 5.3 → 7.6.1 (public signatures) |
|---|---|---|
| `DefaultHomeOutputStream` | identical | identical |
| `DefaultHomeInputStream` | +6 lines (catching `IllegalArgumentException("MALFORMED")`) | addition of `isPrefixCorrect()` and of `protected resolveObjectInputStreamObject` |
| `HomeFileRecorder` | identical | addition of the 6-argument constructor (`acceptUrl`) |
| `ContentDigestManager` | `isSignificant` added to the "resource outside a jar" case (development) | addition of `getContentSize` |
| `ContentRecording`, `HomeURLContent`, `HomeContentContext`, `HomeRecorder`, `TemporaryURLContent` | identical | identical |
| `URLContent`, `SimpleURLContent` | identical | addition of `getSize()` |
| `ResourceURLContent` | identical | identical (whitespace only) |

  The digest semantics (folder rules, `isSignificant`, exclusion of `SimpleURLContent`) and the per-type handling on save are already present in 5.3 (5.3 archive: `io/ContentDigestManager.java` l. 125-249, `io/DefaultHomeOutputStream.java` l. 209-395). The copyright headers date `DefaultHomeOutputStream` and `DefaultHomeInputStream` from 2008, `ContentRecording` from 2012 and `ContentDigestManager` from 2014. The `ContentDigests` entry dates from 4.4 (comment in `HomeContentContext.readContentDigests`).
- Inferred: despite the lack of guarantee, these `io` classes have in fact been stable since at least 5.3. The main risk is that a future format change modifies their behaviour, more than their signatures.

## 9. Size, memory, temporary files

- **Orders of magnitude**:
  - the default catalogue's resources weigh 110 MB (`src/com/eteks/sweethome3d/io/resources`);
  - 38 files exceed 1 MB, the largest weighs 5.6 MB (`simple-door-4.obj`);
  - an import from a zip embeds the user's whole zip;
  - the application saves without compression (level 0);
  - inferred: an imported model can weigh tens of MB, and a `.sh3d` hundreds.
- **Memory**: all the SH3D code concerned reads and writes as streams with 8 KB buffers: `writeZipEntry`, `updateMessageDigest`, `copyToTemporaryURLContent`, `CopiedInputStream`. Nothing is loaded entirely into memory. Inferred: the plugin must do the same (transfer in chunks), and avoid `byte[]`s the size of a content (Java 8, SH3D's default heap unknown).
- **CPU and disk cost**:
  - a save computes the digest of each content (deduplication + `ContentDigests`), then copies its bytes. A content is therefore read at least twice, the digest staying cached as long as the instance lives;
  - reading a home back from a stream writes a full copy to disk, then rereads everything to validate the zip.
- **Temporary files** (`tools/OperatingSystem`):
  - `createTemporaryFile` creates the file in `<application folder>/work/7400-<session UUID>/` (subfolder `temporarySubFolder`, overridable by the property `com.eteks.sweethome3d.tools.temporarySubFolder`) and calls it with `deleteOnExit()`;
  - a timer updates the session folder's modification date every minute;
  - at the next launch, `7400-*` folders older than 7 days are deleted after 10 minutes;
  - `deleteTemporaryFiles()` empties the session folder.
- **Cleanup on the plugin side** (deduced):
  - use `OperatingSystem.createTemporaryFile` to benefit from this cleanup;
  - do **not** delete a temporary file as long as a `Content` may still reference it: model, undo/redo stack, clipboard, rendering `WeakHashMap` caches;
  - deduplicate by digest on the receiver side, so that the same asset received several times creates only one file and one instance;
  - writing received entries into a zip rather than extracting them to disk avoids hostile `../` paths (zip slip). Announced sizes must still be bounded.

---

## Unknowns

- **None of the "deduced" paths has been executed**: recreation through `TemporaryURLContent`, digest equality after transfer, wrapping via a mini-home, `HomeController.open` on a URL. The first prototype should check `getContentDigest(original) == getContentDigest(recreated)` on a model imported from a zip, a multi-part catalogue model, a `SimpleURLContent` texture and a content read back (`HomeURLContent`).
- **Folder entries in zips** (names ending with `/`): they are listed by `getZipURLEntries` and copied by `writeZipEntries`. I have not checked what `openStream` returns on such a `jar:` entry. They do not change the digest if they are empty (inferred).
- **The guest's catalogue**: it may differ from the host's (added `.sh3f` libraries, furniture deleted from the catalogue by the user, "My furniture"). I have not checked whether deleting a piece of furniture from the default catalogue removes it from `getFurnitureCatalog()`. A fallback to transferring the bytes must therefore always be planned.
- **`catalogId` of textures coming from a model**: `null`, since `CatalogTexture(null, …)` is used in `ModelManager.getMaterials`. These contents therefore always go through the digest and the bytes.
- **Heap size and disk limits**: the JVM's maximum memory depending on the installers has not been checked. The behaviour of the Mac App Store sandbox regarding the `work` temporary folder has not been checked either (`sh3d-plugin-api.md` notes that writes are restricted to the container).
- **`HomeController.open(String)` with a URL**: reading seems possible, but the behaviour of "Save" on a home named by a URL has not been tested. Probably an error, or a file at a strange path (inferred).
- **Version 5.3 and earlier**: only 5.3, 6.4 and 7.6.1 have been compared. Intermediate versions are assumed to follow the same additive trajectory.
