# References outside the transfer unit in received models (absolute URLs, local paths)

Research of 2026-12-05 for ticket `12-absolute-urls-in-received-models`. Threat: an authenticated participant sends a 3D model where one file references a resource outside its transfer unit (ticket 06): an `http:`/`https:`/`ftp:`/`jar:http:` URL, a local or UNC `file:`, a raw disk path. On opening, the receiver contacts the host chosen by the attacker (request on the LAN, SSRF, SMB authentication on Windows) or reads a local file (blocking on a FIFO, reading a device).

Sources:
- official archive `SweetHome3D-7.6.1-src.zip` (SourceForge), read without executing anything. Paths relative to `src/com/eteks/sweethome3d/`, line numbers from 7.6.1;
- LightWave loader: `com.sun.j3d.loaders.lw3d` from `j3dutils`. SH3D embeds two versions (`lib/j3dutils.jar` 1.5.2 and `lib/java3d-1.6/j3dutils.jar` 1.6.2, according to their manifests). Source read: repository `hharrison/java3d-utils`, branch `master` (version 1.6.2, `build.xml`), paths relative to `src/com/sun/j3d/loaders/lw3d/`. The bytecode of the two embedded jars was compared with `javap` on the cited points (`getContent`, `TIMG`, `_sequence_`, `LWSC`, `FileInputStream`): instructions at the same offsets;
- JDK: `java/net/URL.java` and `sun/net/www/protocol/{jar,file}/Handler.java` from OpenJDK 21.0.1's `src.zip`; for Java 8, `jdk/src/{share,windows,solaris}/classes/sun/net/www/protocol/…/Handler.java` from the `openjdk/jdk8u` repository (branch `master`).

Complements `xml-hardening.md` (point 6 and §5.3: this vector, the "no DOCTYPE" barrier, the order of loaders), `sh3d-contents.md` (§5.1: transfer unit, re-creation through `TemporaryURLContent`) and `sh3d-xml-fragments.md` (override of `parseContent` for the URLs in `Home.xml`), without repeating them. Here, the subject is the references **inside model files**. "inferred" = conclusion drawn from reading, not tested. The measurements of §2 and §4.3 were made with the JDK alone (OpenJDK 21.0.1 and Corretto 17.0.9, macOS arm64, identical results), without executing any SH3D or Java 3D code. **Java 8 was not executed**: only its code was read.

## Summary

