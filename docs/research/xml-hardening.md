# Hardening SH3D's XML parser against received models (XXE, entity expansion)

Research of 2026-12-05 for ticket `11-xxe-in-received-models`. Threat: an authenticated participant sends a 3D model (`.dae`, possibly inside a zip or a `.sh3d`) whose XML contains a DOCTYPE with external general or parameter entities (local file read, out-of-band exfiltration, SSRF) or an entity expansion (billion laughs). The receiver loads it with SH3D's unhardened parser.

Sources:
- official archive `SweetHome3D-7.6.1-src.zip` (SourceForge, `SweetHome3D-source/SweetHome3D-7.6.1-src/`), read without executing anything. Paths relative to `src/com/eteks/sweethome3d/` unless stated otherwise, line numbers from 7.6.1;
- JDK sources: `src.zip` of AdoptOpenJDK 8u292, Amazon Corretto 17.0.9 and OpenJDK 21.0.1, plus the `master` branch of the `openjdk/jdk11u` and `openjdk/jdk15u` repositories (GitHub) for 11 and 15. JDK paths are relative to the `java.xml` module (or to the root for 8);
- documentation: [`java.xml` module (JDK 21)](https://docs.oracle.com/en/java/javase/21/docs/api/java.xml/module-summary.html), [`XMLConstants` (Java 8)](https://docs.oracle.com/javase/8/docs/api/javax/xml/XMLConstants.html#ACCESS_EXTERNAL_DTD).

Complements `sh3d-xml-fragments.md` §4 (parse sites, absence of hardening), `sh3d-contents.md` (re-creation through `TemporaryURLContent`) and `sh3d-plugin-api.md` §1-2 (embedded runtimes, lifecycle), without repeating them. "inferred" = conclusion drawn from reading, not tested. The measurements of §2.3 were made with the JDK alone (Corretto 17.0.9 and OpenJDK 21.0.1, macOS arm64), without SH3D code. **Java 8, 11 and 15 were not executed** (the local JDK 8 is x86_64, unusable here): for them, only the source code was read.

## Summary

1. **Only `DAELoader` parses XML coming from a model.** SH3D has 3 XML parse sites, all `SAXParserFactory.newInstance().newSAXParser()` recreated **on each call**, without options: `j3d/DAELoader.java:182` (models), `io/DefaultHomeInputStream.java:370` (`Home.xml`), `viewcontroller/HomeController.java:3298` (update check). No third-party parser in `lib/`: it is the JDK's internal Xerces (`com.sun.org.apache.xerces.internal.jaxp.SAXParserFactoryImpl`, measured). **Pitfall**: `ModelManager.loadModel` tries the loaders **in order, without looking at the extension** (OBJ, then DAE, 3DS, LWS). Any model entry that `OBJLoader` rejects ends up in `DAELoader`, including a file named `model.obj`.
2. **`javax.xml.accessExternalDTD=""` set at runtime by the plugin blocks everything**: external general and parameter entities, external DTD, out-of-band exfiltration, relative paths. Measured on 17 and 21, with `SAXParserFactory` and `DocumentBuilderFactory`. The property is read **when each `SAXParser` is created** (`new XMLSecurityPropertyManager()` in the `SAXParserImpl` constructor), identical code in 8, 11, 15, 17 and 21. A parser created **before** keeps the old value, even after `reset()` (measured). A factory created before is covered. Since SH3D recreates factory and parser on each call, **nothing escapes in the 7.6.1 code**. Caveat: the JDK 21 doc says the read time is "unspecified"; this is the implementation's behaviour, not a guarantee.
3. **Billion laughs and quadratic expansion are already blocked by default**: 64,000 expansions and 5·10⁷ cumulative characters (measured, without configuring anything). The `jdk.xml.*` properties set at runtime are also read per parser (measured). `accessExternalSchema` and `accessExternalStylesheet` have **no effect** on a non-validating SAX parse: no need to set them.
4. **Nothing legitimate breaks in SH3D**: `Home.xml` never has a DOCTYPE, neither does the official updates file (verified), and Java preferences (`java.util.prefs`, DOCTYPE `preferences.dtd`) supply their DTD through an `EntityResolver`, which bypasses the check (measured: import OK). The only possible side effect concerns **other plugins** in the same JVM that would load an external DTD.
5. **Fallback (defence in depth): a "no DOCTYPE" barrier** on each received model, implemented by a JDK pre-parse that stops at `startDTD`. It decodes exactly like `DAELoader` (UTF-16 with or without BOM, UTF-8 BOM: measured), without scanning bytes by hand. Cost: one more SAX pass per received model.
6. **Outside XML, two neighbouring vectors not covered by JAXP** (inferred): absolute URLs in `init_from` (DAE) or `mtllib`/`map_Kd` (OBJ), which make outgoing requests; and the serialized `Home` entry of a received `.sh3d`, read by `ObjectInputStream` if `Home.xml` is absent.

**Recommendation**: set `javax.xml.accessExternalDTD=""` in the plugin constructor **and** pass each received model through the "no DOCTYPE" barrier before creating its `TemporaryURLContent`. Do not touch the other properties. Open two tickets for the vectors of point 6. Details in §5.

---

## 1. Where SH3D parses XML coming from received content

### 1.1 Parse sites

Search for `SAXParserFactory|DocumentBuilderFactory|XMLInputFactory|TransformerFactory|XMLReaderFactory|SchemaFactory|XPathFactory|javax.xml|org.xml|org.w3c` in `src/`: three sites, all following the same pattern.

| Site | Input | Reachable by a peer? |
|---|---|---|
| `j3d/DAELoader.java:180-184` `parseXMLStream` | model bytes (`load(URL)` → `openStream`) | **yes**: any model loaded by `ModelManager` |
| `io/DefaultHomeInputStream.java:368-373` `readHomeXML` | `Home.xml` entry of a `.sh3d`, or a bare XML stream | only if a received `.sh3d` is opened by SH3D (`HomeController.open`, `sh3d-contents.md` point 9). Our codec uses its own hardened parser (`sh3d-xml-fragments.md` §4.1) |
| `viewcontroller/HomeController.java:3296-3305` `readAvailableUpdates` | `http://www.sweethome3d.com/SweetHome3DUpdates.xml` (`viewcontroller/package.properties:146`) | no, but it goes over **plain HTTP**: an attacker on the LAN doing MITM can inject a DOCTYPE (inferred) |

All three do `SAXParserFactory.newInstance()` then `newSAXParser()` **on each call**; only `HomeController` adds `setValidating(false)`, which is already the default. None sets an `EntityResolver`: `DAEHandler` and `HomeXMLHandler` inherit `DefaultHandler.resolveEntity`, which returns `null` (no override of `resolveEntity` in these files). The parse runs on an `InputStream` without a system identifier: an entity with a relative path is resolved against the process's current directory (measured, case `relativeSys`).

Other formats, not XML:
- `OBJLoader` (text), `Max3DSLoader` (binary), `com.sun.j3d.loaders.lw3d.Lw3dLoader` (text, `j3dutils`). MTL files are read by `OBJLoader`, textures by `ImageIO` (PNG, JPEG, BMP, GIF), without XML;
- furniture and texture catalogs, including `.sh3f`: `.properties` files (`io/DefaultFurnitureCatalog`);
- help: HTML displayed by Swing, no XML parse;
- in the jars of `lib/` (search for `javax/xml/parsers` in the `.class` files): only iText (`XmlParser`, `HtmlParser`, `XmpReader`, `XfaForm`) and FreeHEP (`SAXTraverser`) reference it. SH3D only **writes** PDF and SVG with them (no use of `PdfReader`, `XmlParser` or `SAXTraverser` in `src/`): not reachable (inferred).

### 1.2 Any model can reach `DAELoader`

`ModelManager.loadModel(Content)` (`j3d/ModelManager.java:916-1030`):
- builds `{new OBJLoader(), new DAELoader(), new Max3DSLoader(), new Lw3dLoader()}`, plus any loaders named in the system property `com.eteks.sweethome3d.j3d.additionalLoaderClasses` (l. 217, 239-249);
- tries them **in this order on the same URL** and keeps the first that succeeds. `IllegalArgumentException`, `IncorrectFormatException`, `ParsingErrorException` and `IOException` move on to the next one (l. 1003-1010).

Consequence (inferred): the name or extension of the entry does not matter. **The content** of the main entry of each received model must be checked, whatever its name. The other zip entries (MTL, textures) are never parsed as XML.

### 1.3 Which JAXP implementation is used

- `lib/` (and `lib/java3d-1.6/`, `lib/macosx/`) contains neither `org/apache/xerces` classes nor a `META-INF/services/javax.xml.*` file (listing of the 16 jars). `SAXParserFactory.newInstance()` looks, in order: system property `javax.xml.parsers.SAXParserFactory`, `jaxp.properties`, `ServiceLoader` on the thread context class loader, then the JDK implementation (javadoc of `SAXParserFactory.newInstance`, sources 8 and 21).
- Measured on 17 and 21: `com.sun.org.apache.xerces.internal.jaxp.SAXParserFactoryImpl` and `DocumentBuilderFactoryImpl`.
- Another plugin embedding Xerces is not seen by `ServiceLoader`: each plugin has its own `URLClassLoader` (`sh3d-plugin-api.md` §2), and it is not the context class loader of SH3D's threads (inferred). It could only replace the implementation by setting the system property `javax.xml.parsers.SAXParserFactory`.

## 2. JAXP properties set at runtime

### 2.1 What the documentation says

- `javax.xml.accessExternalDTD` (JAXP 1.5, Java 7u40+): "Restrict access to external DTDs and external Entity References to the protocols specified". Value = list of protocols; empty string = **none**; default `all` ([`XMLConstants.ACCESS_EXTERNAL_DTD`](https://docs.oracle.com/javase/8/docs/api/javax/xml/XMLConstants.html#ACCESS_EXTERNAL_DTD)). `accessExternalSchema` covers loading XSD schemas, `accessExternalStylesheet` covers `xsl:import`/`include` (same page).
- Order of precedence (`java.xml` module, JDK 21): factory or parser API > system property > configuration file > `jaxp.properties` > defaults. SH3D sets nothing through the API, so the system property applies.
- Limits, specific to the JDK implementation (prefix `jdk.xml.`), with their defaults: `entityExpansionLimit` 64,000, `totalEntitySizeLimit` 5·10⁷, `maxGeneralEntitySizeLimit` 0 (unlimited), `maxParameterEntitySizeLimit` 10⁶, `entityReplacementLimit` 3·10⁶ (same page).
- **Read time** (same page): "The exact time at which system properties are read is unspecified. In order to ensure that the desired values are properly applied, applications should ensure that system properties are set appropriately prior to the creation of the first JAXP factory and are not modified thereafter." The plugin, however, sets them after startup. It therefore depends on the actual behaviour of the implementation (§2.2).

### 2.2 What the implementation does (sources)

- `com/sun/org/apache/xerces/internal/jaxp/SAXParserImpl.java`: the constructor does `fSecurityManager = new XMLSecurityManager(secureProcessing)` then `fSecurityPropertyMgr = new XMLSecurityPropertyManager()` (l. 132-133 in 8, 11u and 15u; l. 134-135 in 17 and 21). This constructor is called by `SAXParserFactory.newSAXParser()`.
- `utils/XMLSecurityPropertyManager.java`: the constructor calls `readSystemProperties()` (l. 91 in 8, l. 92 in 11u and 15u, l. 96 in 17 and 21), which reads `System.getProperty("javax.xml.accessExternalDTD")` then, failing that, `jaxp.properties`. Only the content of `jaxp.properties` is cached (`jdk/xml/internal/SecuritySupport.readJAXPProperty`, flag `firstTime`); the system property is re-read every time.
- `XMLSecurityManager` (`jdk.xml.*` limits): same pattern, `readSystemProperties()` in the constructor (`utils/XMLSecurityManager.java:205` in 8; `jdk/xml/internal/XMLSecurityManager.java:234` in 21).
- The check happens when each external entity is opened: `XMLEntityManager.startEntity` calls `SecuritySupport.checkAccess(expandedSystemId, fAccessExternalDTD, …)` and raises a **fatal** error if the protocol is not allowed (`impl/XMLEntityManager.java:1220-1229` in 8, l. 1315-1316 in 17 and 21). The check is **skipped** if the input comes from an application `EntityResolver` (`if (!fISCreatedByResolver)`).

Conclusion: the granularity is **the parser**. Factory created before the property → covered; parser created before → not covered. The 8u292 source (and not 8u202, the one SH3D embeds) was read; this code dates from JAXP 1.5 (7u40), so 8u202 should be identical (inferred). For 11 and 15: `master` branches of `jdk11u` and `jdk15u`, not the exact Zulu builds (inferred identical).

### 2.3 Measurements (JDK alone, 17.0.9 and 21.0.1, identical results)

Test program: it reproduces the `DAELoader` call (`SAXParserFactory.newInstance().newSAXParser().parse(InputStream, DefaultHandler)`), with a local HTTP server that counts requests. S0: defaults. Then `System.setProperty` of the three `accessExternal*` to `""` at runtime, and S1: new factory and new parser; S2: factory created before, parser after; S3: parser created before, reused after `reset()`; S4: `DocumentBuilderFactory`, new factory.

| Payload | S0 (defaults) | S1, S2, S4 | S3 |
|---|---|---|---|
| general entity `SYSTEM 'file:…'` | **file content read** | rejected (`'file' access is not allowed … accessExternalDTD`) | read |
| parameter entity `SYSTEM 'http://…'` | **request received** | rejected, no request | request |
| external DTD `<!DOCTYPE c SYSTEM 'http://…'>` | **request received** | rejected, no request | request |
| out-of-band exfiltration (`%file;` in a URL) | parse fails **but** `GET /leak?TOPSECRET` received | rejected, no request | exfiltrated |
| entity with relative path | resolved (current directory) | rejected | resolved |
| billion laughs (10⁹) | rejected `JAXP00010001` (64,000) | same | same |
| quadratic (100,000 chars × 1,000) | rejected `JAXP00010004` (5·10⁷) | same | same |
| internal entity only | OK | OK | OK |
| Collada without DOCTYPE, `xsi:schemaLocation` pointing to the server | OK, no request | OK, no request | OK |

Other measurements:
- `jdk.xml.entityExpansionLimit=100` set at runtime, then a new parser and 200 expansions: rejected "more than "100"". The limits are therefore also re-read per parser.
- The "exfiltration" row shows that a **failing** parse is not a protection: the leak happens before the error.
- Under the defaults, an expansion just below 5·10⁷ characters is still allowed: about 100 MB of `char` accumulated in `DAEHandler`'s `StringBuilder`. It is a nuisance, but not an outage (inferred).

### 2.4 When can the plugin set the property?

- `PluginManager.getPluginClass` does `loadClass` then `getConstructor` (l. 268, 277), without initializing the class. The plugin class is only initialized at the first `newInstance()` (l. 330), when the first `HomePane` is built (`sh3d-plugin-api.md` §2). This `HomePane` is built **after** the first home is read.
- The first home opened at launch is therefore parsed without the property. It is a local file, outside the threat studied. Any content received in a session arrives after the plugin constructor, hence after the property.
- `DAELoader` recreates its parser on each load, including in the `ModelManager` threads (`modelsLoader`). No parser created before the property is set is reused in the SH3D 7.6.1 code (the 3 sites of §1.1).
- Weak points: another plugin can reset the property to `all`, or set `javax.xml.parsers.SAXParserFactory` to a third-party Xerces. The `jdk.xml.*` properties are specific to the JDK. Support for `accessExternalDTD` by Apache Xerces-J was not checked: moot as long as SH3D does not embed it.

## 3. What the global property breaks (or not)

| Use | XML with external DTD? | Effect of `accessExternalDTD=""` |
|---|---|---|
| `Home.xml` (reading) | no: `XMLWriter` only writes `<?xml version='1.0'?>` (`io/XMLWriter.java:43`). The DTD of `HomeXMLHandler` (l. 80+) is only javadoc | none |
| Collada models | Collada is defined by an XSD schema (`xmlns`, `xsi:schemaLocation`), not by a DTD. A non-validating SAX parse does not load the schema (measured, no request) | none. A `.dae` with an external DOCTYPE would fail, but common exporters do not write one (inferred, not surveyed on a corpus) |
| Updates (`SweetHome3DUpdates.xml`) | no (file downloaded on 2026-12-05: neither `<!DOCTYPE` nor `<!ENTITY>`) | none; it is even hardened against MITM |
| Java preferences (`SweetHome3D.java:957`, `com/sm/…/SourceForgeSupport.java:156`) | `java.util.prefs.XmlSupport` writes `<!DOCTYPE preferences SYSTEM "http://java.sun.com/dtd/preferences.dtd">`, but supplies the DTD through its `Resolver` (`java/util/prefs/XmlSupport.java:248, 396`) | none: measured, `exportSubtree` then `importPreferences` work with the three properties at `""` (the check is skipped for input coming from a resolver, §2.2) |
| Catalogs, `.sh3f`, help | no XML | none |
| Other plugins in the same JVM | unknown | those that load an external DTD or entity without a resolver fail. Also setting `accessExternalSchema` or `accessExternalStylesheet` would additionally break XSD validation with `import` and XSLT with `include`: a reason to **only set `accessExternalDTD`** |

## 4. Fallbacks if the property is not enough

### 4.1 "No DOCTYPE" barrier by pre-parse (chosen)

Before materializing a received model (`sh3d-contents.md` §5), parse **the main entry** with a JDK parser that throws an exception in `startDTD`. This callback arrives at the DOCTYPE declaration, before the internal subset or an external DTD is processed. If a DOCTYPE is seen → reject the model. If the parse fails before any DOCTYPE (OBJ, 3DS, malformed XML), `DAELoader` will fail at the same place without having resolved any entity: accept.

```java
static boolean hasDoctype(InputStream in) throws ParserConfigurationException, SAXException {
  SAXParser p = SAXParserFactory.newInstance().newSAXParser();
  DefaultHandler2 h = new DefaultHandler2() {
    @Override public void startDTD(String n, String pub, String sys) throws SAXException { throw new DoctypeFound(); }
    @Override public InputSource resolveEntity(String n, String pub, String base, String sys) throws SAXException { throw new DoctypeFound(); }
  };
  p.setProperty("http://xml.org/sax/properties/lexical-handler", h);
  try { p.parse(in, h); return false; }
  catch (DoctypeFound e) { return true; }
  catch (SAXException | IOException e) { return false; }
}
```

Measured on 17 and 21:
- detected: UTF-8, UTF-8 with BOM, UTF-16BE with BOM, UTF-16LE **without** BOM; no request reached the server;
- not detected, rightly: Collada without DOCTYPE and text OBJ;
- `<c><!DOCTYPE …>` (DOCTYPE after the root): not detected by the barrier, but the default parser also fails without making a request (measured).

Why a pre-parse rather than a byte scan: the barrier uses **the same decoder** as `DAELoader` (same implementation, same encoding detection). A `grep "<!DOCTYPE"` would have to handle UTF-16/32 with or without BOM, EBCDIC and the `encoding` declaration by hand. The equivalence assumes that no `DAELoader` feature changes the decoding: it enables none (inferred).

Where to apply it:
- to the main entry of **each** received `model` content, whether a single file or a zip entry (`sh3d-contents.md` §5, "Primary"), whatever its name (§1.2);
- to `Home.xml` if a received `.sh3d` is ever opened by SH3D, and to each model it contains.

The other entries (MTL, textures, icons) are never parsed as XML.

Cost: one SAX pass per received model, on bytes already in memory or in the temporary zip. It is negligible compared with the transfer and the Java3D loading (inferred). The barrier depends neither on the system properties nor on when they are set. It only depends on `startDTD` (standard SAX2), so it also holds if the JAXP implementation is replaced.

### 4.2 Rejected

- **Rewriting the model** (reparse then rewrite, or conversion to OBJ through `OBJWriter`): the conversion goes through `ModelManager.loadModel`, that is, through the vulnerable step itself. A home-made XML rewrite of a Collada file is costly and adds little beyond the barrier.
- **Patching `DAELoader`**: an SH3D class, impossible from a plugin.
- **Replacing `jaxp.properties`** of the embedded runtime: out of reach for a plugin (signed installation on macOS, permissions on Windows), and global anyway.

## 5. Recommendation

1. **In the plugin constructor** (or a static initializer of its class, initialized at the same time, §2.4): `System.setProperty("javax.xml.accessExternalDTD", "")`. Set neither `accessExternalSchema` nor `accessExternalStylesheet` (no effect on SH3D, troublesome for other plugins). Leave the `jdk.xml.*` limits at their defaults: billion laughs and quadratic expansion are already blocked.
2. **§4.1 barrier on each received model**, before `new TemporaryURLContent(...)`. Rejection = invalid asset, signalled to the peer. It covers what the property does not guarantee: an unspecified read time, a value another plugin can change, a replaced implementation. A test that rejects the cases of §4.1 and accepts a real Collada file is enough.
3. **New tickets, outside XXE** (inferred, not tested):
   - **Absolute references in models**: `DAELoader` resolves `init_from` through `new URL(baseUrl, text)` (`j3d/DAELoader.java:668`). `OBJLoader` does the same for `mtllib` and `map_Kd` (`j3d/OBJLoader.java:1594, 1810`). An absolute value (`http://host/x.png`, `file:/…`, `jar:http://…`) replaces the base, which produces an outgoing request (SSRF, IP beacon) that `accessExternalDTD` does not cover. Lead: reject, in the barrier, any file reference that is not relative to the zip.
   - **Received `.sh3d` opened by SH3D**: if `Home.xml` is missing, `DefaultHomeInputStream` reads the `Home` entry through `ObjectInputStream` (l. 270-313, `readHomeObject` l. 350). This is Java deserialization of a peer's data. Never hand a received `.sh3d` to SH3D without having checked the presence of `Home.xml` and the absence of `Home`, or rebuild the zip oneself.

## Unknowns

- **Java 8, 11 and 15 not executed**: the equivalence rests on the source code (8u292, `jdk11u`/`jdk15u` `master`), not on the embedded builds (Oracle 8u202, Zulu 11.0.x, Zulu 15.0.x).
- **Nothing was executed with SH3D**: the `ModelManager` → `DAELoader` path on a hostile model, the barrier plugged into reception, and the absence of regression on a real corpus of `.dae` files are to be checked in the first prototype.
- **Collada corpus**: the absence of DOCTYPE in real `.dae` files is inferred from the nature of the format (XSD) and not surveyed on files exported by SketchUp, Blender or 3ds Max.
- **Apache Xerces-J** and its handling of `javax.xml.accessExternalDTD`: not checked (moot today).
