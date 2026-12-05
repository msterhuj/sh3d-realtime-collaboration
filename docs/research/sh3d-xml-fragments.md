# Sweet Home 3D : réutiliser le format XML (`HomeXMLExporter` / `HomeXMLHandler`) comme codec réseau

Recherche du 2026-12-05 pour le ticket du protocole hôte-invités. Question : pour les valeurs transmises (snapshots d'objets à la création, groupes de propriétés à la modification), peut-on réutiliser le format XML de SH3D en l'appliquant à des fragments enveloppés dans `<home>…</home>` (option A), ou faut-il un codec binaire écrit à la main (option B) ? Rappel : la sérialisation Java est exclue (RCE à la désérialisation).

Sources : archive officielle `SweetHome3D-7.6.1-src.zip` (SourceForge, `SweetHome3D-source/SweetHome3D-7.6.1-src/`), lue sans rien exécuter. Les chemins sont relatifs à `src/com/eteks/sweethome3d/`, numéros de ligne de 7.6.1. Complète `sh3d-plugin-api.md` §7, `sh3d-inventaire-modele.md` et `sh3d-contenus.md`, sans les répéter. « inféré » = conclusion tirée de la lecture, non testée avec SH3D. Les mesures du §5 ont été faites avec le JDK seul (OpenJDK 21, macOS), sans le code de SH3D.

## Résumé

1. **Écrire un objet isolé : oui**, par sous-classe de `HomeXMLExporter`. Toutes les méthodes d'écriture par type sont `protected` (`writePieceOfFurniture`, `writeWall`, `writeRoom`, `writePolyline`, `writeDimensionLine`, `writeLabel`, `writeLevel`, `writeCamera`, `writeCompass`, `writeEnvironment`, `writeBackgroundImage`, `writePrint`, `writeTexture`, `writeMaterial`, `writeTextStyle`, `writeBaseboard`) et `XMLWriter` est public. Deux surcharges sont **obligatoires** :
   - `getId(Object)` (protected) : sans elle, un objet qui a un niveau provoque une **`NullPointerException`** (`writeAttribute("level", null)`), et les jonctions de murs sont **perdues en silence** ;
   - `getExportedContentName(Object, Content)` (protected) : sans elle, `savedContentNames` (package-private) vaut `null` et **tous les attributs de contenu (`model`, `icon`, `planIcon`, `image`) sont omis en silence**. La surcharger permet d'écrire notre identifiant d'asset (digest SHA-1).
2. **Relire un fragment : oui, mais par post-traitement.** `HomeXMLHandler` construit toujours un `Home` **temporaire** et y ajoute les objets lus. Les fabriques `createXxx` sont **`private`** (sauf `createPrint`). Les crochets utilisables sont :
   - `resolveObject(objet, élément, attributs)` (protected), appelé pour **chaque** objet créé, valeurs comprises. Il donne accès aux attributs bruts (`level`, `wallAtStart`, `wallAtEnd`) ;
   - `parseContent(élément, attributs, nomAttribut)` (protected), par lequel passent **tous** les contenus : c'est là qu'on branche notre résolveur par digest ;
   - `set*Attributes` (protected), qui appliquent **tous** les attributs, valeurs par défaut comprises.

   Les références vers des objets absents du document sont **remises à `null`** (niveau) ou ignorées (murs joints) : il faut les relier ensuite aux objets du home vivant, par id.
3. **Couverture** : le format couvre **toutes** les propriétés « doc » de `sh3d-inventaire-modele.md`, y compris les propriétés personnalisées (`String` et `Content`) et les champs fixés à la création (`resizable`, `deformable`, `texturable`, `horizontallyRotatable`, `doorOrWindow`, `dropOnTopElevation`). Écarts :
   - le **prix** et **`movable`** d'un **groupe** sont écrits mais pas relus ;
   - le **nom**, le **`renderer`** et les propriétés personnalisées des caméras **top et visiteur** sont écrits mais pas relus ;
   - les **caractères de contrôle** d'une chaîne ne sont pas échappés (XML mal formé), et `\t`/`\r` dans un attribut reviennent sous forme d'espace ;
   - un meuble d'une **sous-classe étrangère** (autre plugin) est écrit sous une balise inconnue et ignoré à la relecture.
4. **Sûreté** :
   - SH3D parse avec `SAXParserFactory.newInstance()` **sans aucun durcissement** (`io/DefaultHomeInputStream.java:370`). Sous le JDK, les entités externes sont résolues par défaut (vérifié sous JDK 21 : une entité `SYSTEM 'file:///etc/hosts'` est lue).
   - **On peut durcir nous-mêmes** : c'est nous qui créons le parseur et appelons `parse(in, handler)`. `disallow-doctype-decl` ne gêne pas, car l'exporteur n'écrit jamais de DOCTYPE.
   - **Aucune instanciation de classe par nom** dans le chemin XML : pas d'attribut `class`, pas de réflexion. La classe est choisie par un `if/else` sur 5 noms de balise littéraux, et les enums passent par `valueOf`.
   - **Mais** `parseContent` fait `new URLContent(new URL(valeur))` sur **n'importe quelle URL** du document (`file:`, `http:`, `jar:http:`, UNC sous Windows). Sans surcharge, un pair malveillant fait lire des fichiers locaux ou contacter des hôtes arbitraires (SSRF, fuite NTLM). Ce n'est pas une RCE, mais **la surcharge de `parseContent` est obligatoire**.
5. **Taille et coût** :
   - un snapshot de meuble type fait **~0,5 Ko** en XML ;
   - un déplacement (x, y, angle) **ne peut pas** passer par `HomeXMLHandler`, qui exige un élément complet. En XML ad hoc, il fait **~105 octets** ; en binaire, **30 octets** avec un UUID de 16 octets, moins avec un handle de session ;
   - parse SAX avec un parseur réutilisé : **~2 à 4 µs** par message (mesuré, JDK 21), contre ~45 à 100 µs si l'on recrée la fabrique à chaque fois. Décodage binaire : ~0,02 µs ;
   - à 30 ms de lot et 5 participants, les deux options sont **négligeables** en débit comme en CPU.
6. **Codec binaire** : il faut environ **12 types valeur composites**, **9 enums**, **6 formes de tableaux**, **3 sortes de références** et `Content` (liste au §6), plus une **table par classe** de ~200 propriétés, et un constructeur par classe pour les snapshots.
7. **Conséquence principale** (inféré) : les **modifications** demandent de toute façon une table propriété → getter/setter côté plugin, car `HomeXMLHandler` ne sait pas appliquer un sous-ensemble d'attributs à un objet existant. L'option A n'économise donc que l'encodage des **snapshots** (15 classes) et des **types valeur**. Le reste du codec est à écrire dans les deux cas.

---

## 1. Écrire un `HomeObject` isolé avec `HomeXMLExporter`

### 1.1 Ce qui est accessible

- `ObjectXMLExporter<T>` (`io/ObjectXMLExporter.java`) est une classe abstraite publique. Elle a `writeElement(XMLWriter, T)` public, ainsi que `getTag`, `writeAttributes` et `writeChildren` protected. `getTag` dérive la balise du **nom simple de la classe**, sans le préfixe `Home` : `HomeDoorOrWindow` → `doorOrWindow`, `HomeShelfUnit` → `shelfUnit`, `ObserverCamera` → `observerCamera`.
- `HomeXMLExporter` (`io/HomeXMLExporter.java`) est une classe publique, avec un constructeur public implicite. Ses méthodes d'écriture protected :

| Méthode | Ligne | Remarques |
|---|---|---|
| `writePieceOfFurniture(XMLWriter, HomePieceOfFurniture)` | 369 | délègue à la classe interne protected `PieceOfFurnitureExporter` ; récursive pour les groupes (enfants imbriqués) |
| `writeWall`, `writeRoom`, `writePolyline`, `writeDimensionLine`, `writeLabel` | 579-784 | |
| `writeLevel` | 344 | image de fond comprise |
| `writeCamera(XMLWriter, Camera, String attribute)` | 308 | `id` écrit seulement si `attribute` ∉ {`observerCamera`, `topCamera`} |
| `writeCompass`, `writeEnvironment` | 284, 182 | **sans `id`** : ids fixes (`sh3d-plugin-api.md` §4) |
| `writeBackgroundImage`, `writePrint` | 224, 246 | |
| `writeTexture(…, String attribute)`, `writeMaterial(…, Content model)`, `writeTextStyle`, `writeBaseboard` | 832, 555, 789, 809 | types valeur seuls |

- `writeProperties(XMLWriter, HomeObject)` et `writeProperty(…)` sont **private** (l. 859, 873). Ils sont appelés à l'intérieur de chaque `writeXxx` : les propriétés personnalisées d'un objet sont donc écrites automatiquement. Les propriétés **du home**, elles, ne sont écrites que par `writeChildren(Home)` : pour les transmettre seules, il faut les écrire nous-mêmes (`<property name value/>`, trivial avec `XMLWriter`).
- `XMLWriter` (`io/XMLWriter.java`) : `public XMLWriter(OutputStream)` écrit l'en-tête `<?xml version='1.0'?>` et encode en UTF-8. `writeStartElement`, `writeEndElement` et `writeAttribute` sont publics, et il faut appeler `flush()` à la fin.

Recette (inférée) : sous-classe `FragmentExporter extends HomeXMLExporter` ; `w.writeStartElement("home"); w.writeAttribute("version", "7400"); writePieceOfFurniture(w, piece); w.writeEndElement(); w.flush();`, à exécuter sur l'EDT, puisque l'exporteur lit le modèle.

À éviter : `writeElement(XMLWriter, Home)` sur le home vivant. Son `writeAttributes` appelle `home.setVersion(CURRENT_VERSION)` (l. 114), une mutation silencieuse, et il écrit tout le home.

### 1.2 Ce qui casse sans surcharge

| Point | Code | Effet sur un fragment | Correctif |
|---|---|---|---|
| Ids de niveau et de mur | `getId(Object)` (l. 81) lit `levelIds`/`wallIds`, remplis **uniquement** par `writeElement(Home)` (l. 97-107) | `level` : `writer.writeAttribute("level", null)` → `replaceByEntities(null)` → **NPE** (meubles l. 384, murs, pièces, polylignes, cotes, textes ; `printedLevel` l. 272). `wallAtStart`/`wallAtEnd` : protégés par `if (id != null)` (l. 590, 597) → **jonction perdue sans erreur** | surcharger `getId` : `return object == null ? null : ((HomeObject)object).getId();` |
| Noms de contenus | `getExportedContentName` (l. 907) renvoie `null` si `savedContentNames == null` ; le setter est **package-private** (l. 73) | attributs `model`, `icon`, `planIcon`, `image` (textures, images de fond) et `value` des propriétés `Content` **omis** ; à la relecture, `image` est `#REQUIRED` dans la DTD, mais `parseContent` rend alors `null` sans erreur | surcharger `getExportedContentName(owner, content)` : renvoyer l'identifiant d'asset (par exemple `sha1:<base64>`). Le propriétaire est fourni (meuble, texture, image de fond, `HomeObject`) |
| Version | `createHome` du handler lit `version` ; sinon `new Home()` vaut `CURRENT_VERSION` (`model/Home.java:432`) | sans conséquence ; écrire `version` documente le format | écrire `version='7400'` |

### 1.3 Détails d'écriture utiles

- Les flottants passent par `String.valueOf(float)` (`XMLWriter.writeFloatAttribute`), qui fait un aller-retour exact avec `Float.parseFloat`. Seuls les coefficients de `modelRotation` et des matrices de `Transformation` sont arrondis à 0, 1 ou -1 sous 1E-6 (`floatToString`, l. 892).
- Les couleurs sont écrites en `%08X`, et relues par `Long.parseLong(…, 16)`.
- Les valeurs par défaut ne sont pas écrites (`writeBooleanAttribute(name, v, défaut)`…). Le handler applique alors **sa** valeur par défaut (§2.3).
- L'échappement de `XMLWriter.replaceByEntities` (l. 217) couvre `& < ' "` et `\n`. **Il n'échappe ni `\t`, ni `\r`, ni les caractères de contrôle U+0000-U+001F** (voir §3.2).

## 2. Relire un fragment avec `HomeXMLHandler`

### 2.1 Fonctionnement

`HomeXMLHandler extends org.xml.sax.helpers.DefaultHandler` (`io/HomeXMLHandler.java:470`) :
- `startElement("home")` → `createHome` (**private**, l. 900) → `new Home(...)`, passé par `resolveObject` → `setHome`.
- À la fin de chaque élément, `endElement` (l. 594) fait `createXxx` (private) → `resolveObject` → `setXxxAttributes` (protected), puis `this.home.addXxx(obj)` et `obj.setLevel(this.levels.get(levelId))` (l. 657-714).
- `endDocument` (l. 844) relie `printedLevels` et les jonctions de murs, **uniquement entre objets du document** (`this.joinedWalls`, `this.home.getLevels()`).
- `getHome()` (public) renvoie le home construit.

Crochets protected disponibles :

| Crochet | Appelé pour | Usage pour un fragment |
|---|---|---|
| `resolveObject(Object, String élément, Map attributs)` (l. 892) | `Home`, `Level`, `Camera`, meubles et groupes, `Wall`, `Room`, `Polyline`, `DimensionLine`, `Label`, et les valeurs `HomeTexture`, `HomeMaterial`, `TextStyle`, `Baseboard`, `BackgroundImage`, `HomePrint`, `Sash`, `LightSource`, `Transformation` | **mémoriser** les ids référencés (`level`, `wallAtStart`, `wallAtEnd`) ; récupérer aussi des valeurs isolées (§2.4) |
| `parseContent(String élément, Map attributs, String nomAttribut)` (l. 1929) | chaque contenu : icônes et modèle des meubles, `image` des textures et images de fond, propriétés `type="CONTENT"` | **résolveur d'assets** (§2.3) |
| `setHomeAttributes`, `setCompassAttributes`, `setCameraAttributes`, `setLevelAttributes`, `setPieceOfFurnitureAttributes`, `setWallAttributes`, `setRoomAttributes`, `setPolylineAttributes`, `setDimensionLineAttributes`, `setLabelAttributes` | après la création | peu utiles : ils lisent des piles d'état **private** (`textures`, `materials`, `textStyles`, `properties`) |
| `createPrint` | `print` | seule fabrique protected |
| `setHome(Home)` | | changer d'élément racine |
| `startElement` / `endElement` / `endDocument` (publics, SAX) | | interception possible avant ou après `super` |

`setEnvironmentAttributes`, toutes les autres fabriques `createXxx`, `setProperties` et les `parse*` sont **private**.

### 2.2 Références vers le home vivant

- **Niveau** : `this.levels` (private) n'est rempli que par les éléments `<level>` du document. Pour un meuble ou un mur dont le niveau n'est pas dans le fragment, `setLevel(this.levels.get(id))` pose **`null`**.
  - Solution (inférée) : dans `resolveObject`, noter `objet → attributs.get("level")` ; après le parse, retrouver le niveau vivant par id et faire `setLevel` au moment de l'insertion dans le home vivant. On le fait de toute façon, puisque `Home.add*` impose `selectedLevel` (`sh3d-plugin-api.md` §5).
- **Murs joints** : `joinedWalls` (private) n'est résolu qu'entre murs du document (l. 868-884). Un id absent est ignoré sans erreur. Solution : noter `wallAtStart`/`wallAtEnd` dans `resolveObject`, puis relier aux murs vivants par id. La réciprocité reste à poser explicitement (`sh3d-inventaire-modele.md` §9).
- **Enfants d'un groupe** : ils sont **imbriqués** dans l'élément du groupe et construits par le handler (pile `groupsFurniture`, l. 568 et 663). Un snapshot de groupe contient donc des snapshots complets de ses enfants, et non des références.
  - Grouper des meubles existants (dans SH3D : `DELETE` des meubles puis `ADD` d'un groupe contenant **les mêmes instances**, `sh3d-plugin-api.md` §3) donnerait chez le récepteur de **nouvelles instances, avec les mêmes ids**. Il faut alors supprimer les anciennes (inféré).
  - Substituer l'instance vivante dans `resolveObject` est possible, mais `setPieceOfFurnitureAttributes` la modifierait (événements sur le modèle vivant) et le constructeur de `HomeFurnitureGroup` retirerait son niveau. C'est déconseillé (inféré).
- **Ne pas renvoyer le home vivant depuis `resolveObject(home, "home", …)`** : à la fin, `setHomeAttributes` écraserait `name`, `selectedLevel`, `camera`, `basePlanLocked`, le tri et `backgroundImage` (mis à `null` si absent, l. 934). Il faut garder le home temporaire, puis transplanter : `clone()` garde l'id et remet `level` et les jonctions à `null`, ou bien supprimer l'objet du home temporaire avant de l'ajouter au home vivant. Le home temporaire pose un écouteur sur ses niveaux (`model/Home.java:450-476`) : ne pas réutiliser ses instances de `Level` telles quelles (inféré).
- **Objets uniques** (`environment`, `compass`, caméras `topCamera`/`observerCamera`) : le handler les applique aux instances du **home temporaire** (l. 606, 608, 632-642). Il faut ensuite recopier les valeurs dans le home vivant, par setters.

### 2.3 Contenus : brancher notre résolveur

- Comportement par défaut de `parseContent` (l. 1929-1979) :
  1. `new URLContent(new URL(valeur))` si la valeur est une URL absolue, **quelle qu'elle soit** ;
  2. sinon `contentContext.lookupContent(nom)`, mais `setContentContext` et `HomeContentContext` sont **package-private** (l. 516), donc inaccessibles ;
  3. sinon, recherche d'une ressource du catalogue de même `catalogId` (`isSameContent`, par nom d'entrée de jar) ;
  4. sinon `SAXException("Missing URL base")`.
- **Surcharge** (inférée) : `parseContent` reçoit `attributs`, ce qui inclut `catalogId`. Elle renvoie le `Content` local associé au digest, en réutilisant **la même instance** par digest (`sh3d-contenus.md` §5.1). Si l'asset n'est pas encore là, elle lève une `SAXException`. Le parse étant synchrone, **l'asset doit être disponible avant d'appliquer le snapshot**. L'alternative (contenu provisoire puis remplacement) oblige à reconstruire les `HomeTexture`, `HomeMaterial` et `BackgroundImage`, qui sont immuables.
- **Motif de mur** : résolu par nom dans `preferences.getPatternsCatalog()` (l. 1506-1513), et ignoré s'il est inconnu. Il faut passer les préférences du plugin au constructeur. `new HomeXMLHandler()` sans préférences crée un `DefaultUserPreferences(false, null)` (l. 510), qui ne lit pas les catalogues (`io/DefaultUserPreferences.java:61-75`).

### 2.4 Pas de mise à jour partielle

- Les `set*Attributes` appliquent **toutes** les propriétés. Un attribut absent devient la valeur par défaut, par exemple :
  - `setNameVisible("true".equals(null))` → `false`, `setVisible(true)` (l. 1346, 1359) ;
  - `room.setFloorColor(null)`, `setFloorTexture(null)` (l. 1565-1566) ;
  - `wall.setHeight(null)`, `setArcExtent(null)` (l. 1490-1492).

  Et les fabriques **exigent** les attributs requis (`parseFloat` lève « Missing float attribute » : `width`, `depth`, `height` d'un meuble, coordonnées d'un mur…).
- Conséquence : un « groupe de propriétés modifiées » ne peut pas être appliqué par `HomeXMLHandler` à un objet existant. Pour l'appliquer, il faudrait parser un objet complet temporaire, puis recopier les propriétés voulues par leurs getters et setters. Il faut donc une **table propriété → getter/setter** côté plugin, quelle que soit l'option retenue (inféré).
- Réutilisation possible pour les **valeurs** (inférée, non testée) : `resolveObject` est appelé pour `HomeTexture`, `HomeMaterial`, `TextStyle`, `Baseboard`, `Sash`, `LightSource` et `Transformation`, même quand l'élément est directement sous `<home>` (les piles `textures` et `textStyles` existent déjà). On peut donc encoder la valeur d'une propriété complexe (par exemple `LEFT_SIDE_TEXTURE`) avec `writeTexture` côté émetteur, et la capturer dans `resolveObject` côté récepteur. Les points (`<point>`) ne passent pas par `resolveObject`.

### 2.5 Réutilisation d'une instance

`startDocument` (l. 521) ne vide ni `printedLevelIds`, ni `textures`, ni les piles `properties`/`textStyles`. `printedLevelIds` n'est **jamais** vidé. Il faut donc créer **un handler par message**, ce qui est peu coûteux si on lui passe les préférences (inféré).

## 3. Couverture des propriétés persistées

### 3.1 Comparaison avec `sh3d-inventaire-modele.md`

| Classe | Couvert (écrit **et** relu) | Écarts |
|---|---|---|
| `Home` | `version`, `name`, `camera`, `selectedLevel`, `wallHeight`, `basePlanLocked`, `furnitureSortedProperty`, `furnitureDescendingSorted`, propriétés `String`, `furnitureVisibleProperty`, `backgroundImage`, `print`, `storedCamera` | `Home.setProperty` n'accepte que des `String` ; le handler ignore une propriété `Content` du home (l. 927) |
| `Level` | tout (`id`, `name`, `elevation`, `floorThickness`, `height`, `elevationIndex`, `visible`, `viewable`, image de fond, propriétés) | — |
| `Wall` | tout, y compris `pattern` (par nom), `height`/`heightAtEnd`/`arcExtent` nullables, plinthes, `topColor` | `symmetric` (non persisté, déjà noté dans l'inventaire) |
| `Room`, `Polyline`, `DimensionLine`, `Label` | tout (pour une polyligne, `visibleIn3D` = présence de `elevation` ; `dashPattern` seulement si `CUSTOMIZED`) | — |
| `HomePieceOfFurniture` | tout, y compris `catalogId`, `creator`, `license`, `information`, `modelSize`, `modelCenteredAtOrigin`, `modelFlags`, `modelRotation`, `modelTransformations`, `*InPlan`, `price`, `valueAddedTaxPercentage`, `currency`, `staircaseCutOutShape`, `dropOnTopElevation` et les **champs fixés à la création** `resizable`, `deformable`, `texturable`, `horizontallyRotatable`, `doorOrWindow` (passés au constructeur `Catalog*`, l. 1250-1316) | `pitch`/`roll` ne sont relus que si `isHorizontallyRotatable()` (cohérent avec le modèle) |
| `HomeDoorOrWindow` | `wallThickness`, `wallDistance`, `wallWidth/Left/Height/Top`, `cutOutShape`, `wallCutOutOnBothSides`, `widthDepthDeformable`, `boundToWall` (posé **après** x/y/angle, donc préservé), `sashes` | `horizontallyRotatable` n'est pas écrit : il vaut toujours `false` (`model/CatalogDoorOrWindow.java:789`) |
| `HomeLight`, `HomeShelfUnit` | `power`, `lightSources`, `lightSourceMaterialNames` ; `shelfElevations`, `shelfBoxes` | — |
| `HomeFurnitureGroup` | enfants, `name`, `angle`, `modelMirrored`, `visible`, `catalogId`, `description`, `information`, `license`, `creator`, style du nom, propriétés ; la géométrie est recalculée depuis les enfants | **`price`** : écrit (l. 433-441) mais **pas relu**. Le prix propre d'un groupe sans enfant tarifé (`HomeFurnitureGroup.setPrice`) est perdu. **`movable`** : écrit mais **pas relu** pour un groupe, recalculé comme le ET des enfants (`model/HomeFurnitureGroup.java:114`), alors que `setMovable` (3.1) permet une autre valeur |
| `Camera` (mémorisées, chemin vidéo) | tout (`id`, `name`, `lens`, x/y/z, `yaw`, `pitch`, `fieldOfView`, `time`, `renderer`, propriétés) | — |
| `topCamera`, `observerCamera` | position, `time`, `lens`, `fixedSize` | **`name`, `renderer` et propriétés personnalisées** : écrits mais **pas relus**. Le handler ne recopie que `setCamera` (6 champs), `time`, `lens` et `fixedSize` (l. 632-642 ; `model/Camera.java:351`). C'est de l'état de vue d'après l'inventaire (§13), donc sans conséquence probable |
| `Compass`, `HomeEnvironment` | tout | — |
| Valeurs | `HomeTexture` (y compris `fittingArea`, `leftToRightOriented`, `catalogId`, `creator`), `HomeMaterial`, `TextStyle`, `Baseboard`, `BackgroundImage`, `HomePrint`, `Sash`, `LightSource`, `Transformation`, `BoxBounds` | — |
| Propriétés personnalisées des `HomeObject` | `String` et `Content` (`type="CONTENT"`), sur tous les objets, y compris environnement, boussole et caméras | voir §3.2 |

### 3.2 Écarts de fidélité du format lui-même

- **Caractères de contrôle** : `replaceByEntities` n'échappe que `& < ' "` et `\n`. Une chaîne qui contient U+0001…U+001F (hors `\t`, `\n`, `\r`), par exemple dans une propriété de plugin ou un texte, produit un XML **mal formé** : le parse échoue chez le récepteur. Dans un attribut, `\t` et `\r` sont normalisés en espace par tout parseur XML (normalisation des valeurs d'attribut). Dans le texte d'un `Label`, `\r\n` devient `\n` (inféré des règles XML 1.0). Les surrogates isolés deviennent `?` (`OutputStreamWriter`).
- **Sous-classes étrangères** : la balise vient de `getClass().getSimpleName()` (`ObjectXMLExporter.getTag`). Un meuble d'une sous-classe définie par un autre plugin est écrit sous une balise que le handler ignore (`if/else` sur 5 noms, l. 648-652). L'objet est perdu. C'est rare, mais SH3D se comporte de la même façon sur un `.sh3d` (inféré).
- **Fichiers anciens** : le handler convertit encore des attributs hérités (`backFaceShown`, `doorOrWindow='true'` sur `pieceOfFurniture`, `version` < 5500 pour `modelCenteredAtOrigin`). C'est sans effet sur des fragments écrits par 7.x.

## 4. Sûreté du chemin XML

### 4.1 Parseur

- SH3D : `SAXParserFactory.newInstance().newSAXParser()` **sans aucune option** (`io/DefaultHomeInputStream.java:370-372`). C'est aussi le cas dans `j3d/DAELoader.java:182` (modèles Collada) et dans `viewcontroller/HomeController.java:3298`, qui ne fait que `setValidating(false)`. `lib/` ne contient aucun parseur XML tiers et aucun `META-INF/services/javax.xml.parsers.*` : c'est l'implémentation du JDK (Xerces interne) qui sert.
- Mesuré (JDK 21, fabrique par défaut) : une entité externe `<!ENTITY e SYSTEM 'file:///etc/hosts'>` est **résolue** et son contenu livré à `characters`. Le comportement par défaut des JDK 8/11/15 embarqués devrait être le même (inféré, non vérifié). Les limites `jdk.xml.*` du JDK (expansion d'entités) s'appliquent par défaut (inféré de la documentation JAXP, non vérifié ici).
- **Durcissement côté plugin** : c'est nous qui créons le `SAXParser` et appelons `parse(InputStream, handler)`, donc tout est sous notre contrôle :
  - `factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)`, plus `external-general-entities` et `external-parameter-entities` à `false`, `XMLConstants.FEATURE_SECURE_PROCESSING` à `true`, `setXIncludeAware(false)`. Mesuré sous JDK 21 : un DOCTYPE est alors **rejeté**. L'exporteur n'écrit jamais de DOCTYPE (`XMLWriter`, l. 43), donc ce durcissement ne coûte rien ;
  - défense en profondeur : `DefaultHandler` implémente `EntityResolver`, et la sous-classe peut surcharger `resolveEntity` pour lever une exception ;
  - borner la taille du message **avant** le parse. `characters` accumule dans un `StringBuilder` sans limite (l. 589).

### 4.2 Instanciation par nom

- Aucune : pas d'attribut `class` dans la DTD (l. 79-464), pas de `Class.forName`, `newInstance` ou réflexion dans `HomeXMLHandler`, `HomeXMLExporter`, `ObjectXMLExporter` ni `XMLWriter` (recherche dans le code). Les classes instanciées forment un ensemble fermé, choisi par nom de balise littéral. Les enums passent par `valueOf`, et une valeur inconnue est ignorée (`try/catch IllegalArgumentException`). Le motif est cherché par nom dans le catalogue local.
- **Surface résiduelle (inféré)** :
  - **URL arbitraires** via `parseContent`. Un `Content` qui pointe vers `file:`, `http:`, `jar:http:` ou `file://hôte/partage` (UNC) serait ouvert par le rendu (`ModelManager`, `TextureManager`), ce qui ouvre la voie au SSRF, à la fuite de hash NTLM sous Windows et à la lecture de fichiers locaux. Ces fichiers seraient ensuite embarqués dans le `.sh3d` de l'hôte (`INCLUDE_ALL_CONTENT`) ou renvoyés par notre couche d'assets. **La surcharge de `parseContent` ferme ce chemin**, puisque tous les contenus y passent.
  - **Valeurs non validées** : `Float.parseFloat` accepte `NaN`, `Infinity` et les flottants hexadécimaux. Les tailles des tableaux (`point`, `sash`, `material`…) ne sont pas bornées. La validation métier reste à faire, dans les deux options.
  - **Hors codec** : les assets reçus sont parsés par les chargeurs de SH3D. `DAELoader` utilise le même parseur non durci : un modèle `.dae` reçu d'un pair peut contenir une XXE (lecture de fichier local au chargement, ou requête sortante). À traiter dans le ticket des assets, par exemple en refusant les DTD dans les `.dae` reçus avant de les remettre à SH3D (inféré).

## 5. Taille et coût de parse

Fichiers d'exemple écrits à la main, dans l'ordre et avec les attributs qu'émet `PieceOfFurnitureExporter.writeAttributes` pour un meuble de catalogue (ids UUID, contenus nommés `sha1:<base64>`) :

| Message | Taille |
|---|---|
| Snapshot de meuble (`<?xml…?><home version='7400'><pieceOfFurniture id level catalogId name creator model icon planIcon x y angle width depth height modelSize license/></home>`) | **491 octets** (387 en gzip) ; davantage avec matériaux, transformations, propriétés ou texture |
| Déplacement en XML ad hoc (`<set id='pieceOfFurniture-<uuid>' x y angle/>`), **non lisible par `HomeXMLHandler`** | **105 octets** |
| Déplacement en binaire (`DataOutputStream` : op 1 o + UUID 16 o + masque 1 o + 3 `float`) | **30 octets** ; ~18 avec un handle de session sur 4 octets |

Micro-benchmark (JDK 21, `SAXParser` durci réutilisé avec `reset()`, handler qui recopie les attributs dans une `HashMap` comme `HomeXMLHandler.startElement` ; 3 × 200 000 itérations après chauffe) :

| Opération | Coût par message |
|---|---|
| SAX, snapshot de meuble | ~3,6 µs |
| SAX, déplacement XML ad hoc | ~2,1 µs |
| SAX avec `SAXParserFactory.newInstance()` + `newSAXParser()` à chaque message | ~45 à 100 µs |
| Décodage binaire du déplacement | ~0,02 µs |

- `HomeXMLHandler` ajoute la construction des objets : un `Catalog*`, le meuble et une vingtaine de setters, sur un `Home` temporaire. Inféré : quelques µs de plus, et toujours moins de 20 µs avec un parseur réutilisé.
- **Ordre de grandeur pour la session** (inféré) :
  - 5 participants qui déplacent en continu, à un lot toutes les 30 ms, font ~170 messages/s ;
  - en XML ad hoc, cela représente ~18 Ko/s et < 1 ms de CPU par seconde ;
  - en binaire, ~5 Ko/s et un coût négligeable.

  Les deux sont **négligeables sur un LAN**. Le seul piège mesurable est de recréer la fabrique SAX à chaque message (~×20).

## 6. Option B : types à encoder

À partir de `sh3d-inventaire-modele.md` et des constructeurs relus ici.

**Scalaires** : `boolean`, `int`, `long` (`Camera.time`), `float`, `Float`/`Integer`/`Long` nullables (hauteurs de mur, couleurs, `shininess`, `modelSize`, `pitch` d'un `Label`), `String` nullable, `BigDecimal` (`price`, `valueAddedTaxPercentage`).

**Enums (9)** : `Polyline.CapStyle`, `JoinStyle`, `DashStyle`, `ArrowStyle` ; `TextStyle.Alignment` ; `Camera.Lens` ; `HomeEnvironment.DrawingMode` ; `AspectRatio` ; `HomePrint.PaperOrientation`. Le tri du tableau de meubles est un nom (`String`). Encodage par nom recommandé, pour la compatibilité entre versions (inféré).

**Tableaux (6 formes)** :
- `float[][]` de points (`Room`, `Polyline`, au moins 1 ou 2 points) ;
- `float[3][3]` `modelRotation` ;
- `float[]` (`dashPattern`, `shelfElevations`) ;
- `String[]` (`lightSourceMaterialNames`) ;
- `List<String>` (`furnitureVisibleProperties`) ;
- `List<Camera>` (`storedCameras`, `cameraPath`).

**Types valeur composites (12)** :

| Type | Champs |
|---|---|
| `HomeTexture` | catalogId, name, creator, image (`Content`), width, height, xOffset, yOffset, angle, scale, fittingArea, leftToRightOriented |
| `HomeMaterial` (tableau) | name, key, color?, texture?, shininess? |
| `TextStyle` | fontName?, fontSize, bold, italic, alignment |
| `Baseboard` | thickness, height, color?, texture? |
| `BackgroundImage` | image, scaleDistance, 4 coordonnées d'échelle, xOrigin, yOrigin, visible |
| `HomePrint` | orientation, 6 dimensions de papier, 3 booléens, `printedLevels` (références), planScale?, header?, footer? |
| `Sash` (tableau) | 5 floats |
| `LightSource` (tableau) | x, y, z, color, diameter? |
| `Transformation` (tableau) | name, matrice 3×4 |
| `BoxBounds` (tableau) | 6 floats |
| `Camera` (dans les listes) | id, name, lens, x, y, z, yaw, pitch, fieldOfView, time, renderer, propriétés |
| propriétés personnalisées | `Map<String, String | Content>` |

**Références (3 + 1)** : niveau (id), mur (id, pour les jonctions), enfants d'un groupe (snapshots imbriqués). S'y ajoutent les contenus, désignés par leur digest (`sh3d-contenus.md` §4). Le motif de mur (`TextureImage`) est désigné par son nom dans le catalogue local.

**Snapshots** : 15 classes à construire chacune avec le bon constructeur. Les champs fixés à la création passent par `Catalog*` (`CatalogPieceOfFurniture`, `CatalogDoorOrWindow`, `CatalogLight`, `CatalogShelfUnit`, avec 25 à 30 arguments chacun, l. 1274-1316), et l'ordre des setters compte (`boundToWall` en dernier, `visibleIn3D` avant `elevation`, pitch et roll seulement si la rotation horizontale est permise).

Taille du travail (inféré) : ~12 encodeurs de valeurs plus une table d'environ 200 propriétés. Les tables de propriétés et l'ordre d'application sont à écrire **aussi** avec l'option A (§2.4). Ce que l'option A épargne réellement : les 15 constructeurs de snapshots, les 12 encodeurs de valeurs, et le suivi des futurs champs de SH3D (le format XML évolue avec l'application).

---

## Inconnues

- **Rien n'a été exécuté avec SH3D** : la sous-classe d'exporteur, la sous-classe de handler (`resolveObject` + `parseContent` + reliaison par id), la transplantation par `clone()` et la capture de valeurs isolées dans `resolveObject` (§2.4) sont déduites de la lecture. Un premier prototype devrait faire l'aller-retour export → parse → comparaison champ par champ, pour chaque classe du §3.1.
- **Stabilité de `HomeXMLExporter`/`HomeXMLHandler` entre versions** : non comparée (seules les classes de `sh3d-contenus.md` §8 l'ont été). Ce sont des classes `io`, sans garantie d'API. Un pair 7.5 et un pair 7.6.1 ont le même format (`sh3d-plugin-api.md`, en-tête), mais un écart de version entre l'hôte et un invité n'est pas couvert.
- **Défauts XML des JDK 8/11/15 embarqués** (résolution des entités externes, limites `jdk.xml.*`) : mesurés seulement sous JDK 21. Le durcissement proposé rend la question sans objet pour notre parseur, pas pour ceux de SH3D (`DefaultHomeInputStream`, `DAELoader`).
- **Coût réel de `HomeXMLHandler`** (construction des `Catalog*` et setters) : non mesuré, seulement estimé.
- **Ordre des événements** déclenchés chez le récepteur par la transplantation (`clone`, `add`, `setLevel`, jonctions) : non audité. Il interagit avec les cascades décrites dans `sh3d-inventaire-modele.md` §11.