1. **All loaders are reached by any received model, and a loader can make its request before failing.** `ModelManager.loadModel` tries OBJ, DAE, 3DS then LWS on the same URL, whatever the name (`xml-hardening.md` §1.2). The resolution base is always the content's URL (no `setBaseUrl`). Resources are read **during** parsing: `mtllib` before the end of the OBJ file, `init_from` before an XML error further on. A model that fails everywhere has therefore already made all its requests. Moreover, `OBJLoader` ignores unknown lines: it reads a `.dae` or any text line by line and executes any `mtllib` line it finds there.
2. **OBJ, DAE and 3DS resolve through `new URL(base, reference)`** (`OBJLoader.java:1594, 1810`, `DAELoader.java:668`, `Max3DSLoader.java:1358`). The references read are `mtllib` (OBJ file), `map_Kd` (MTL), `init_from` (DAE) and `MATERIAL_MAPNAME` (3DS). A value with a scheme known to the JDK replaces the base: `http:`, `https:`, `ftp:`, `file:`, `jar:…`, `jrt:`, `mailto:`, including in upper case or preceded by spaces or `url:` (measured). An unknown scheme (`C:\…`, `foo:`) raises `MalformedURLException`, which the loaders ignore.
3. **A `jar:` base confines all relative references to the zip, a `file:` base does not** (measured, and identical code in 8, 17 and 21). With `jar:file:/…/recu.zip!/m/model.obj`, `../../../etc/passwd`, `/x`, `//evil/share/x` and `\\evil\x` remain entries of the same zip. With a `file:` base, `../` climbs up the receiver's tree and `//evil/share/x` becomes `file://evil/share/x`. On Windows, the latter is opened as the UNC path `\\evil\share\x` (SMB authentication), then over FTP. On Unix, it is opened over FTP (`file/Handler.java`).
4. **The LWS loader is of another kind: raw disk paths and URLs built by concatenation.** `TIMG` (LWO textures) is opened through `new FileInputStream(path)`. A `_sequence_` object is read through `FileReader`. `LoadObject` tries `new URL(base + file)`, then `new URL(file)` alone, with `getContent()` on each attempt. With a `jar:` base, the rebuilt base becomes `jar:file://<1st path segment>/…`: the first folder becomes a host name, hence an FTP attempt (UNC on Windows) even for a legitimate LWS (measured for the string, connection inferred from the code). No base confines these references.
5. **Legitimate models only use relative references.** The default catalog has 178 entries, all OBJ; none of its 171 `.obj` and 84 `.mtl` files is rejected by the check of §4 (measured). The import wizard rewrites any model imported from a single file as OBJ, with bare file names (`OBJWriter`). Only **zip imports** are kept as is: a `.dae` exported with an absolute `init_from` (`file:///C:/…`) is possible there (inferred, no corpus surveyed). It would be rejected, while it does not display its texture anywhere but on its author's machine anyway. An LWS inside a zip already does not load in SH3D (inferred from point 4).
6. **JVM-wide guards do not hold.** `URL.setURLStreamHandlerFactory` can redefine neither `file` nor an already cached handler. The `SecurityManager` is disabled by default since Java 18. A `ProxySelector` does not see `file:`. Replacing the base with a URL with a custom handler lets absolute references through, and they are precisely the problem.
7. **Chosen guard (low cost)**: always materialize a received model in a zip, then, before the `TemporaryURLContent`, check the references with the rules of **all** loaders at once. The JDK serves as the oracle: a reference is accepted if `new URL(base, ref)` throws an exception or stays in the same zip; it is rejected otherwise. Any main file starting with `LWSC` is also rejected. On JDK 17 and 21, the check analyses about 300 MB/s (the largest model in the catalog, 5.6 MB: 14 to 18 ms). It rejects nothing in the catalog and rejects all hostile cases tested. About 80 lines, including the SAX pass merged with the DOCTYPE barrier.

**Recommendation**: apply §5 to each received model content (in session, at arrival, on the host as on the guest). Open two tickets: fate of a refused asset, and resource bounds of received contents (§7).

---

## 1. Who resolves what

### 1.1 Common path

- `ModelManager.loadModel(Content)` (`j3d/ModelManager.java:914-1030`) instantiates `OBJLoader`, `DAELoader`, `Max3DSLoader` and `Lw3dLoader` (l. 922-925), plus the classes listed in the system property `com.eteks.sweethome3d.j3d.additionalLoaderClasses` (l. 217, 239-249). It calls `loader.load(urlContent.getURL())` (l. 975, 985), without `setBaseUrl` or `setBasePath`. The resolution base is therefore the URL of the content itself.
- The first loader that succeeds wins. `IllegalArgumentException`, `IncorrectFormatException`, `ParsingErrorException` and `IOException` move on to the next one (l. 1003-1010). An empty model ("Empty model") also counts as a failure.
- Consequence (inferred): each loader runs until its first error. All references it met up to then have already been opened. The check must therefore apply **the union** of the rules of the four loaders to the main file, whatever the actual format.

### 1.2 OBJ and MTL (`j3d/OBJLoader.java`, SH3D)

| Reference | Where | Resolution | Line |
|---|---|---|---|
| `mtllib a.mtl [b.mtl …]` | main file | each word (separated by a space), then the whole string if no word is valid; `new URL(baseUrl, f.replace("%","%25").replace("#","%23"))` | 1483-1504, 1590-1600 |
| `map_Kd [-options] img` | any MTL read | the last word, then the whole string; same `new URL(baseUrl, …)`. The base is the **OBJ**'s, not the MTL's | 1760-1782, 1804-1821 |

