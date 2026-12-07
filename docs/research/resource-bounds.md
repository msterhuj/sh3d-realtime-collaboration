# Resource bounds of received contents

Research of 2026-12-05 for ticket `14-resource-bounds`. Threat: an authenticated participant sends a content that exhausts the receiver's memory, disk or time without executing anything: zip with a high compression ratio, very large number of entries, image with huge dimensions in a small file, OBJ of hundreds of MB, whole home at arrival.

Sources:
- official archive `SweetHome3D-7.6.1-src.zip` (SourceForge, SHA-256 `b82de760…beee6`). Paths relative to `src/com/eteks/sweethome3d/` unless stated otherwise, line numbers from 7.6.1. Heap settings: `build.xml`, `install/`;
- Java 3D: `TextureLoader` from `j3dutils`, repository `hharrison/java3d-utils`, branch `master` (1.6.2), `src/com/sun/j3d/utils/image/TextureLoader.java`. SH3D embeds `lib/java3d-1.6/j3dutils.jar` 1.6.2a (manifest);
- JDK: OpenJDK 21.0.1's `src.zip` (`java.desktop/com/sun/imageio/plugins/{png,jpeg,wbmp}/…`, `java.desktop/javax/imageio/ImageIO.java`, `java.base/java/util/zip/ZipInputStream.java`);
- real corpora, downloaded on 2026-12-05: the 1,330 model zips listed on [sweethome3d.com/freeModels.jsp](https://www.sweethome3d.com/freeModels.jsp) (128 MB; 26 `reallusion/` zips are served truncated at 256 KiB and were set aside, leaving 1,304), and the 11 `.sh3d` homes of [the gallery](https://www.sweethome3d.com/gallery.jsp) (5.9 to 74.9 MB).

Complements `sh3d-contents.md` (§5: re-creation through `TemporaryURLContent`; §9: "bound the announced sizes"), `xml-hardening.md` and `absolute-urls-in-models.md` (zip always rebuilt by the receiver, per-entry check pass), without repeating them.

Labels: **measured** = executed here; **read** = read in the cited source; **inferred** = conclusion drawn from reading, not executed. Measurement environment: macOS arm64. Corpora, image headers and zips: OpenJDK 21.0.1, JDK alone. Loaders: Corretto 17.0.9, with `OBJLoader`, `DAELoader`, `TextureManager` and `ModelManager` from SH3D 7.6.1 **compiled from source** (`--release 8`), the Java 3D 1.6.2a jars and the JOGL natives `lib/java3d-1.6/macosx` from the archive. **Java 8 was not executed** (the local JDK 8 is x86_64 and the machine has no Rosetta). The durations hold for this machine.

## Summary

1. **SH3D bounds nothing on reception** (read). Loaders, `TextureManager`, `IconManager`, `PlanComponent` and `DefaultHomeInputStream` read and decode without any limit on size, entries or dimensions. Only the **import wizards** read the dimensions in the header and *offer* to reduce an image: texture beyond 640² px, background image beyond 10 Mpx. The user can keep the original. No uncaught exception handler is installed.
2. **A huge image fits in a small file, and the header is enough to measure it** (measured). A 216 KB PNG decodes to 8192² px, an 819 KB one to 16384² px (805 MB in RGB). Reading the header through `ImageReader` (same reader choice as `ImageIO.read`) costs 0.3 ms, whatever the announced size, including 65000² in JPEG. Beyond about 2³¹ bytes of pixels, the JDK fails fast, in 50 ms: `IllegalArgumentException: Invalid scanline stride` on 17, which `ImageIO.read` wraps in an `IIOException` on 21. Between "too much for the heap" and 2³¹, it goes to `OutOfMemoryError`.
3. **The cost of a texture depends on Java 3D's power-of-2 resizing** (read, measured). `TextureLoader` rounds each side to the nearest power of 2 and copies the image. 4096² and 4500² load with a 304 MiB heap. 6144² (brought to 8192²) passes with 640 MiB but not with 400. 8000² fails with 640 MiB, 10000² and 12000² pass with 1 GiB. 14000² (brought to 16384²) fails even with 2 GB.
4. **A loader's heap is not proportional to bytes** (measured). Minimum heap to load: a real 48.6 MB OBJ (gallery) between 128 and 192 MiB, i.e. about 4 times its size; a real 11.8 MB Collada under 64 MiB (under 5.4 times); an 8.8 MB OBJ tree between 128 and 192 MiB (15 to 22 times). On this last model, multiplied: 35 MB passes with 640 MiB, 44 MB does not; 62 MB passes with 1 GiB, 70 MB does not; 123 MB passes with 2 GB, 141 MB does not. Duration: 35 to 160 ms/MB.
5. **An `OutOfMemoryError` in a loader does not stop SH3D, but blocks the content** (measured). The loader thread dies with a trace on standard error. The observer is never called back, neither `modelUpdated` nor `modelError`. The EDT goes on and the next model loads. The entry stays in `loadingModelObservers`: any new request for the same content waits forever (read, `ModelManager.java:773-777`).
6. **Legitimate contents are small, with rare exceptions** (measured). Default catalog: content max 5.6 MB, 7 entries, images ≤ 1500 px per side (0.93 Mpx). 1,304 zips from the site: max 8.9 MB, 16 entries, 1.05 Mpx. Gallery: home max 183 MB uncompressed, 358 contents, content max 48.8 MB (48.6 MB OBJ), 18 entries, image max 10177×4951 (50.4 Mpx), names ≤ 87 bytes. Legitimate compression ratio ≤ 12.4 per entry.
7. **The zip is no longer a vector if the wire carries uncompressed bytes** (inferred from ticket 12, measured for the cost). The receiver always rebuilds the zip from the received entries. It therefore counts the real bytes as they come, and the compression ratio does not exist. If a peer's zip ever had to be decompressed (home sent as `.sh3d` at arrival), decompression stops at the bound: 64 MiB extracted from a 1 MB bomb (ratio 1029) in 130 ms. No ratio bound is needed.
8. **Chosen bounds** (§4): 64 MiB and 256 entries per content, names ≤ 1,024 bytes, 2²⁶ px (67 Mpx) per image, and per session 1 GiB and 4,096 received contents. They let through the whole catalog, the 1,304 zips and the 11 gallery homes. They are fixed, hence identical for everyone and checkable by the sender. No time bound: loaders cannot be interrupted, and time follows from sizes.
9. **Accepted limit**: with these bounds, a hostile or extreme content can still cause a transient `OutOfMemoryError` at a receiver with a small heap. This is the case of a very dense 40 to 64 MiB OBJ on a 640 MiB or 1 GiB heap, or of a 40 to 67 Mpx image on a 640 MiB heap. With 2 GB, both pass (measured). Preventing it without rejecting the gallery's 48.6 MB OBJ would require counting geometry (§5.2), not bytes.

**Recommendation**: check at the three points of §4.2: announcement, reception, per-entry pass before the `TemporaryURLContent`, the latter shared with tickets 11 and 12. About 50 lines plus a test table. Cost at reception: about 0.2 s for a 64 MiB content, 0.3 ms per image.

---

## 1. What SH3D does

### 1.1 Image decoding: no bound

All these sites call `ImageIO.read` on the whole content, without reading the dimensions first (read):

| Site | Content | Exceptions caught | Effect of an image that is too large |
|---|---|---|---|
| `j3d/TextureManager.java:243-298` (`loadTexture`), thread `texturesLoader` (pool size = number of processors) | textures of walls, floors, furniture… | `IOException` → `errorTexture`; `RuntimeException` rethrown except Java 3D's `ImageException` (l. 286-296) | `OutOfMemoryError`, or `IllegalArgumentException` (> 2³¹ B) on 17: the task dies and the observers are never notified (inferred, same structure as §1.3). On 21, the `IllegalArgumentException` arrives wrapped in an `IIOException` (§2.1): `errorTexture` |
| `j3d/OBJLoader.java:1821-1846`, `j3d/DAELoader.java:663-690`, `j3d/Max3DSLoader.java:1363-1369` | textures referenced by the model (`map_Kd`, `init_from`, `MATERIAL_MAPNAME`) | `IOException` ignored; `RuntimeException` rethrown except `ImageException` | on 17, `IllegalArgumentException` goes up to `ModelManager`, which takes it for a loader failure and moves to the next (l. 1003-1018): the model fails on all four loaders. On 21, the texture is ignored. `OutOfMemoryError`: §1.3 |
| `swing/IconManager.java:203-226` (`createIcon`) | furniture icons | `IOException` → error icon | full decoding, then scaling |
| `swing/PlanComponent.java:2618-2643` (`readBackgroundImage`), thread `backgroundImageLoader` | plan background image (`Home`, `Level`) | `IOException` → 1×1 image | full decoding plus an ARGB copy on macOS. The cache stays `null` after a failure, so each repaint relaunches a task (l. 2557-2567, inferred). In print or export mode, the reading happens in the calling thread (l. 2580-2582) |
| `j3d/Ground3D.java` | ground texture | — | same pattern (not detailed) |

Only the import wizards measure first. Both call `SwingTools.getImageSizeInPixels` (`swing/SwingTools.java:1076-1095`), which does `ImageIO.getImageReaders(stream)` then `getWidth`/`getHeight` on the minimum index: this is the technique chosen in §4.3.
- `swing/ImportedTextureWizardStepsPanel.java:96-98, 646-650`: beyond 640×640 px, the wizard **offers** to bring the image down to 512 px per side. The choices are "reduce", "keep" (default) and "cancel".
- `swing/BackgroundImageWizardStepsPanel.java:98-99, 511-514`: beyond 10 Mpx, it offers 8 Mpx, with the same choices.

A home can therefore legitimately contain larger images: the gallery has one of 50.4 Mpx (§3).

### 1.2 Java 3D: power-of-2 copy

`TextureManager` and the three loaders do `new TextureLoader(image).getTexture()` without flags (read). In `TextureLoader` (read):
- `forcePowerOfTwo = true` by default (l. 136). `getTexture` rounds each side to the **nearest** power of 2 (`getClosestPowerOf2`, l. 532-534, 915-933), then creates a scaled image (`getScaledImage`, l. 577) and an `ImageComponent2D`.
- No maximum size exists. The memory peak is therefore the decoded image plus a copy at the rounded dimensions, plus Java 3D's internal copies.
- `TextureManager.shareTexture` also computes an `int[]` of all pixels to compare textures (`getImageBits`, l. 460-493).

Measurements on Corretto 17 (§2.2): exact 8192² passes with 640 MiB, whereas 8000², brought to 8192², fails. The cost therefore depends on the rounded dimensions, not only on the file's pixels.

### 1.3 Model loading: no bound, no interruption, no catching of `Error`s

- `ModelManager.loadModel(Content, boolean, ModelObserver)` (`j3d/ModelManager.java:745-818`): asynchronous loads go through a fixed pool of N threads, N being the number of processors (l. 771). The task only catches `IOException` (l. 804). An `Error` (`OutOfMemoryError`) or a `RuntimeException` that leaves `loadModel(Content)` kills the thread and leaves `loadingModelObservers` filled. Subsequent requests for the same content are added there without ever being served (l. 773-777) (read).
- `loadModel(Content)` (l. 914-1030) only catches `IllegalArgumentException`, `IncorrectFormatException`, `ParsingErrorException`, `IOException` and `ImageException` (read).
- No timeout or cancellation point: loaders read to the end (read). A plugin cannot interrupt a load started by SH3D (inferred: no usable `Thread.stop`, and no interruption check in the loaders).
- No `Thread.setDefaultUncaughtExceptionHandler` nor `sun.awt.exception.handler` in the sources (search, read). The only `catch (OutOfMemoryError …)` are in `PhotoPanel`, `PhotosPanel` and `VideoPanel`, for photo rendering.
- Importing a model displays no size warning (`ImportedFurnitureWizardStepsPanel`, no file size comparison, read).

### 1.4 Zips and whole home

- `DefaultHomeInputStream` copies the whole stream into a temporary file. It then re-reads each entry to validate the zip (`isZipFileValidUsingInputStream`, l. 390-420; `ZipFile` as a fallback, l. 422-449), without any bound on size or entries (read).
- `ZipInputStream` only compares the uncompressed size with the declared one **at the end** of the entry (`readEnd`, `ZipInputStream.java:611-622` in 21, read). The size announced in a header therefore protects against nothing: one has to count oneself.

### 1.5 Maximum heap depending on the installation (read)

| Installation | Max heap | Source |
|---|---|---|
| 32-bit Windows (Java 8) | 640 MiB | `install/windows/installerLaunch4j-x86.xml:52` |
| 64-bit Windows | 2,048 MiB, with `maxHeapPercent` 50 | `installerLaunch4j-x64.xml:53-54` (launch4j's own rule for choosing between the two, not checked) |
| 32-bit Linux, portable | 1,024 MiB | `install/linux/SweetHome3D:11`, `install/portable/*:11` |
| 64-bit Linux | 2 GiB | `build.xml:1429` replaces `-Xmx1024m` with `-Xmx2g` |
| macOS | 2,000 MiB | `install/macosx/Sweet Home 3D/Contents/app/SweetHome3D.cfg` |

The smallest realistic heap is therefore 640 MiB, shared with the open home, the 3D view and the plugin.

## 2. Measurements of hostile cases

### 2.1 Images: header versus decoding

PNG images generated as a stream (8-bit RGB, "Up" filter, identical rows), and a real 16×16 JPEG whose `SOF0` dimensions are rewritten. JDK-only program plus SH3D's `TextureManager`. Each row is a fresh JVM.

| File | Size | Header (×1000) | `ImageIO.read` 640 MiB / 1 GiB / 2 GB | `TextureManager.loadTexture` 640 MiB / 1 GiB / 2 GB |
|---|---|---|---|---|
| PNG 2048² | 17 KB | 360 ms | OK 0.1 s | OK 0.3 s |
| PNG 4096² | 59 KB | — | OK 0.23 s | OK 0.5 s (also passes with 304 MiB) |
| PNG 6144² | 0.1 MB | — | — | OK 1.1 s / — / — (fails with 400 MiB) |
| PNG 8000² | 0.2 MB | — | — | **OOM** / — / — |
| PNG 8192² | 216 KB | — | OK 0.75 s | OK 1.0 s (all 3 heaps) |
| PNG 10000², 12000² | 0.3–0.4 MB | — | — | **OOM** / OK 1.7–2.1 s / OK |
| PNG 14000² | 0.6 MB | — | — / — / OK 2.0 s | **OOM** (all 3 heaps) |
| PNG 16384² | 819 KB | 337 ms | `IIOException` / OK 2.7 s / OK 2.7 s | `errorTexture` / **OOM** / **OOM** |
| PNG 30000² | 2.7 MB | 335 ms | `IllegalArgumentException` in 50 ms | same |
| JPEG announcing 30000² | 631 B | 317 ms | `IllegalArgumentException` in 52 ms | same |
| JPEG announcing 65000² | 631 B | 322 ms | — | — |

Reading:
- reading the header costs **0.3 ms** and does not depend on the announced size. `PNGImageReader.getWidth` only calls `readHeader` (`PNGImageReader.java:1548-1553`), and `JPEGImageReader.getWidth` reads up to the `SOF` (`readHeader`, l. 849-856) (read);
- `ImageIO.read(ImageInputStream)` takes **the first** reader returned by `getImageReaders` and reads index 0 (`ImageIO.java:1456-1466` in 21, read). On 21, it wraps any `RuntimeException` from decoding in an `IIOException` (l. 1465-1469); not on 17 (Corretto 17.0.9's `src.zip`, l. 1469-1474). The columns above come from 17. On 21, "`IllegalArgumentException`" becomes an `IIOException`, which `TextureManager` turns into `errorTexture` (inferred). Java 8, 11 and 15 were not read for this point. A check that makes the same choice measures exactly what SH3D will decode. It is the same oracle principle as for URLs (ticket 12);
- the 295 catalog images have the same dimensions in the header and at decoding (measured, no discrepancy);
- `WBMPImageReaderSpi.canDecodeInput` only accepts a stream starting with `00 00` if the data length matches the dimensions (l. 78-122, read). An arbitrary binary entry therefore does not pass for a giant image.

### 2.2 Models: minimum heap and duration

SH3D's `OBJLoader`/`DAELoader` called on a `file:` URL (the path of `ModelManager.loadModel(Content)`, without the post-processing). "Min" = smallest `-Xmx` tried that succeeds.

| Model | Size | Heap: fails / passes | Heap/bytes ratio | Duration |
|---|---|---|---|---|
| Gallery OBJ (`Georgia`, content 333, rewritten by `OBJWriter`) | 48.6 MB | 128 MiB / 192 MiB | ≈ 3 to 4 | 1.75 s |
| Gallery Collada (`bedroom`, content 93) | 11.8 MB | — / 64 MiB | < 5.4 | 1.06 s |
| `japaneseMaple.obj` (zip from the site, tree) | 8.8 MB | 128 MiB / 192 MiB | ≈ 15 to 22 | 1.4 s |
| same ×4 (concatenated copies, indices still valid) | 35 MB | — / 640 MiB | | 2.9 s |
| ×5 | 44 MB | 640 MiB / 1 GiB | | 3.2 s |
| ×7 | 62 MB | — / 1 GiB | | 3.9 s |
| ×8 | 70 MB | 1 GiB / — | | |
| ×14 | 123 MB | — / 2,000 MiB | | 6.7 s |
| ×16 | 141 MB | 2,000 MiB / — | | |
| `simple-door-4.obj` (largest in the catalog) | 5.6 MB | — / 1 GiB | | 0.96 s |

The ratio depends on the geometry: number of faces per byte, missing normals recomputed by Java 3D… A file built to maximize faces per byte will do at least as much harm as the tree (inferred). No rule in bytes therefore predicts the heap.

### 2.3 Effect of an `OutOfMemoryError` during a load

Program: a `javax.swing.Timer` allocates 64 KiB every 10 ms on the EDT. `ModelManager.getInstance().loadModel(content, false, observer)` (asynchronous) then loads the 70 MB above with a 640 MiB heap, then a catalog piece of furniture (measured):
- `Exception in thread "pool-1-thread-1" java.lang.OutOfMemoryError: Java heap space` on standard error;
- no observer callback within 20 s;
- the EDT went on: 1,653 ticks, no failed allocation;
- the next piece of furniture loaded (`modelUpdated`).

The OOM is therefore transient in this isolated scenario. In a real session, any allocation by another thread during the peak can fail: EDT, plugin network thread, automatic save (inferred, not observed here).

### 2.4 High-ratio zip

An entry of 1 GiB of zeros, compressed at level 9, gives a 1.04 MB zip (ratio 1029). `ZipInputStream`, with a counter that stops at 64 MiB: **129 to 131 ms** (measured, 3 runs). Counting therefore bounds the cost of a bomb to that of the bound itself.

## 3. Legitimate contents (measured)

| Corpus | Contents | Bytes per content (uncompressed) | Entries per content | Max image | Misc. |
|---|---|---|---|---|---|
| Default catalog (178 models, with OBJ + MTL + textures closure; whole folder for the 84 multi-part ones) | 178 | median 0.06 MB, p90 2.4 MB, **max 5.6 MB** | **max 7** | 1500×620 (0.93 Mpx); side ≤ 1024 for models | 295 images, 8 MB; max deflate ratio 9.0 per file |
| freeModels.jsp zips | 1,304 | median 0.12 MB, p99 4.1 MB, **max 8.9 MB** | median 3, p99 8, **max 16** | 1024×1024 (1.05 Mpx); side p99 912, max 1414 | 952 images; max ratio per entry 12.4; no folder entries |
| Gallery homes | 11 homes, 2,258 contents | median 0.03 MB, p99 3.5 MB, **max 48.8 MB** | **max 18** | **10177×4951 (50.4 Mpx)**, then 3508×4961 (17.4 Mpx); 4 images > 2²² px | homes of 19.6 to **183 MB** uncompressed, **≤ 358 contents**, ratio 2.2 to 3.4, `Home.xml` ≤ 0.74 MB; entry names ≤ 87 bytes |

Gallery contents beyond 8 MiB: 4; beyond 16 MiB: 1, the 48.6 MB OBJ of content 333 of `Georgia`, a Collada import rewritten as OBJ.

All these homes also embed the catalog contents (`INCLUDE_ALL_CONTENT`, `sh3d-contents.md` point 6). Those are not transferred in session (`catalogId` + digest). The "per home" figures are therefore upper bounds of what an arrival actually transfers.

## 4. Chosen bounds

### 4.1 Values

| Bound | Value | Measured legitimate max | What it protects |
|---|---|---|---|
| Bytes per content (sum of entries, counted at reception) | **64 MiB** | 48.8 MB (gallery); 8.9 MB (site); 5.6 MB (catalog) | disk, network, order of magnitude of the loaders' heap |
| Entries per content (excluding folder entries) | **256** | 18 | fixed cost per entry (zip, digest, checks); an empty entry costs nothing in bytes |
| Length of an entry name | **1,024 UTF-8 bytes** | 87 | size of the announcement |
| Pixels per image (`width × height` as `long`, read from the header) | **2²⁶ = 67,108,864** (8192²) | 50.4 Mpx (gallery); 1.05 Mpx (site) | heap of decoding and of Java 3D (§2.1) |
| Bytes received per session (distinct contents, by digest) | **1 GiB** | heaviest home: 183 MB, all included | temporary disk, arrival duration |
| Contents received per session | **4,096** | 358 per home | temporary files, instances |
| Loading time | no bound of its own | — | (§4.4) |

Choices:
- **Fixed, not relative to the receiver's heap.** The same content gets the same answer everywhere. The sender can therefore apply the same function before sending and warn the user (ticket 13). A byte rule relative to the heap does not hold anyway: the measured ratio ranges from 4 to 22 (§2.2). With a cautious divisor, it would reject the real 48.6 MB OBJ on a 640 MiB heap, whereas it loads there in under 192 MiB.
- **Calibrated on real contents.** Margin of about 1.3 over the gallery for bytes and pixels, and of 14 for entries. The pixel rule holds with 1 GiB. Below 2²⁶ px, the area rounded to powers of 2 does not exceed 2²⁶ (computation on `getClosestPowerOf2`). And 10000², which is 100 Mpx decoded rounded to 8192², hence heavier than any admitted case, passes with 1 GiB (measured).
- **No compression ratio bound**: uncompressed bytes are counted, so a high ratio only costs what the bound costs (§2.4).
- **Session**: one counter per connection, on the receiver side. On the host, one per guest. On the guest, a single one, which covers the arrival and the session, since the host relays everything. A content already received (same digest) does not count twice. A catalog content recognized locally does not count.
- Exceeding a bound **refuses the content** (fate of a refused asset: ticket 13); it does not cut the connection. Only exception: a peer that sends more bytes than it announced. That is a protocol violation, not a large content.

### 4.2 Where to check, without decoding

1. **At the announcement**, before the first byte: the sender announces, for each entry, its name and size. The receiver then checks:
   - the sum ≤ 64 MiB, the number of entries ≤ 256 and each name ≤ 1,024 bytes;
   - that the session budget is still sufficient (bytes and count). It is **reserved** at that moment, so that simultaneous announcements do not exceed the total.

   Refusal = nothing is transferred.
2. **At reception**, as a stream: each chunk is written directly into the `ZipOutputStream` of the new zip (ticket 12), never into a `byte[]` the size of the content (`sh3d-contents.md` §9). A per-entry counter compares the bytes received with the announced size. At the first extra byte, the content is abandoned and the peer is cut off (inferred: nothing legitimate produces this case).
3. **Per-entry pass on the written zip, before `new TemporaryURLContent(…)`**: the same pass as the DOCTYPE barrier (ticket 11) and the reference check (ticket 12). For **each** entry, whatever its name or role, the header is read as below and anything beyond 2²⁶ px is refused. All entries are concerned: a loader decodes as a texture any entry designated by `map_Kd`, `init_from` or `MATERIAL_MAPNAME`, and a texture, an icon or a background image received alone is also a single-entry content.

```java
static final long MAX_IMAGE_PIXELS = 1L << 26;

/** True if ImageIO.read would pick a reader for these bytes and decode more than MAX_IMAGE_PIXELS. */
static boolean isOversizedImage(InputStream in) throws IOException {
  try (ImageInputStream iis = ImageIO.createImageInputStream(in)) {
    Iterator<ImageReader> readers = ImageIO.getImageReaders(iis);
    if (!readers.hasNext()) {
      return false; // ImageIO.read returns null: nothing is decoded
    }
    ImageReader reader = readers.next(); // same choice as ImageIO.read
    try {
      reader.setInput(iis, true, true);
      return (long) reader.getWidth(0) * reader.getHeight(0) > MAX_IMAGE_PIXELS;
    } catch (IOException | RuntimeException ex) {
      return true; // unmeasurable: refuse rather than let SH3D find out
    } finally {
      reader.dispose();
    }
  }
}
```

   An unreadable header gets the entry refused: what cannot be measured is refused. SH3D would not display the image anyway (inferred: `ImageIO.read` goes through the same reader and reads the same header first).
4. **If a zip coming from a peer is ever decompressed** (arrival through `.sh3d`, ticket 09): apply points 2 and 3 to each `N/…` unit during the rebuild, counting **uncompressed** bytes, never those of the zip headers (§1.4). Never hand this zip to SH3D as is (tickets 11, 12).
5. **On the sender side**: the same function, before the announcement, lets the user be warned. Since the bounds are fixed, the result is the receivers' result.

These checks run off the EDT. Point 3 does not run in the network reading thread either, so as not to delay operations (ticket 03).

### 4.3 What the bounds cover, case by case

| Ticket case | Stopped by | Still possible |
|---|---|---|
| High-ratio zip | counting uncompressed bytes, 64 MiB | nothing (130 ms at worst) |
| Very large number of entries | 256 per content, 4,096 contents per session | — |
| Image with huge dimensions | header ≤ 2²⁶ px, before any decoding | transient OOM for a 40 to 67 Mpx image on a heap ≤ 640 MiB, or for several large images decoded in parallel (pool of N threads) |
| OBJ of hundreds of MB | 64 MiB | transient OOM for a very dense 40 to 64 MiB OBJ on a heap ≤ 1 GiB |
| Whole home at arrival | 1 GiB, 4,096 contents, plus the per-content bounds | a legitimate home heavier than 1 GiB is partly refused (none in the gallery) |

### 4.4 Time

- **SH3D's loads cannot be bounded in time** (§1.3). They run off the EDT, in the `ModelManager` and `TextureManager` pools. Their duration follows from the sizes: 35 to 160 ms/MB measured for models, i.e. a few seconds at 64 MiB on this machine, and about 0.5 s for a 4096² texture.
- **Our checks are linear** (measured):
  - zip rebuild: 111 MB (the whole catalog) in 330 ms. For the 1,304 zips (449 MB), decompression, rebuild and image headers together take 3.5 s;
  - image header: 0.3 ms;
  - reference scan (ticket 12): about 300 MB/s;
  - full analysis of the largest gallery home (183 MB, decompression and headers): 0.8 s.

## 5. Options rejected or postponed

### 5.1 Rejected

| Option | Why not |
|---|---|
| Trusting the declared size (announcement or zip header) | `ZipInputStream` only checks it at the end of the entry (§1.4). Only a counter on the real bytes bounds. |
| Compression ratio bound | Redundant with counting uncompressed bytes. Would reject legitimate highly compressible files (OBJ at 12.4). |
| Bound per image side (for example 8192) | Would reject the gallery's 10177×4951 texture, which Java 3D brings down to 8192×4096. It is the number of pixels that costs. |
| Bounds relative to the receiver's heap (bytes × k ≤ heap) | k varies from 4 to 22 depending on the geometry (§2.2). Not deterministic from one participant to another: the sender cannot predict. |
| Timeout on loading | Impossible without interrupting SH3D's threads (§1.3). |
| Trial decoding in the plugin, then handing it to SH3D | Doubles the cost, and decoding is precisely what exhausts memory. |

### 5.2 Postponed: geometry guard

To prevent the OOM of a dense OBJ on a small heap, the geometry would have to be estimated: number of `v` and of `f` vertices in the OBJ, `count` attributes of `float_array` and `p` in Collada, vertex and face chunks in 3DS. This estimate would then be compared with the receiver's heap. The reference scan of ticket 12 already reads every byte of the OBJ, so counting `v`/`f` lines there costs little. But the relation between faces and heap was not measured, and Collada and 3DS each need their own analysis. To open only if participants with a 640 MiB heap matter (32-bit Windows).

## 6. Cost

- **Code** (inferred): about 50 lines.
  - 6 constants;
  - the announcement checks and the session budget reservation;
  - the per-entry counter in the reception loop, already written for the new zip;
  - `isOversizedImage` in the per-entry pass of tickets 11 and 12;
  - a test table: the cases of §2.1 (819 KB 16384² PNG, JPEG with rewritten `SOF0`), a zip announced at 64 MiB + 1 byte, a peer that sends more than announced, 257 entries, a catalog sample and the 10177×4951 texture. The test files are generated as streams, as in §2.1, without versioning them.
- **Per received content** (measured): 0.3 ms per image entry, plus the counting, negligible in a write already being done. That is about 0.2 s for a 64 MiB content, and 0.8 s for the largest gallery home at arrival.
- **Functional**: no content from the catalog, the site or the gallery is refused.

## 7. Residual risks and open questions

- **Transient OOM on a small heap** (§4.3). The bounds stop absurd orders of magnitude, not the OOM of an extreme content on a 640 MiB or 1 GiB heap. Effect measured in isolation: the piece of furniture or the texture stays loading until restart, without stopping SH3D. In a real session, an allocation by another thread (EDT, network) can fail during the peak. The risk of losing work on the host is mitigated by automatic saving (`io/AutoRecoveryManager`, inferred). Postponed lead: §5.2.
- **Accumulation in the session**: 1 GiB of distinct models, added one by one by a participant, retain about 1.2 to 2.7 times their size in heap as long as they are in the home ("retained" measured: 60 MB for the 48.6 MB OBJ, 24 MB for the 8.8 MB tree). It is the same cost as opening this home in SH3D, and it amounts to vandalism, outside the threat model of ticket 03. **Question for ticket 13 or a new ticket**: can the host exclude a participant?
- **Parallelism**: SH3D loads up to N models and N textures at the same time (N = number of processors). At arrival, several large contents can decode together and add up their peaks. This is also the case when SH3D opens the same home (inferred). Spreading out the application of received contents was not studied.
- **Java 8 not executed**, nor on 32-bit Windows. The heap thresholds of §2 come from a 64-bit JVM (Corretto 17, compressed references). On 32-bit Java 8, objects are smaller but the heap is 640 MiB (inferred: comparable order of magnitude). JDK 8's image formats were not compared.
- **3DS not measured**: no 3DS in the corpora. Binary format, so probably more faces per byte than OBJ (inferred).
- **Image metadata**: `ImageIO.read` passes `ignoreMetadata = true` (read, `ImageIO.java:1463` in 21). Compressed PNG chunks (`zTXt`, `iCCP`) were not examined; they remain bounded by the 64 MiB.
- **`ImageIO` readers added** by another plugin (`IIORegistry`): the oracle sees them since it queries the same JVM, provided they are registered before the check (inferred, as in ticket 12).
- **Corpus figures**: the site serves the 26 `reallusion/` zips truncated (exactly 256 KiB, without a central directory). They are absent from the measurements. User imports outside the gallery (Sketchfab, 3D Warehouse) were not surveyed. The 64 MiB value rests on a single real content beyond 16 MiB.
- **SH3D evolution**: re-read at each version the sites of §1.1, the heap settings of §1.5 and the use of `TextureLoader` (flags, power of 2).
