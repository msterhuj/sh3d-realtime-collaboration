# Durcir le parseur XML de SH3D contre les modèles reçus (XXE, expansion d'entités)

Recherche du 2026-12-05 pour le ticket `11-xxe-modeles-recus`. Menace : un participant authentifié envoie un modèle 3D (`.dae`, éventuellement dans un zip ou un `.sh3d`) dont le XML contient un DOCTYPE avec des entités externes générales ou paramètres (lecture de fichier local, exfiltration hors bande, SSRF) ou une expansion d'entités (billion laughs). Le récepteur le charge avec le parseur non durci de SH3D.

Sources :
- archive officielle `SweetHome3D-7.6.1-src.zip` (SourceForge, `SweetHome3D-source/SweetHome3D-7.6.1-src/`), lue sans rien exécuter. Chemins relatifs à `src/com/eteks/sweethome3d/` sauf mention contraire, numéros de ligne de 7.6.1 ;
- sources du JDK : `src.zip` d'AdoptOpenJDK 8u292, Amazon Corretto 17.0.9 et OpenJDK 21.0.1, plus la branche `master` des dépôts `openjdk/jdk11u` et `openjdk/jdk15u` (GitHub) pour 11 et 15. Les chemins JDK sont relatifs au module `java.xml` (ou à la racine pour 8) ;
- documentation : [module `java.xml` (JDK 21)](https://docs.oracle.com/en/java/javase/21/docs/api/java.xml/module-summary.html), [`XMLConstants` (Java 8)](https://docs.oracle.com/javase/8/docs/api/javax/xml/XMLConstants.html#ACCESS_EXTERNAL_DTD).

Complète `sh3d-xml-fragments.md` §4 (sites de parse, absence de durcissement), `sh3d-contenus.md` (recréation par `TemporaryURLContent`) et `sh3d-plugin-api.md` §1-2 (runtimes embarqués, cycle de vie), sans les répéter. « inféré » = conclusion tirée de la lecture, non testée. Les mesures du §2.3 ont été faites avec le JDK seul (Corretto 17.0.9 et OpenJDK 21.0.1, macOS arm64), sans code de SH3D. **Java 8, 11 et 15 n'ont pas été exécutés** (le JDK 8 local est x86_64, inutilisable ici) : pour eux, seul le code source a été lu.

## Résumé

1. **Seul `DAELoader` parse du XML venu d'un modèle.** SH3D a 3 sites de parse XML, tous `SAXParserFactory.newInstance().newSAXParser()` recréés **à chaque appel**, sans option : `j3d/DAELoader.java:182` (modèles), `io/DefaultHomeInputStream.java:370` (`Home.xml`), `viewcontroller/HomeController.java:3298` (vérification des mises à jour). Aucun parseur tiers dans `lib/` : c'est le Xerces interne du JDK (`com.sun.org.apache.xerces.internal.jaxp.SAXParserFactoryImpl`, mesuré). **Piège** : `ModelManager.loadModel` essaie les chargeurs **dans l'ordre, sans regarder l'extension** (OBJ, puis DAE, 3DS, LWS). Toute entrée de modèle que `OBJLoader` refuse finit dans `DAELoader`, y compris un fichier nommé `model.obj`.
2. **`javax.xml.accessExternalDTD=""` posé à l'exécution par le plugin bloque tout** : entités externes générales et paramètres, DTD externe, exfiltration hors bande, chemins relatifs. Mesuré sous 17 et 21, avec `SAXParserFactory` et `DocumentBuilderFactory`. La propriété est lue **à la création de chaque `SAXParser`** (`new XMLSecurityPropertyManager()` dans le constructeur de `SAXParserImpl`), code identique en 8, 11, 15, 17 et 21. Un parseur créé **avant** garde l'ancienne valeur, même après `reset()` (mesuré). Une fabrique créée avant est couverte. Comme SH3D recrée fabrique et parseur à chaque appel, **rien n'échappe dans le code de 7.6.1**. Réserve : la doc JDK 21 dit que le moment de lecture est « unspecified » ; c'est le comportement de l'implémentation, pas une garantie.
3. **Billion laughs et expansion quadratique sont déjà bloqués par défaut** : 64 000 expansions et 5·10⁷ caractères cumulés (mesuré, sans rien configurer). Les propriétés `jdk.xml.*` posées à l'exécution sont aussi lues par parseur (mesuré). `accessExternalSchema` et `accessExternalStylesheet` n'ont **aucun effet** sur un parse SAX non validant : inutile de les poser.
4. **Rien de légitime ne casse dans SH3D** : `Home.xml` n'a jamais de DOCTYPE, le fichier de mises à jour officiel non plus (vérifié), et les préférences Java (`java.util.prefs`, DOCTYPE `preferences.dtd`) fournissent leur DTD par un `EntityResolver`, ce qui contourne le contrôle (mesuré : import OK). Le seul effet de bord possible concerne d'**autres plugins** de la même JVM qui chargeraient une DTD externe.
5. **Repli (défense en profondeur) : une barrière « pas de DOCTYPE »** sur chaque modèle reçu, réalisée par un pré-parse JDK qui s'arrête à `startDTD`. Elle décode exactement comme `DAELoader` (UTF-16 avec ou sans BOM, BOM UTF-8 : mesuré), sans scanner d'octets à la main. Coût : une passe SAX de plus par modèle reçu.
6. **Hors XML, deux vecteurs voisins non couverts par JAXP** (inféré) : URL absolues dans `init_from` (DAE) ou `mtllib`/`map_Kd` (OBJ), qui font des requêtes sortantes ; et l'entrée `Home` sérialisée d'un `.sh3d` reçu, lue par `ObjectInputStream` si `Home.xml` est absent.

**Recommandation** : poser `javax.xml.accessExternalDTD=""` dans le constructeur du plugin **et** faire passer chaque modèle reçu par la barrière « pas de DOCTYPE » avant de créer son `TemporaryURLContent`. Ne pas toucher aux autres propriétés. Ouvrir deux tickets pour les vecteurs du point 6. Détails au §5.

---

## 1. Où SH3D parse du XML issu d'un contenu reçu

### 1.1 Sites de parse

Recherche de `SAXParserFactory|DocumentBuilderFactory|XMLInputFactory|TransformerFactory|XMLReaderFactory|SchemaFactory|XPathFactory|javax.xml|org.xml|org.w3c` dans `src/` : trois sites, tous du même modèle.

| Site | Entrée | Atteignable par un pair ? |
|---|---|---|
| `j3d/DAELoader.java:180-184` `parseXMLStream` | octets du modèle (`load(URL)` → `openStream`) | **oui** : tout modèle chargé par `ModelManager` |
| `io/DefaultHomeInputStream.java:368-373` `readHomeXML` | entrée `Home.xml` d'un `.sh3d`, ou un flux XML nu | seulement si l'on fait ouvrir un `.sh3d` reçu par SH3D (`HomeController.open`, `sh3d-contenus.md` point 9). Notre codec utilise son propre parseur durci (`sh3d-xml-fragments.md` §4.1) |
| `viewcontroller/HomeController.java:3296-3305` `readAvailableUpdates` | `http://www.sweethome3d.com/SweetHome3DUpdates.xml` (`viewcontroller/package.properties:146`) | non, mais il passe en **HTTP clair** : un attaquant sur le LAN qui fait du MITM peut injecter un DOCTYPE (inféré) |

Les trois font `SAXParserFactory.newInstance()` puis `newSAXParser()` **à chaque appel** ; seul `HomeController` ajoute `setValidating(false)`, qui est déjà la valeur par défaut. Aucun ne pose d'`EntityResolver` : `DAEHandler` et `HomeXMLHandler` héritent de `DefaultHandler.resolveEntity`, qui renvoie `null` (aucune surcharge de `resolveEntity` dans ces fichiers). Le parse se fait sur un `InputStream` sans identifiant système : une entité à chemin relatif est résolue par rapport au dossier courant du processus (mesuré, cas `relativeSys`).

Autres formats, non XML :
- `OBJLoader` (texte), `Max3DSLoader` (binaire), `com.sun.j3d.loaders.lw3d.Lw3dLoader` (texte, `j3dutils`). Les MTL sont lus par `OBJLoader`, les textures par `ImageIO` (PNG, JPEG, BMP, GIF), sans XML ;
- catalogues de meubles et de textures, y compris `.sh3f` : fichiers `.properties` (`io/DefaultFurnitureCatalog`) ;
- aide : HTML affiché par Swing, pas de parse XML ;
- dans les jars de `lib/` (recherche de `javax/xml/parsers` dans les `.class`) : seuls iText (`XmlParser`, `HtmlParser`, `XmpReader`, `XfaForm`) et FreeHEP (`SAXTraverser`) y font référence. SH3D ne fait qu'**écrire** du PDF et du SVG avec eux (aucune utilisation de `PdfReader`, `XmlParser` ou `SAXTraverser` dans `src/`) : non atteignables (inféré).

### 1.2 Tout modèle peut atteindre `DAELoader`

`ModelManager.loadModel(Content)` (`j3d/ModelManager.java:916-1030`) :
- construit `{new OBJLoader(), new DAELoader(), new Max3DSLoader(), new Lw3dLoader()}`, plus d'éventuels chargeurs nommés dans la propriété système `com.eteks.sweethome3d.j3d.additionalLoaderClasses` (l. 217, 239-249) ;
- les essaie **dans cet ordre sur la même URL** et garde le premier qui réussit. `IllegalArgumentException`, `IncorrectFormatException`, `ParsingErrorException` et `IOException` font passer au suivant (l. 1003-1010).

Conséquence (inféré) : le nom ou l'extension de l'entrée n'a aucune importance. Il faut contrôler **le contenu** de l'entrée principale de chaque modèle reçu, quel que soit son nom. Les autres entrées du zip (MTL, textures) ne sont jamais parsées comme XML.

### 1.3 Quelle implémentation JAXP est utilisée

- `lib/` (et `lib/java3d-1.6/`, `lib/macosx/`) ne contient ni classes `org/apache/xerces` ni fichier `META-INF/services/javax.xml.*` (listing des 16 jars). `SAXParserFactory.newInstance()` cherche dans l'ordre : propriété système `javax.xml.parsers.SAXParserFactory`, `jaxp.properties`, `ServiceLoader` sur le chargeur de contexte du thread, puis l'implémentation du JDK (javadoc de `SAXParserFactory.newInstance`, sources 8 et 21).
- Mesuré sous 17 et 21 : `com.sun.org.apache.xerces.internal.jaxp.SAXParserFactoryImpl` et `DocumentBuilderFactoryImpl`.
- Un autre plugin qui embarquerait Xerces n'est pas vu par `ServiceLoader` : chaque plugin a son propre `URLClassLoader` (`sh3d-plugin-api.md` §2), et ce n'est pas le chargeur de contexte des threads de SH3D (inféré). Il ne pourrait remplacer l'implémentation qu'en posant la propriété système `javax.xml.parsers.SAXParserFactory`.

## 2. Les propriétés JAXP posées à l'exécution

### 2.1 Ce que dit la documentation

- `javax.xml.accessExternalDTD` (JAXP 1.5, Java 7u40+) : « Restrict access to external DTDs and external Entity References to the protocols specified ». Valeur = liste de protocoles ; chaîne vide = **aucun** ; défaut `all` ([`XMLConstants.ACCESS_EXTERNAL_DTD`](https://docs.oracle.com/javase/8/docs/api/javax/xml/XMLConstants.html#ACCESS_EXTERNAL_DTD)). `accessExternalSchema` couvre le chargement de schémas XSD, `accessExternalStylesheet` les `xsl:import`/`include` (même page).
- Ordre de priorité (module `java.xml`, JDK 21) : API de la fabrique ou du parseur > propriété système > fichier de configuration > `jaxp.properties` > défauts. SH3D ne pose rien par API, donc la propriété système s'applique.
- Limites, propres à l'implémentation du JDK (préfixe `jdk.xml.`), avec leurs défauts : `entityExpansionLimit` 64 000, `totalEntitySizeLimit` 5·10⁷, `maxGeneralEntitySizeLimit` 0 (sans limite), `maxParameterEntitySizeLimit` 10⁶, `entityReplacementLimit` 3·10⁶ (même page).
- **Moment de lecture** (même page) : « The exact time at which system properties are read is unspecified. In order to ensure that the desired values are properly applied, applications should ensure that system properties are set appropriately prior to the creation of the first JAXP factory and are not modified thereafter. » Le plugin, lui, les pose après le démarrage. Il dépend donc du comportement réel de l'implémentation (§2.2).

### 2.2 Ce que fait l'implémentation (sources)

- `com/sun/org/apache/xerces/internal/jaxp/SAXParserImpl.java` : le constructeur fait `fSecurityManager = new XMLSecurityManager(secureProcessing)` puis `fSecurityPropertyMgr = new XMLSecurityPropertyManager()` (l. 132-133 en 8, 11u et 15u ; l. 134-135 en 17 et 21). Ce constructeur est appelé par `SAXParserFactory.newSAXParser()`.
- `utils/XMLSecurityPropertyManager.java` : le constructeur appelle `readSystemProperties()` (l. 91 en 8, l. 92 en 11u et 15u, l. 96 en 17 et 21), qui lit `System.getProperty("javax.xml.accessExternalDTD")` puis, à défaut, `jaxp.properties`. Seul le contenu de `jaxp.properties` est mis en cache (`jdk/xml/internal/SecuritySupport.readJAXPProperty`, drapeau `firstTime`) ; la propriété système est relue à chaque fois.
- `XMLSecurityManager` (limites `jdk.xml.*`) : même schéma, `readSystemProperties()` dans le constructeur (`utils/XMLSecurityManager.java:205` en 8 ; `jdk/xml/internal/XMLSecurityManager.java:234` en 21).
- Le contrôle a lieu à l'ouverture de chaque entité externe : `XMLEntityManager.startEntity` appelle `SecuritySupport.checkAccess(expandedSystemId, fAccessExternalDTD, …)` et lève une erreur **fatale** si le protocole n'est pas permis (`impl/XMLEntityManager.java:1220-1229` en 8, l. 1315-1316 en 17 et 21). Le contrôle est **sauté** si l'entrée vient d'un `EntityResolver` de l'application (`if (!fISCreatedByResolver)`).

Conclusion : la granularité est **le parseur**. Fabrique créée avant la propriété → couverte ; parseur créé avant → non couvert. La source 8u292 (et non 8u202, celle que SH3D embarque) a été lue ; ce code date de JAXP 1.5 (7u40), donc 8u202 devrait être identique (inféré). Pour 11 et 15 : branches `master` de `jdk11u` et `jdk15u`, pas les builds exacts de Zulu (inféré identique).

### 2.3 Mesures (JDK seul, 17.0.9 et 21.0.1, résultats identiques)

Programme de test : il reproduit l'appel de `DAELoader` (`SAXParserFactory.newInstance().newSAXParser().parse(InputStream, DefaultHandler)`), avec un serveur HTTP local qui compte les requêtes. S0 : défauts. Puis `System.setProperty` des trois `accessExternal*` à `""` à l'exécution, et S1 : nouvelle fabrique et nouveau parseur ; S2 : fabrique créée avant, parseur après ; S3 : parseur créé avant, réutilisé après `reset()` ; S4 : `DocumentBuilderFactory`, nouvelle fabrique.

| Charge | S0 (défauts) | S1, S2, S4 | S3 |
|---|---|---|---|
| entité générale `SYSTEM 'file:…'` | **contenu du fichier lu** | rejet (`'file' access is not allowed … accessExternalDTD`) | lu |
| entité paramètre `SYSTEM 'http://…'` | **requête reçue** | rejet, aucune requête | requête |
| DTD externe `<!DOCTYPE c SYSTEM 'http://…'>` | **requête reçue** | rejet, aucune requête | requête |
| exfiltration hors bande (`%file;` dans une URL) | parse en échec **mais** `GET /leak?TOPSECRET` reçu | rejet, aucune requête | exfiltré |
| entité à chemin relatif | résolue (dossier courant) | rejet | résolue |
| billion laughs (10⁹) | rejet `JAXP00010001` (64 000) | idem | idem |
| quadratique (100 000 car. × 1 000) | rejet `JAXP00010004` (5·10⁷) | idem | idem |
| entité interne seule | OK | OK | OK |
| Collada sans DOCTYPE, `xsi:schemaLocation` vers le serveur | OK, aucune requête | OK, aucune requête | OK |

Autres mesures :
- `jdk.xml.entityExpansionLimit=100` posé à l'exécution, puis nouveau parseur et 200 expansions : rejet « more than "100" ». Les limites sont donc aussi relues par parseur.
- La ligne « exfiltration » montre qu'un parse **en échec** n'est pas une protection : la fuite a lieu avant l'erreur.
- Sous le défaut, une expansion juste sous 5·10⁷ caractères reste permise : environ 100 Mo de `char` accumulés dans le `StringBuilder` de `DAEHandler`. C'est gênant, mais ce n'est pas une panne (inféré).

### 2.4 Quand le plugin peut-il poser la propriété ?

- `PluginManager.getPluginClass` fait `loadClass` puis `getConstructor` (l. 268, 277), sans initialiser la classe. La classe du plugin n'est initialisée qu'au premier `newInstance()` (l. 330), lors de la construction du premier `HomePane` (`sh3d-plugin-api.md` §2). Ce `HomePane` est construit **après** la lecture du premier home.
- Le premier home ouvert au lancement est donc parsé sans la propriété. C'est un fichier local, hors de la menace étudiée. Tout contenu reçu en session arrive après le constructeur du plugin, donc après la propriété.
- `DAELoader` recrée son parseur à chaque chargement, y compris dans les threads de `ModelManager` (`modelsLoader`). Aucun parseur créé avant la pose n'est réutilisé dans le code de SH3D 7.6.1 (les 3 sites du §1.1).
- Fragilités : un autre plugin peut remettre la propriété à `all`, ou poser `javax.xml.parsers.SAXParserFactory` vers un Xerces tiers. Les propriétés `jdk.xml.*` sont propres au JDK. Le support de `accessExternalDTD` par Apache Xerces-J n'a pas été vérifié : sans objet tant que SH3D n'en embarque pas.

## 3. Ce que la propriété globale casse (ou non)

| Usage | XML avec DTD externe ? | Effet de `accessExternalDTD=""` |
|---|---|---|
| `Home.xml` (lecture) | non : `XMLWriter` n'écrit que `<?xml version='1.0'?>` (`io/XMLWriter.java:43`). La DTD de `HomeXMLHandler` (l. 80+) n'est que de la javadoc | aucun |
| Modèles Collada | Collada est défini par un schéma XSD (`xmlns`, `xsi:schemaLocation`), pas par une DTD. Un parse SAX non validant ne charge pas le schéma (mesuré, aucune requête) | aucun. Un `.dae` avec un DOCTYPE externe échouerait, mais les exporteurs courants n'en écrivent pas (inféré, non relevé sur un corpus) |
| Mises à jour (`SweetHome3DUpdates.xml`) | non (fichier téléchargé le 2026-12-05 : ni `<!DOCTYPE` ni `<!ENTITY>`) | aucun ; il est même durci contre un MITM |
| Préférences Java (`SweetHome3D.java:957`, `com/sm/…/SourceForgeSupport.java:156`) | `java.util.prefs.XmlSupport` écrit `<!DOCTYPE preferences SYSTEM "http://java.sun.com/dtd/preferences.dtd">`, mais fournit la DTD par son `Resolver` (`java/util/prefs/XmlSupport.java:248, 396`) | aucun : mesuré, `exportSubtree` puis `importPreferences` fonctionnent avec les trois propriétés à `""` (le contrôle est sauté pour une entrée venant d'un résolveur, §2.2) |
| Catalogues, `.sh3f`, aide | pas de XML | aucun |
| Autres plugins de la même JVM | inconnu | ceux qui chargent une DTD ou une entité externe sans résolveur échouent. Poser aussi `accessExternalSchema` ou `accessExternalStylesheet` casserait en plus la validation XSD avec `import` et les XSLT avec `include` : raison de **ne poser que `accessExternalDTD`** |

## 4. Replis si la propriété ne suffit pas

### 4.1 Barrière « pas de DOCTYPE » par pré-parse (retenue)

Avant de matérialiser un modèle reçu (`sh3d-contenus.md` §5), parser **l'entrée principale** avec un parseur JDK qui lève une exception dans `startDTD`. Ce rappel arrive à la déclaration du DOCTYPE, avant que le sous-ensemble interne ou une DTD externe soit traité. Si un DOCTYPE est vu → refuser le modèle. Si le parse échoue avant tout DOCTYPE (OBJ, 3DS, XML mal formé), `DAELoader` échouera au même endroit sans avoir résolu d'entité : accepter.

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

Mesuré sous 17 et 21 :
- détectés : UTF-8, UTF-8 avec BOM, UTF-16BE avec BOM, UTF-16LE **sans** BOM ; aucune requête n'a atteint le serveur ;
- non détectés, à raison : Collada sans DOCTYPE et OBJ texte ;
- `<c><!DOCTYPE …>` (DOCTYPE après la racine) : non détecté par la barrière, mais le parseur par défaut échoue aussi sans faire de requête (mesuré).

Pourquoi un pré-parse plutôt qu'un scan d'octets : la barrière utilise **le même décodeur** que `DAELoader` (même implémentation, même détection d'encodage). Un `grep "<!DOCTYPE"` devrait gérer à la main UTF-16/32 avec ou sans BOM, EBCDIC et la déclaration `encoding`. L'équivalence suppose qu'aucune fonctionnalité de `DAELoader` ne change le décodage : il n'en active aucune (inféré).

Où l'appliquer :
- à l'entrée principale de **chaque** contenu `model` reçu, qu'il s'agisse d'un fichier seul ou d'une entrée de zip (`sh3d-contenus.md` §5, « Primaire »), quel que soit son nom (§1.2) ;
- à `Home.xml` si l'on fait un jour ouvrir un `.sh3d` reçu par SH3D, et à chaque modèle qu'il contient.

Les autres entrées (MTL, textures, icônes) ne sont jamais parsées comme XML.

Coût : une passe SAX par modèle reçu, sur des octets déjà en mémoire ou dans le zip temporaire. C'est négligeable devant le transfert et le chargement Java3D (inféré). La barrière ne dépend ni des propriétés système ni du moment où elles sont posées. Elle dépend seulement de `startDTD` (SAX2 standard), donc elle tient aussi si l'implémentation JAXP est remplacée.

### 4.2 Écartés

- **Réécrire le modèle** (reparse puis réécriture, ou conversion en OBJ par `OBJWriter`) : la conversion passe par `ModelManager.loadModel`, c'est-à-dire par l'étape vulnérable elle-même. Une réécriture XML maison d'un Collada coûte cher et apporte peu de plus que la barrière.
- **Patcher `DAELoader`** : classe de SH3D, impossible depuis un plugin.
- **Remplacer `jaxp.properties`** du runtime embarqué : hors de portée d'un plugin (installation signée sous macOS, droits sous Windows), et global de toute façon.

## 5. Recommandation

1. **Dans le constructeur du plugin** (ou un initialiseur statique de sa classe, initialisée au même moment, §2.4) : `System.setProperty("javax.xml.accessExternalDTD", "")`. Ne poser ni `accessExternalSchema` ni `accessExternalStylesheet` (sans effet sur SH3D, gênants pour d'autres plugins). Laisser les limites `jdk.xml.*` par défaut : billion laughs et expansion quadratique sont déjà bloqués.
2. **Barrière §4.1 sur chaque modèle reçu**, avant `new TemporaryURLContent(...)`. Refus = asset invalide, signalé au pair. Elle couvre ce que la propriété ne garantit pas : un moment de lecture non spécifié, une valeur qu'un autre plugin peut changer, une implémentation remplacée. Un test qui refuse les cas du §4.1 et accepte un Collada réel suffit.
3. **Nouveaux tickets, hors XXE** (inféré, non testé) :
   - **Références absolues dans les modèles** : `DAELoader` résout `init_from` par `new URL(baseUrl, texte)` (`j3d/DAELoader.java:668`). `OBJLoader` fait de même pour `mtllib` et `map_Kd` (`j3d/OBJLoader.java:1594, 1810`). Une valeur absolue (`http://hôte/x.png`, `file:/…`, `jar:http://…`) remplace la base, ce qui produit une requête sortante (SSRF, balise d'IP) que `accessExternalDTD` ne couvre pas. Piste : refuser, dans la barrière, toute référence de fichier qui n'est pas relative au zip.
   - **`.sh3d` reçu ouvert par SH3D** : si `Home.xml` manque, `DefaultHomeInputStream` lit l'entrée `Home` par `ObjectInputStream` (l. 270-313, `readHomeObject` l. 350). C'est de la désérialisation Java de données d'un pair. Ne jamais remettre à SH3D un `.sh3d` reçu sans avoir vérifié la présence de `Home.xml` et l'absence de `Home`, ou reconstruire le zip soi-même.

## Inconnues

- **Java 8, 11 et 15 non exécutés** : l'équivalence repose sur le code source (8u292, `jdk11u`/`jdk15u` `master`), pas sur les builds embarqués (Oracle 8u202, Zulu 11.0.x, Zulu 15.0.x).
- **Rien n'a été exécuté avec SH3D** : le chemin `ModelManager` → `DAELoader` sur un modèle hostile, la barrière branchée sur la réception, et l'absence de régression sur un vrai corpus de `.dae` sont à vérifier au premier prototype.
- **Corpus Collada** : l'absence de DOCTYPE dans les `.dae` réels est inférée de la nature du format (XSD) et non relevée sur des fichiers exportés par SketchUp, Blender ou 3ds Max.
- **Apache Xerces-J** et la prise en compte de `javax.xml.accessExternalDTD` : non vérifié (sans objet aujourd'hui).