- Opening: `url.openConnection().getInputStream()` (l. 1066-1072). Nothing is filtered: any JDK handler will do.
- No other directive reads a file (`map_Ks`, `bump`, `refl`… fall into the "ignored line" branch).
- Tokenizer (l. 1523-1538): ISO-8859-1 decoding. Words are made of `!`…`~` and `0x80`…`0xFF`. Separators: space, tab, `\n`, `\r`. Other control characters are standalone tokens. A line starting with an unknown word is **ignored** (l. 1505-1511), hence point 1 of the summary: `<?xml …` or `<library_images>` are unknown words. After a directive, an end of line is required (l. 1514-1517). The exception comes **after** the MTL is opened.
- `null` base (reading from a `Reader`): `new FileInputStream(f)`. SH3D does not take this path (it always passes a URL).

### 1.3 Collada (`j3d/DAELoader.java`, SH3D)

- Only external reference: the text of `init_from` in an `image` that has an `id` (l. 287, 579-581). `new URL(this.baseUrl, text.replace("#", "%23"))`, then `openStream` and `ImageIO.read` (l. 663-680). The text is the one accumulated since the last `startElement` (reset l. 270, `characters` l. 531-533), then `trim()` (l. 619-621).
- The `url`/`source`/`target` of `instance_geometry`, `instance_controller`, `instance_node`, `instance_material`, `instance_effect`, `instance_visual_scene` are taken into account **only** if they start with `#` (l. 293, 427, 459, 477, 517). References to other documents are ignored. The `init_from` of a `surface` designates an image id, not a file (l. 720).
- The request happens during the SAX parse. A fatal error further on in the document does not cancel it.

### 1.4 3DS (`j3d/Max3DSLoader.java`, SH3D)

- Only reference: the string of the `MATERIAL_MAPNAME` chunk (0xA300) inside a `MATERIAL_TEXMAP` (0xA200) (l. 1122-1123, 1240-1246). The other maps (bump, specular…) are skipped. The string is read up to `\0`, in ISO-8859-1 (l. 1624-1636).
- Resolution: `new URL(baseUrl, name.replace("%","%25").replace("#","%23"))` (l. 1353-1360). If the image is not found, the loader looks for the same name ignoring case: in the parent folder for a `file:` base (l. 1275-1289), in the entries **of the same zip** for a `jar:` base (l. 1290-1300, 1307-1348). The result is read again through a relative name.

### 1.5 LightWave (`com.sun.j3d.loaders.lw3d`, Java 3D)

- **Header**: `load(Reader)` requires the first token to be `LWSC` (`Lw3dLoader.java:188`). The tokenizer (l. 575-599) treats `0`…`' '` as whitespace, and `/` is a word character, so no comment is possible before it. Every LWS reference is therefore behind this check. The stream is decoded with the **default charset** (`new InputStreamReader(…)` l. 144-145).
- **Base**: `setInternalBaseUrl` (l. 353-379) splits `url.toString()` on `/` and `\`, then glues the pieces back together. The first piece gets `//` if it does not start with `file:`. For `jar:file:/Users/…/recu.zip!/scene.lws`, the result is `jar:file://Users/…/recu.zip!/`. Measured: the internal URL is `file://Users/…`, with host `Users` (`C` for a Windows path).
- **`LoadObject <file>`** (`Lw3dLoader.java:222-235`, `LwsObject.java:119, 150-164`) → `getQualifiedURL` (`LwsObject.java:326-365`). Three attempts, each followed by `url.getContent()`:
  1. `new URL(base + file)`, by string concatenation;
  2. `new URL(file)`, hence any absolute URL;
  3. `new URL(protocol + ":" + file)`.

  With the base above, the first attempt opens `file://Users/…`. On Unix, `file/Handler` then attempts an FTP connection to host `Users` (`Handler.java:64-86` in 21, `solaris/…/file/Handler.java:85-91` in 8). On Windows, it attempts the UNC `\\Users\…` then FTP (`windows/…/file/Handler.java:80-110`). Inferred from the code: not executed.
- **`TIMG`** (texture of a `.lwo`): `new TargaReader(imageFile)` → `new FileInputStream(imageFile)` (`LwoTexture.java:217-235`, `TargaReader.java:68-72`). It is a **raw** disk path, relative to the process's current directory, absolute, or UNC on Windows.
- **`_sequence_`** in an object name: `new File(rest).exists()` then `new SequenceReader(rest)` → `FileReader` (`LwsObject.java:413, 442-462`, `SequenceReader.java:80-88`). This is also a raw disk path.
- Consequence: nothing confines these references, neither a `jar:` base nor URL analysis. A legitimate LWS inside a zip fails anyway: all three attempts fail, `MalformedURLException` → `FileNotFoundException`, and it is the last loader (inferred).

### 1.6 Recap

| Loader | References | Mechanism | Absolute accepted | Reached for a received model |
|---|---|---|---|---|
| OBJ | `mtllib` (main), `map_Kd` (MTL) | `new URL(base, ref)` | yes, any JDK scheme | always (1st) |
| DAE | `init_from` of an `image` | `new URL(base, ref)` | yes | if OBJ fails |
| 3DS | `MATERIAL_MAPNAME` | `new URL(base, ref)`, then case-insensitive lookup in the same folder or zip | yes | if OBJ and DAE fail |
| LWS | `LoadObject`, `TIMG` (LWO), `_sequence_` | concatenation + `new URL(ref)` + `getContent()`; `FileInputStream`/`FileReader` on a raw path | yes, plus disk paths | if the other three fail and the file starts with `LWSC` |

## 2. What a `jar:` base confines (measurements)

JDK-only program: `new URL(base, spec)` for a `jar:file:/tmp/sh3d/recv123.zip!/dir/model.obj` base and a `file:/tmp/sh3d/recv123.obj` base. Identical results on 17.0.9 and 21.0.1.

| `spec` | `jar:` base | `file:` base |
|---|---|---|
| `tex.png`, `sub/tex.png` | in the zip | receiver's folder |
| `/tex.png`, `../tex.png`, `../../../../etc/passwd` | in the zip (`!/tex.png`, `!/etc/passwd`) | **`file:/tex.png`, `file:/tmp/tex.png`**… |
| `//evil/share/x.png` | in the zip (`!//evil/share/x.png`) | **`file://evil/share/x.png`** (UNC on Windows) |
| `\\evil\share\x.png` | in the zip | receiver's folder |
| `C:\tex\wood.jpg`, `c:/tex/wood.jpg`, `foo:bar`, `netdoc:/x` | `MalformedURLException` | same |
| `file:/etc/passwd`, `file:///…`, `FILE:/…`, `file://evil/share/x.png` | **escapes** | **escapes** |
| `http://…`, `HTTP://…`, `␠http://…`, `url:http://…`, `https:`, `ftp:` | **escapes** | **escapes** |
| `jar:http://evil/x.zip!/a.png`, `jar:file:/tmp/other.zip!/a.png` | **escapes** | **escapes** |
| `jrt:/java.base`, `mailto:a@b` | **escapes** | **escapes** |
| `a b:c`, `x!/y.png`, `#frag`, `?q` | in the zip | receiver's folder |

Why (sources):
- `URL(URL, String)` strips characters `<= ' '` at both ends and a `url:` prefix (`URL.java:713-722` in 21). It recognizes a scheme before the first `/` (l. 730-736). It only inherits from the context if the scheme is absent or identical (l. 742-768).
- `jar/Handler.parseContextSpec` keeps everything before `!/` and only appends the reference after it (`Handler.java:190-213` in 21, `jdk8u` `share/…/jar/Handler.java:197-221`). Canonicalization (`../`) only applies after `!/` (l. 164-168 in 21, l. 166-175 in 8). A relative reference therefore cannot leave the zip, however many `../` it has.
- `JarURLConnection` splits at the **first** `!/`: `x!/y.png` designates the entry `dir/x!/y.png` of the same zip.

Effects of a reference that escapes (inferred from the JDK code, not executed against a real server):
- `http:`/`https:`: GET request to any host and port, including on the LAN or `localhost` (read-only SSRF, beacon). The attacker already knows the IP of the receiver, which is connected to it. The danger is therefore the request to third parties, not the IP leak;
- `ftp:`: TCP connection to any port;
- `jar:http:`: full download of an archive into the JDK cache;
- local `file:`: reading any file as an image or MTL. The content stays at the receiver (no return channel in our protocol), but a FIFO or `/dev/stdin` blocks the loading thread;
- `file://host/…`: on Windows, the UNC access authenticates over SMB to the attacker's host (NTLM hash leak), before falling back to FTP.

## 3. Legitimate contents: who uses absolute references?

- **Default catalog**: `io/DefaultFurnitureCatalog.properties` has 178 `model#` entries, **all** `.obj`. No `mtllib`/`map_Kd` of the 173 `.obj` and 84 `.mtl` files of the sources contains `:`, starts with `/` or contains `..`. The values are bare names, sometimes with spaces (`TV Stand_136.mtl`) or options (`map_Kd -bm 0.0000 Fabric_877.jpg`). The check of §4 on the 171 `.obj` files of `io/resources` (with all files of their folder as potential MTLs): **0 rejections** (measured). Reminder: these contents are normally not transferred (`catalogId` + digest, `sh3d-contents.md` §5.2).
- **Single-file import** (OBJ, DAE, 3DS, LWS): the wizard loads the model, then rewrites it as OBJ inside a zip (`swing/ImportedFurnitureWizardStepsPanel.java:1238-1241, 1448-1464`). `OBJWriter` writes `mtllib` and `map_Kd` with `File.getName()`, hence bare names (`j3d/OBJWriter.java:324, 1384`). The absolute references of the original were resolved **on the importer's machine**, at import time. What is saved and transmitted is always compliant.
- **Zip import**: the wizard keeps the zip as is and points to the first loadable entry (`ImportedFurnitureWizardStepsPanel.java:1270-1340`). It is the only path through which an absolute reference enters a home.
  - Collada exporters that write `init_from` as `file:///C:/…` would produce a rejected model (inferred, no corpus surveyed). That model already only displays its texture on the machine that has the file.
  - A `map_Kd C:\…` (Windows path without a scheme) is **not** rejected, since `MalformedURLException`. SH3D already ignores it.
- **`.sh3f` libraries**: produced by the library editor, which reuses the wizard (inferred). Same profile as above.
- **LWS**: imported alone, it is converted to OBJ. Inside a zip, it does not load (§1.5). Rejecting any `LWSC` main file therefore costs nothing in practice (inferred).

## 4. Options

### 4.1 Chosen: systematic zip + reference check through a JDK oracle

**Step 1: always a `jar:` base.** A received model is always materialized in a temporary zip, even if it has only one entry. This changes `sh3d-contents.md` §5.1, which planned a plain file for an "OBJ without dependencies". With a `file:` base, `../` and `//host/` escape without a scheme (§2). The digest does not change: it covers the bytes of the entries, without the names (`sh3d-contents.md` point 3). Saving copies the zip under `N/…` (rule (c)) (inferred).

**Step 2: build the zip ourselves from the received entries, and check those same bytes.** `JarURLConnection` reads through the central directory (`ZipFile`), whereas a `ZipInputStream` reads the local headers. If the received zip were checked with one and SH3D read it with the other, a forged zip (duplicate entries, inconsistent central directory) could show different bytes to each. `ZipOutputStream.putNextEntry` rejects duplicate names (`ZipException: duplicate entry`).

**Step 3: check**, with `base` = the exact URL of the future `TemporaryURLContent` and `prefix` = `base.getFile()` up to and including the first `!/`:

```java
static boolean escapes(URL base, String prefix, String spec) {
  try {
    URL u = new URL(base, spec);
    return !("jar".equals(u.getProtocol()) && u.getFile().startsWith(prefix));
  } catch (MalformedURLException e) {
    return false; // the loaders catch it as an IOException and skip the reference
  }
}
```

Rules, union of the four loaders, applied whatever the entry's name:
1. **LWS**: if the main entry, after bytes `0x00`…`0x20`, starts with `LWSC` → reject. This is a superset of `Lw3dLoader`'s test for any ASCII-compatible default charset.
2. **OBJ**: in the main entry, each occurrence of the word `mtllib` (bounded by non-word characters), then each word up to the end of the line → `escapes(base, prefix, word.replace("%","%25").replace("#","%23"))`. A word is a sequence of `!`…`~` or `0x80`…`0xFF`; the line ends at `\n` or `\r`.
   - Why checking each word is enough, even though the loader also tries the whole string (which contains spaces): `URL` only recognizes a scheme if all characters before `:` are valid. A multi-word string therefore only escapes if its first word escapes too.
   - The keyword is searched for everywhere, not only at the start of a line. It is a superset of the loader.
3. **MTL**: same rule with `map_Kd`, on **all** entries of the zip. The MTL actually read is necessarily an entry of the zip, since rule 2 confined `mtllib`.
4. **3DS**: for each position of the main entry that contains the bytes `00 A3` (identifier 0xA300, little-endian), read the string starting 6 bytes further, up to `\0`, in ISO-8859-1 → `escapes(…replace %, #…)`. This is a superset of the strings the loader reads as `MATERIAL_MAPNAME`.
5. **DAE**: in the SAX pass of the DOCTYPE barrier (`xml-hardening.md` §4.1), same parser and same decoding as `DAELoader`. Reset a buffer on each `startElement`. On each `endElement` with qualified name `init_from`, test `escapes(base, prefix, buffer.trim().replace("#","%23"))`, whatever the parent. If the parse fails, keep the decision based on what was seen: `DAELoader` stops at the same place.

Properties:
- **Insensitive to the order of loaders** and to the actual format: all rules are applied to every model. An OBJ/DAE polyglot is covered, and so is an OBJ that makes its request then fails.
- **Same interpretation as the loaders**: URLs are not parsed by hand. `java.net.URL` is asked, in the receiver's JVM, with the receiver's handlers, what the loader would get. The variants `HTTP:`, ` http:`, `url:`, nested `jar:` and schemes specific to a JDK version are therefore covered without a list.
- **False positives**: only a value with a known scheme in a reference position. In the catalog, none (§3). On 50 random 1 MB binaries, none: it would take `00 A3`, then 4 bytes, then a valid scheme followed by `:` (measured).

### 4.2 Rejected

| Option | Why not |
|---|---|
| **Base with a custom handler** (`new URL(null, "…", handler)`) | Relative references inherit the handler. A reference with another scheme gets the standard handler (`URL.java:742-768`). Yet those are precisely the only ones that escape a `jar:` base. LWS is not covered either (`FileInputStream`). |
| **`URL.setURLStreamHandlerFactory`** | Can only be called once per JVM (`Error("factory already defined")`, l. 1389-1392). Already cached handlers take precedence (l. 1596-1598 in 21, l. 1156-1158 in 8). `file` and `jrt` can **never** be replaced (l. 1563-1568). The guard would be global (updates, help) and would not cover LWS. |
| **`SecurityManager`** filtering `checkConnect`/`checkRead` when a loader is on the stack | Exact and format-independent, LWS included. But the API is deprecated for removal (Java 17). Since Java 18, `System.setSecurityManager` throws without `-Djava.security.manager=allow` at launch, which the plugin does not control. It has been permanently disabled since Java 24. It also imposes a cost on the whole JVM. The runtimes of 7.6.1 (8, 11, 15) accept it today, but it would be a dead end. |
| **`ProxySelector.setDefault`** | Global, only sees network connections (`http`, `ftp`), neither local `file:` nor UNC (done by the OS). |
| **Rewriting the model** (removing or neutralizing the references) | It requires exactly as much analysis as the check, then writing a file. The digest changes: it no longer matches the original on the host. Going through `OBJWriter` requires loading the model, hence triggering the requests. |

### 4.3 Prototype measurements (JDK alone)

Prototype of rules 1 to 5 (≈ 80 lines, byte search for `mtllib`/`map_Kd`), on 17.0.9 and 21.0.1:
- **rejected**:
  - `mtllib http://…`;
  - `mtllib a.mtl<TAB>url:file:/etc/passwd`;
  - a `mtllib jar:http://…` line hidden in a `.dae`;
  - `map_Kd -bm 1 file://evil/share/x.png` in an MTL;
  - `init_from` `file:///etc/passwd`, `\n  HTTP://evil/a.png `, and `https://…` in a malformed document;
  - a 3DS with `MATERIAL_MAPNAME` `http://…`;
  - a `  LWSC`;
- **accepted**:
  - `mtllib My Mat.mtl`, `mtllib C:\tex\m.mtl`, `mtllib ../../../etc/passwd` (stays in the zip);
  - `map_Kd -bm 1 wood.jpg`;
  - a `.dae` with `init_from` `./tex/a.png` and a URL outside a reference;
  - `test.dae` from the SH3D tests;
  - the 171 `.obj` files of the catalog.
- **cost**:
  - 105 MB of catalog OBJ in 282 to 354 ms (the largest, 5.6 MB: 14 to 18 ms);
  - 7.3 MB of images passed as MTL: 9 to 10 ms;
  - the same check written with `StreamTokenizer` was 17 times slower (6 s), hence the byte search.

## 5. Recommendation

1. **Reception of a model content** (in session, at a guest's arrival, on the host for a model coming from a guest): write the received entries into a new temporary zip (`ZipOutputStream`, relative names, duplicates rejected). A single entry goes there too. Then, on those same bytes and before `new TemporaryURLContent(base)`:
   - DOCTYPE barrier and rule 5 in a single SAX pass;
   - rules 1 to 4.

   Rejection = invalid asset.
2. **A single function**, with no dependency on SH3D, tested with a table of cases as in §4.3. The hostile cases must be rejected; a sample of the catalog and a real `.dae` must be accepted.
3. **`com.eteks.sweethome3d.j3d.additionalLoaderClasses`**: if the property is set, unknown loaders join the list. Then reject received models, or at least signal it when the session starts (inferred: very rare property).
4. **On the sender side**, the same function can warn the user before sending: "this model references files outside its archive; the other participants will refuse it". What to do next with a refused asset remains to be decided (§7).
5. **If a received `.sh3d` is ever opened by SH3D** (ticket 09): the models there have a `jar:…sh3d!/N/…` base, so the same check applies entry by entry. Prefix = the whole `.sh3d`, or `N/` to match the transfer unit exactly.

## 6. Cost

- **Code**: about 80 lines (oracle, 4 analyses, LWS header) plus the test table. The SAX pass is shared with the DOCTYPE barrier already planned.
- **Per received model**:
  - one read of the main file's bytes (≈ 3 ms/MB);
  - one read of each other entry for `map_Kd` (≈ 1.3 ms/MB);
  - a SAX pass that fails at the first byte for anything that is not XML;
  - writing the zip, already needed for a multi-part model.

  This is negligible compared with the transfer and the Java 3D loading (inferred).
- **Functional**: a model imported from a zip with an absolute reference (especially an `init_from file:///…`) is rejected, instead of being displayed without its texture.

## 7. Residual risks and open questions

- **Java 8 not executed**: confinement by `jar/Handler` is read in `jdk8u` `master`, not in the embedded 8u202 (inferred identical, code unchanged for a long time). Java 11 and 15 were neither read nor executed for this point.
- **Nothing was executed with SH3D or Java 3D**: the behaviour of the loaders (request before failure, LWS inside a zip that fails, connection to host `Users`) is read in the code. To be checked in the first prototype, with a local server that counts requests.
- **Corpus of zip imports**: the frequency of absolute `init_from` in real `.dae` files was not surveyed.
- **Outside this ticket, not covered**:
  - image decoders (`ImageIO`) and decompression bombs: huge image dimensions, zip with a high compression ratio, OBJ of hundreds of MB. `sh3d-contents.md` §9 only says "bound the announced sizes". **New ticket proposed**: resource bounds on received contents (bytes, entries, image dimensions, loading time);
  - **new ticket proposed**: fate of a refused asset. What does the receiver see (piece of furniture without a model, box, message)? What does the host do with an operation that references it (refusal in the protocol's sense)? Should the sender be warned before sending?
- **SH3D evolution**: a new version can add a loader or a directive (`map_Ks`, `bump`…). The check is tied to 7.6.1: re-read it at each version upgrade.
- **Other plugins**: a plugin that registers a custom URL handler widens the set of schemes that escape. The oracle sees it, since it consults the same JVM, provided the registration happens before the check.
