# Sweet Home 3D : lire, identifier, transmettre et recréer les contenus (assets)

Recherche du 2026-12-05 pour le ticket `06-assets-en-session`. Sources primaires uniquement, en lecture seule :
- l'archive officielle `SweetHome3D-7.6.1-src.zip`. Les chemins `src/...` sont relatifs à `SweetHome3D-7.6.1-src/`, sous `src/com/eteks/sweethome3d/` sauf mention contraire ;
- pour la stabilité des signatures : les mêmes fichiers extraits des archives officielles `SweetHome3D-5.3-src.zip` (2016) et `SweetHome3D-6.4-src.zip` (SourceForge, `SweetHome3D-source/`).

Ce document complète `sh3d-plugin-api.md` §6 et ne répète pas ce qui y est établi. « déduit » = conclusion tirée de la lecture du code, non testée.

## Résumé

1. **Tous les contenus réellement présents dans un modèle sont des `URLContent`.** Il en existe 6 classes dans 7.6.1 :
   - `URLContent`, `TemporaryURLContent`, `ResourceURLContent` et `SimpleURLContent` (package `tools`, API garantie) ;
   - `HomeURLContent` (`io`, package-private) ;
   - `FileUserPreferences.PreferencesURLContent` (`io`, `private static`).

   Aucune autre implémentation de `Content` n'existe dans les sources (recherche de `implements Content`, `extends *URLContent` et `new Content()`).
2. **L'unité d'octets d'un contenu n'est pas toujours un seul flux.** `DefaultHomeOutputStream.writeHome` applique 4 règles :
   - (a) `ResourceURLContent` multi-parties dans un jar : toutes les entrées du **dossier** de l'entrée ;
   - (b) `HomeURLContent` dont l'entrée contient un `/` : toutes les entrées du **premier segment** (`N/`) ;
   - (c) toute autre `URLContent` `jar:` qui n'est pas une `SimpleURLContent` (cas de `TemporaryURLContent`, `PreferencesURLContent`, `URLContent`) : **toutes les entrées du zip** ;
   - (d) sinon, `openStream()` seul.

   Un plugin qui veut les mêmes octets doit appliquer les mêmes règles.
3. **Le digest SHA-1 de SH3D est invariant d'une machine à l'autre et d'une représentation à l'autre** (déduit, avec une forte présomption) :
   - il porte uniquement sur les **octets concaténés** des entrées « significatives », triées par nom ;
   - il exclut `LICENSE.TXT` et n'inclut ni les noms ni les longueurs ;
   - le même modèle donne le même digest qu'il soit un `ResourceURLContent` de catalogue, une `TemporaryURLContent` importée, ou un `HomeURLContent` relu d'un `.sh3d`.

   Preuve indirecte : à chaque ouverture, `HomeContentContext.lookupContent` compare le digest recalculé sur le `HomeURLContent` à celui écrit dans l'entrée `ContentDigests`, qui avait été calculé sur la représentation d'origine. S'ils différaient, tout fichier serait déclaré endommagé.
4. **Le digest est accessible** par `ContentDigestManager.getInstance().getContentDigest(content)` (public, mais dans `io`, non garanti). On peut aussi le recalculer avec les seules classes de `tools`. La seule difficulté est de reconnaître `HomeURLContent`, package-private : il faut tester le nom de classe (déduit).
5. **Recréer un contenu chez un autre participant** (déduit) :
   - écrire les octets dans un fichier temporaire (contenu simple) ou dans un zip temporaire qui contient **uniquement** les entrées du contenu, avec des noms relatifs ;
   - puis construire `new TemporaryURLContent(url)`, ou `new TemporaryURLContent(new URL("jar:" + zipUrl + "!/" + entrée))` pour un zip.

   C'est exactement ce que fait l'assistant d'import (`swing/ImportedFurnitureWizardStepsPanel.copyToTemporaryOBJContent`). SH3D l'affiche, puis l'embarque à l'enregistrement, aussi bien en `INCLUDE_ALL_CONTENT` qu'en `INCLUDE_TEMPORARY_CONTENT`. Le digest du contenu recréé est égal à celui de l'original (déduit du point 3).
6. **L'application enregistre toujours en `INCLUDE_ALL_CONTENT`** (`SweetHome3D.getHomeRecorder` : `new HomeFileRecorder(0, false, prefs, false, true, true)`). **Tout** est donc embarqué dans le `.sh3d`, y compris les `ResourceURLContent` du catalogue par défaut. Rien n'est seulement référencé. La copie locale d'un invité est donc autonome dès qu'il l'enregistre avec SH3D.
7. **Les contenus du catalogue par défaut existent sur chaque installation 7.6.1.** Ce sont des `ResourceURLContent` vers `Furniture.jar` ou `Textures.jar`, mais leur URL contient le chemin d'installation, qui varie. Pour éviter de transférer leurs octets, il faut envoyer `catalogId` + digest, puis chercher localement la pièce ou la texture de même id et vérifier son digest (déduit). C'est le mécanisme de `HomeContentContext.findUserPreferencesContent`, qui compare par digest.
8. **Une maison entière peut être écrite dans un flux et relue depuis un flux** avec `DefaultHomeOutputStream` et `DefaultHomeInputStream` (`io`, publics) :
   - la relecture **recopie tout le flux dans un fichier temporaire**, puis crée des `HomeURLContent` qui pointent dedans ;
   - elle lit le flux **jusqu'à EOF**, car `CopiedInputStream.close` recopie le reste. Sur un socket, il faut donc fournir un flux borné (tramage par longueur) (déduit).
9. **Il n'existe aucun accès garanti au `HomeRecorder` de l'application** : `Plugin` n'expose pas `HomeApplication`, et `HomeController` n'a pas de getter `application`. `HomeFileRecorder` ne travaille qu'avec des noms de fichiers ou des URL. En revanche, `HomeController.open(String)` (`viewcontroller`, garanti) lit avec le recorder de l'application, qui accepte une URL (`acceptUrl = true`).
10. **Stabilité** : entre 6.4 et 7.6.1, les fichiers concernés sont identiques au code près, sauf 6 lignes de robustesse dans `DefaultHomeInputStream` et un `isSignificant` ajouté dans un cas réservé au développement dans `ContentDigestManager`. Entre 5.3 et 7.6.1, les changements sont **uniquement additifs** pour les signatures publiques, et la sémantique du digest est déjà la même en 5.3.
11. **Fichiers temporaires** : `OperatingSystem.createTemporaryFile` (`tools`, garanti) crée le fichier dans le dossier temporaire de session de SH3D et l'appelle avec `deleteOnExit`. Les dossiers de session âgés de plus de 7 jours sont purgés par les lancements suivants. Un contenu référencé par le modèle ou par la pile d'undo ne doit pas être supprimé pendant la session (déduit).

---

## 1. Où des `Content` apparaissent dans le modèle

Champs de type `Content` ou porteurs de `Content` (`grep` des champs de `model/*.java`, hors catalogue) :

| Porteur | Champ | Origine typique → classe |
|---|---|---|
| `HomePieceOfFurniture` | `icon`, `planIcon`, `model` | catalogue par défaut → `ResourceURLContent` ; import → `TemporaryURLContent` ; « Mes meubles » → `PreferencesURLContent` ; fichier relu → `HomeURLContent` |
| `HomeTexture` (murs G/D, sol et plafond de `Room`, `Baseboard`, `HomeEnvironment` sol/ciel, `HomePieceOfFurniture.texture`, `HomeMaterial.texture`) | `image` | catalogue de textures → `ResourceURLContent` ; import → `TemporaryURLContent` ; texture extraite d'un modèle → `SimpleURLContent` ; relu → `HomeURLContent` |
| `BackgroundImage` (`Home`, `Level`) | `image` | import → `TemporaryURLContent` (`swing/BackgroundImageWizardStepsPanel`) |
| `HomeObject` (7.2) | propriétés `Content` (`setProperty(String,Object)`) | dialogue des propriétés additionnelles → `TemporaryURLContent` (`swing/HomeFurniturePanel`, ligne ~1646) ; plugin |
| `Home.groundTexture` | `HomeTexture` (champ conservé pour la rétrocompatibilité) | — |

Lieux de création des contenus (`grep "new TemporaryURLContent|copyToTemporaryURLContent|new SimpleURLContent|new ResourceURLContent"`) :

- **Modèle importé, fichier unique** (OBJ+MTL sur disque, 3DS, DAE…) : chargé, puis réécrit en OBJ dans un zip temporaire `import*.zip` avec ses MTL et textures (`OBJWriter.writeNodeInZIPFile`). Résultat : `TemporaryURLContent("jar:<import.zip>!/<nom>.obj")` (`ImportedFurnitureWizardStepsPanel.updateController` → `copyToTemporaryOBJContent`).
- **Modèle importé depuis un zip** : le zip de l'utilisateur est copié tel quel (`copyToTemporaryURLContent`). Le contenu devient `TemporaryURLContent("jar:<copie>!/<première entrée chargeable>")`. **Tout** le zip, y compris des fichiers étrangers au modèle, fait alors partie du contenu (même méthode, boucle `zipIn.getNextEntry`).
- **Icône d'un meuble importé** : PNG généré dans `icon*.png` → `TemporaryURLContent` (`swing/ModelPreviewComponent.getIcon`). L'import ne crée **pas** de `planIcon` (`ImportedFurnitureWizardController`, l. 197-203).
- **Texture issue d'un modèle**, quand on modifie ses matériaux : `new SimpleURLContent(textureImageUrl)`, où l'URL pointe vers une entrée du zip du modèle (`j3d/ModelManager.getMaterials`, l. ~1579). Elle est enveloppée dans `new HomeTexture(new CatalogTexture(null, nom, image, -1, -1, creator))`.
- **Catalogue par défaut** : `ResourceURLContent(DefaultFurnitureCatalog.class, "/com/eteks/sweethome3d/io/resources/…", multiPartModel)`. Le constructeur prend `multiPartModel#N=true` pour les modèles rangés dans un dossier (`io/DefaultFurnitureCatalog.getContent`). Pour une bibliothèque `.sh3f` : `ResourceURLContent(new URL("jar:" + sh3f + "!" + fichier), multiPart)`, où la `.sh3f` est copiée en fichier temporaire si elle est modifiable (`readPluginFurnitureCatalog`). Même schéma pour les textures (`DefaultTexturesCatalog.getContent`, jamais multi-parties).
- **« Mes meubles » et textures importées gardées dans le catalogue** : copiées dans le dossier des préférences → `PreferencesURLContent`. Pour un `jar:`, c'est **le zip entier** qui est copié (`io/FileUserPreferences.putContent`).
- **Fichier `.sh3d` relu** : `HomeURLContent("jar:<copie temporaire du .sh3d>!/N[/…]")` (`io/HomeContentContext.lookupContent`).
- **Contenus de réparation** : si une entrée est endommagée, `HomeController` la remplace par `REPAIRED_IMAGE_CONTENT`, `REPAIRED_ICON_CONTENT` ou `REPAIRED_MODEL_CONTENT`, des `ResourceURLContent` internes.

## 2. Les classes de `Content` et leur traitement

| Classe | Package, visibilité | Unité d'octets à l'enregistrement (`DefaultHomeOutputStream.writeHome`) | Nom d'entrée dans le `.sh3d` (`HomeContentObjectsTracker.replaceObject`) | Embarquée en `INCLUDE_TEMPORARY_CONTENT` ? |
|---|---|---|---|---|
| `TemporaryURLContent`, non `jar:` | `tools`, public | le flux (`writeZipEntry`) | `N` | oui |
| `TemporaryURLContent`, `jar:` | idem | **toutes** les entrées du zip (`writeZipEntries`) | `N/<nom d'entrée complet>` | oui |
| `URLContent` / `PreferencesURLContent`, `jar:` | `tools` public / `io` privé | **toutes** les entrées du zip | `N/<nom d'entrée>` | **non** (URL brute dans `Home.xml`) |
| `URLContent` / `PreferencesURLContent`, autre | idem | le flux | `N` | non |
| `ResourceURLContent`, multi-parties, `jar:`, entrée dans un dossier | `tools`, public | entrées commençant par le dossier de l'entrée, **sous-dossiers compris** (`writeResourceZipEntries`) | `N/<nom de fichier>` | non |
| `ResourceURLContent`, autre | idem | le flux | `N` | non |
| `SimpleURLContent` (5.2) | `tools`, public | le flux, **même si `jar:`** | `N` | oui |
| `HomeURLContent`, entrée `N/…` | `io`, package-private | entrées commençant par le **premier** segment `N/` (`writeHomeZipEntries`) | `N'/<reste>` | oui |
| `HomeURLContent`, entrée `N` | idem | le flux | `N'` | oui |

Remarques tirées du même code :
- La condition d'inclusion est : `TemporaryURLContent || HomeURLContent || SimpleURLContent || (INCLUDE_ALL_CONTENT && Content)`. En mode `INCLUDE_ALL_CONTENT`, même une implémentation de `Content` étrangère à SH3D est embarquée, comme un seul flux.
- Un contenu non embarqué est écrit dans `Home.xml` par `HomeXMLExporter.getExportedContentName` sous la forme de son URL brute : `jar:` + `getFile()`, ou `toString()`. Dans l'entrée `Home`, il est sérialisé tel quel.
- **Déduplication** : avant d'attribuer un nouvel index, `replaceObject` cherche un contenu déjà vu dont `ContentDigestManager.equals` est vrai. Si c'est le cas, il réutilise le même nom d'entrée. Deux `Content` aux octets identiques ne sont donc écrits qu'une fois.
- Dans l'entrée `Home` sérialisée, chaque contenu embarqué est remplacé par `new URLContent("jar:file:temp!/" + nom)` (`HomeObjectOutputStream.replaceObject`). À la lecture, `HomeObjectInputStream.resolveObject` reconnaît ce préfixe et appelle `HomeContentContext.lookupContent(nom)`.
- `HomeXMLHandler.parseContent` essaie d'abord `new URL(valeur)`, qui donne un `URLContent` pour une URL absolue. Sinon il appelle `lookupContent`. Sans contexte, il cherche une ressource de catalogue de même `catalogId`.

## 3. Lire les octets d'un contenu (plugin)

`Content` n'offre que `openStream()`. Les autres informations viennent de `URLContent` (`tools`, garanti) : `getURL()`, `isJAREntry()`, `getJAREntryURL()`, `getJAREntryName()`, `getSize()`. `ResourceURLContent.isMultiPartResource()` complète.

Algorithme qui reproduit l'unité d'octets de SH3D (déduit des règles du §2, sans recourir à `io`) :

```
if !(c instanceof URLContent) || !u.isJAREntry() || c instanceof SimpleURLContent
    → un seul flux : c.openStream()
zip = u.getJAREntryURL()          // file:… en pratique
e   = URLDecoder.decode(u.getJAREntryName(), "UTF-8")   // getJAREntryName ne décode pas (javadoc)
if c instanceof ResourceURLContent
    if r.isMultiPartResource() && e.contains("/") → entrées qui commencent par e[0..lastIndexOf('/')+1]
    else → un seul flux
else if c.getClass().getName().equals("com.eteks.sweethome3d.io.HomeURLContent")
    if e.indexOf('/') > 0 → entrées qui commencent par e[0..indexOf('/')+1]
    else → un seul flux
else → toutes les entrées du zip
```

Détails utiles :
- **Lister et lire les entrées** : ouvrir `new ZipFile(new File(zip.toURI()))`, comme le fait SH3D (`ContentDigestManager.getZipURLEntries`, plus rapide que `ZipInputStream`), avec un repli sur `ZipInputStream(zip.openStream())` pour les URL non `file:`. Les URL `jar:` construites par SH3D encodent les noms d'entrée avec `URLEncoder.encode(...).replace("+", "%20")`, `/` compris. Il faut donc comparer avec les noms **décodés** du zip.
- **Fichier sous-jacent selon la classe** :
  - `HomeURLContent` : la **copie temporaire** du `.sh3d` (`open*.sweethome3d`), pas le fichier de l'utilisateur. `HomeFileRecorder.readHome` passe en effet un `FileInputStream`, et `DefaultHomeInputStream.readHome` recopie le flux dans `OperatingSystem.createTemporaryFile("open", ".sweethome3d")`.
  - `TemporaryURLContent` : un fichier `import*.zip`, `temp*.ext` ou `icon*.png` du dossier temporaire.
  - `ResourceURLContent` du catalogue : `Furniture.jar` ou `Textures.jar` de l'installation (`build.xml`, cibles `furniture` et `textures`, déplacés dans `lib/` ou `Contents/app`).
- `URLContent.openStream` désactive les caches de `JarURLConnection` quand le zip est inscriptible, pour pouvoir fermer et supprimer le fichier, notamment sous Windows (commentaire dans `URLContent.openStream`).
- **Taille avant transfert** :
  - `URLContent.getSize()` renvoie, pour une entrée `jar:`, **la taille décompressée de tout le zip**. Pour un `HomeURLContent`, c'est donc la taille de **tout le `.sh3d`**.
  - `ContentDigestManager.getContentSize(Content)` (public, `io`) applique les règles de dossier.
  - Pour un modèle de meuble, `HomePieceOfFurniture.getModelSize()` (5.5, API `model`) donne directement la taille décompressée des fichiers du modèle. Elle est renseignée à la lecture (`DefaultHomeInputStream.checkModelSizes`) et à l'import.
- **Thread** : un contenu est immuable, donc ses octets peuvent être lus hors de l'EDT (déduit). SH3D le fait lui-même : l'enregistrement écrit un clone dans un thread (`HomeController`, « Clone home to save it safely in a threaded task »).

## 4. Identifier : le digest SHA-1 de `ContentDigestManager`

Source : `io/ContentDigestManager.java`.

- `getContentDigest(Content)` est `public synchronized`. L'instance est un singleton (`getInstance()`). Les résultats sont mis en cache dans une `WeakHashMap<Content, byte[]>`, dont la clé utilise `URLContent.equals`, c'est-à-dire l'égalité d'URL.
- **Calcul** : `MessageDigest("SHA-1")` est alimenté par les octets de chaque entrée retenue, à la suite, sans nom ni séparateur (`updateMessageDigest`). L'ordre est celui des entrées **triées par nom** (`Collections.sort(zipUrlEntries)` dans `getZipURLEntries`, `ZipEntryData.compareTo` sur le nom).
  - `ResourceURLContent` multi-parties dans un jar : entrées du dossier, sous-dossiers compris, sauf le dossier lui-même, filtrées par `isSignificant` (`getResourceContentDigest`).
  - `HomeURLContent` dont l'entrée contient un `/` : entrées de `N/`, filtrées par `isSignificant` (`getHomeContentDigest`).
  - Autre `URLContent` `jar:` qui n'est pas une `SimpleURLContent` : **toutes** les entrées significatives du zip (`getZipContentDigest`).
  - Sinon : le flux (`computeContentDigest`).
  - `isSignificant` exclut seulement `LICENSE.TXT`, à la racine ou en fin de chemin, sans tenir compte de la casse.
- **Invariance** (déduit) :
  - Pour chaque règle, les entrées retenues lors de l'enregistrement deviennent exactement les entrées `N/…` relues. Leur ordre de tri est conservé, car tous les noms reçoivent le même préfixe `N/`, et leurs octets sont identiques.
  - Une `SimpleURLContent` ou un contenu simple devient une entrée `N` unique, avec les mêmes octets.
  - Le digest ne dépend ni de l'URL, ni du chemin d'installation, ni des noms d'entrée. Il est donc **identique sur toutes les machines** pour les mêmes octets.
- **Usages internes** :
  - déduplication à l'enregistrement (§2) ;
  - entrée `ContentDigests` : `Name: N…` / `SHA-1-Digest: <Base64>`, écrite par `writeHome` et relue par `HomeContentContext.readContentDigests`. Elle sert à détecter une entrée endommagée, à la remplacer par un contenu du catalogue de même digest (`findUserPreferencesContent`), et à la partager avec le catalogue quand `preferPreferencesContent` vaut `true` ;
  - `setContentDigest` permet de pré-renseigner un digest. Le catalogue le fait si la clé `iconDigest#N` / `modelDigest#N` / `planIconDigest#N` existe, ce qui n'est **le cas pour aucune entrée** des `.properties` par défaut (0 occurrence de `Digest#`). Un plugin pourrait l'appeler sur un contenu reçu pour éviter de relire les octets (déduit). Il ferait alors confiance à l'émetteur.
- **Pièges** :
  - une `IOException` pendant le calcul met en cache `INVALID_CONTENT_DIGEST` (un tableau vide). `equals` renvoie alors `false` ;
  - la méthode est `synchronized` sur le singleton, si bien que le calcul d'un gros digest bloque tous les autres appels, y compris ceux d'un enregistrement de SH3D (déduit) ;
  - `getZipURLEntries` est package-private.
- **Qualité de l'identifiant** (déduit) : SHA-1 sur une concaténation sans délimiteurs. Un découpage différent des mêmes octets en entrées donne le même digest. C'est sans conséquence pour reconnaître des contenus, mais ce n'est pas une empreinte de sécurité.
- **Accès sans `io`** : l'algorithme ci-dessus se recode avec `tools` + `java.security.MessageDigest` + `java.util.zip`, à condition de reconnaître `HomeURLContent` par son nom de classe (déduit).

## 5. Transmettre et recréer un contenu équivalent

### 5.1 Recette `TemporaryURLContent` (API garantie)

Déduit du code de l'assistant d'import et du §2 :
- **Contenu simple** (image, icône, OBJ sans dépendance) : écrire les octets dans `OperatingSystem.createTemporaryFile("x", ext)` (`tools`, public), en **conservant l'extension**, comme `TemporaryURLContent.copyToTemporaryURLContent`. Puis `new TemporaryURLContent(file.toURI().toURL())`.
- **Contenu multi-parties** : écrire un zip temporaire qui ne contient **que** les entrées de l'unité, avec des noms relatifs (préfixe `N/` ou dossier de ressource retiré). Puis `new TemporaryURLContent(new URL("jar:" + zip.toURI().toURL() + "!/" + URLEncoder.encode(primaire, "UTF-8").replace("+", "%20").replace("%2F", "/")))`. L'encodage est celui de `ImportedFurnitureWizardStepsPanel` (ligne ~1301).
  - *Primaire* : l'entrée pointée par l'URL d'origine, privée du même préfixe. Elle doit être transmise avec les octets, car c'est elle que `ModelManager` charge. Le MTL et les textures sont résolus relativement à elle.
  - Pour une source « tout le zip » (`TemporaryURLContent` ou `PreferencesURLContent` `jar:`), envoyer le zip entier. Il peut contenir des fichiers sans rapport avec le modèle (§1).
- **Rendu** : `ModelManager.loadModel` accepte n'importe quelle `URLContent`, et copie en fichier temporaire tout autre `Content`. Les caches de rendu (`ModelManager.loadedModelNodes`, `TextureManager.contentTextures`, `IconManager.icons`) sont des `WeakHashMap<Content, …>`. Réutiliser **la même instance** pour un même digest évite des chargements et des fichiers en double (déduit).
- **Enregistrement** : une `TemporaryURLContent` est embarquée dans les deux modes. Le zip est recopié entier sous `N/…`. À la relecture, on obtient un `HomeURLContent` de même digest (§4).
- **Ne pas fabriquer d'implémentation maison de `Content`** (par exemple en mémoire) (déduit) :
  - elle ne serait embarquée qu'en `INCLUDE_ALL_CONTENT` ;
  - elle serait toujours un flux unique, donc impossible pour un modèle multi-parties ;
  - `ModelManager` la recopierait de toute façon sur disque.

### 5.2 Contenus du catalogue par défaut : ne pas transférer les octets

Déduit :
- `HomePieceOfFurniture.getCatalogId()` et `HomeTexture.getCatalogId()` (API `model`) donnent l'id du catalogue, par exemple `eTeks#bed140x190` (`id#1` de `io/DefaultFurnitureCatalog.properties`). Le catalogue par défaut compte 178 entrées `model#` et 26 entrées `image#` de textures.
- Côté récepteur, il faut parcourir `getUserPreferences().getFurnitureCatalog()` / `getTexturesCatalog()`, trouver l'élément de même id, puis comparer le digest de son `getModel()` / `getIcon()` / `getPlanIcon()` / `getImage()` au digest reçu.
- S'ils sont égaux, on réutilise ce `ResourceURLContent` local. Il sera embarqué normalement à l'enregistrement, puisque l'application est en `INCLUDE_ALL_CONTENT`.
- Sinon, on demande les octets : catalogue modifié, bibliothèques `.sh3f` différentes, contenu modifié par l'utilisateur.
- Ne vérifier que l'élément trouvé par id évite de calculer les digests de tout le catalogue. Les ressources de `io/resources` pèsent 110 Mo dans les sources.

### 5.3 Variante : emballer un contenu avec le format `.sh3d` (`io`, non garanti)

Déduit du code, non testé :
1. Créer `new Home()` avec un `Label` qui porte `setProperty("c", content)` (propriétés `Content`, 7.2).
2. L'écrire avec `new DefaultHomeOutputStream(out, 0, ContentRecording.INCLUDE_ALL_CONTENT, true, null)`. Le flux obtenu contient l'entrée `Home`, les entrées `ContentDigests` et `0[/…]` : l'unité exacte que SH3D aurait écrite, avec son digest.
3. Le relire avec `new DefaultHomeInputStream(in, ContentRecording.INCLUDE_ALL_CONTENT, null, null, false).readHome()`. On récupère `label.getContentProperty("c")`, qui est un **`HomeURLContent`**, comme pour un fichier ouvert.

Avantages : aucune règle à recoder, et l'intégrité est vérifiée par `ContentDigests` à la lecture (`HomeContentContext.lookupContent` → `DamagedHomeIOException` ou `setRepaired`).

Inconvénients :
- dépend de `io` ;
- produit un fichier temporaire `open*.sweethome3d` par contenu reçu ;
- lit le flux jusqu'à EOF (§7).

### 5.4 Brancher le contenu dans le modèle

Seuls les meubles ont des setters. Les objets « valeur » sont immuables (`sh3d-plugin-api.md` §3) :
- **Meubles** : `HomePieceOfFurniture.setModel`, `setIcon` et `setPlanIcon` (6.5, émettent MODEL, ICON et PLAN_ICON).
- **`HomeTexture`** : il faut la reconstruire. `new HomeTexture(TextureImage, xOffset, yOffset, angle, scale, fittingArea, leftToRightOriented)` ne recopie le `catalogId` que si l'argument est une `HomeTexture` ou une `CatalogTexture`. Pour changer l'image en gardant l'id, il faut passer par `new CatalogTexture(id, name, image, width, height, creator)` (`model/HomeTexture.java`, constructeur l. 114).
- **`BackgroundImage`** et **`HomeMaterial`** : à reconstruire de la même façon.

## 6. Enregistrement du `.sh3d` chez l'hôte et chez l'invité

- **Recorder de l'application** : `SweetHome3D.getHomeRecorder()` renvoie `new HomeFileRecorder(0, false, prefs, false, true, true)` :
  - compression 0 ;
  - `includeOnlyTemporaryContent = false`, donc `INCLUDE_ALL_CONTENT` ;
  - `preferences` sert à réparer les contenus endommagés ;
  - `preferPreferencesContent = false` ;
  - `preferXmlEntry = true`, donc les entrées `Home` + `Home.xml` sont écrites et `Home.xml` est relu en priorité ;
  - `acceptUrl = true`.

  « Enregistrer et compresser » utilise la même configuration au niveau 9 (`getHomeRecorder(Type.COMPRESSED)`). L'auto-sauvegarde utilise aussi `application.getHomeRecorder()` (`io/AutoRecoveryManager`, l. 264).
- **`HomeFileRecorder.writeHome(home, name)`** :
  1. écrit dans `save*.sweethome3d` (fichier temporaire) avec `DefaultHomeOutputStream` ;
  2. vérifie l'espace disque ;
  3. recopie le résultat **par-dessus** le fichier cible, pour conserver ses droits ;
  4. relit le préfixe pour vérifier le fichier (`isPrefixCorrect`).
- **Pas de rebranchement après l'enregistrement** : `HomeController` enregistre un `home.clone()`, et les `Content` du home vivant ne sont pas remplacés. Après un enregistrement, l'hôte garde ses `TemporaryURLContent` et ses `HomeURLContent`, qui pointent vers les fichiers temporaires, et les ré-embarque à chaque enregistrement. Ces fichiers restent donc lisibles pendant toute la session (déduit).
- **Conséquences pour la session** (déduit) :
  - Chez **l'hôte** : un contenu reçu sous forme de `TemporaryURLContent` est écrit dans son vrai `.sh3d` à son prochain enregistrement, quel que soit le mode.
  - Chez **l'invité** : sa copie locale est enregistrée par le même recorder. Elle embarque tout, y compris les `ResourceURLContent` du catalogue, et elle est donc autonome.
  - Un contenu de catalogue (`ResourceURLContent`) n'est jamais « seulement référencé » par l'application. Il ne le serait qu'avec un recorder configuré en `INCLUDE_TEMPORARY_CONTENT`, ce que l'application ne fait jamais.
- **Cas `jar:` multi-parties** :
  - un zip importé est recopié **en entier** sous `N/<nom>` ;
  - un modèle multi-parties du catalogue est réduit à son dossier, sous `N/<fichier>` ;
  - un `HomeURLContent` `N/…` est recopié avec son dossier ;
  - une `SimpleURLContent` (texture extraite d'un modèle) est écrite seule sous `N`.

## 7. Une maison entière vers ou depuis un flux

- **Écrire** : `new DefaultHomeOutputStream(out, niveau, ContentRecording.INCLUDE_ALL_CONTENT, true, new HomeXMLExporter()).writeHome(clone)`.
  - Toutes ces classes sont publiques dans `io`. `HomeXMLExporter` a un constructeur public implicite.
  - `writeHome` ouvre un `ZipOutputStream` sur `out`, termine par `zipOut.finish()` et **ne ferme pas** `out`.
  - Le `clone` se fait avec `home.clone()` sur l'EDT, puis l'écriture dans un autre thread, comme dans `HomeController` (déduit pour un plugin).
  - La lecture des contenus passe par des tampons de 8 Ko. Aucun contenu n'est chargé entièrement en mémoire.
- **Lire** : `new DefaultHomeInputStream(in, ContentRecording.INCLUDE_ALL_CONTENT, new HomeXMLHandler(prefs), prefs, false).readHome()`.
  - Si le flux commence par `PK`, il est **recopié en entier** dans `open*.sweethome3d` (`CopiedInputStream`). La validité est vérifiée en lisant chaque entrée, et si nécessaire un fichier réduit aux entrées valides est créé (`part*.sh3d`).
  - Le home est ensuite lu depuis `Home.xml`, ou depuis `Home` si aucun handler n'est fourni. Ses contenus deviennent des `HomeURLContent` vers cette copie.
  - **EOF obligatoire** : `isZipFileValidUsingInputStream` ferme le `ZipInputStream`. Cette fermeture appelle `CopiedInputStream.close()`, qui « Copy remaining bytes » jusqu'à `-1`, puis ferme le flux sous-jacent. Sur un socket, il faut donc passer un flux borné à la taille annoncée, qui ne ferme pas le socket (déduit).
  - Le constructeur `DefaultHomeInputStream(File, …)` lit le fichier **sans copie**. Les `HomeURLContent` pointeraient alors vers ce fichier, ce qui casserait les contenus s'il était écrasé ou supprimé. L'application ne l'utilise pas (déduit).
- **`HomeRecorder` / `HomeFileRecorder`** :
  - `HomeRecorder` (`model`, garanti) ne travaille qu'avec des noms (`writeHome(Home, String)`, `readHome(String)`, `exists`) ;
  - `HomeFileRecorder.writeHome` écrit forcément un `File` ;
  - `readHome` accepte une URL si `acceptUrl` vaut `true`, le constructeur à 6 arguments n'existant pas en 5.3 ;
  - un plugin ne peut pas obtenir le recorder de l'application par l'API : `Plugin` n'a pas de `getApplication`, `HomeController.application` est privé et sans getter (recherche de `getApplication` dans `plugin`, `viewcontroller` et `model`). Il peut seulement instancier son propre `HomeFileRecorder` (`io`).
- **Piste pour l'arrivée d'un invité** (tickets 07/09, déduit, non testé) :
  - `HomeController.open(String)` (`viewcontroller`, garanti) lit avec `application.getHomeRecorder()`, qui a `acceptUrl = true`, puis ouvre une **nouvelle fenêtre** ;
  - un invité pourrait donc ouvrir un `.sh3d` reçu et écrit dans un fichier, ou même une URL `http://hôte/...` ;
  - mais `home.getName()` vaut alors ce nom, et un simple « Enregistrer » écrirait `new File(nom)`. Pour une URL, ce chemin est absurde.

## 8. API garantie ou non, et stabilité

- Le guide développeur autorise seulement `plugin`, `model`, `tools` et `viewcontroller` : « Don't rely on their API [swing, j3d, io, …], as it may still change in the future with no guarantee of upward compatibility » ([Plugin developer guide](https://www.sweethome3d.com/pluginDeveloperGuide.jsp)).
- **Garanti** :
  - `Content`, `HomeRecorder`, `HomeApplication`, `Home.clone` (`model`) ;
  - `URLContent`, `TemporaryURLContent` (`copyToTemporaryURLContent`), `ResourceURLContent`, `SimpleURLContent`, `OperatingSystem.createTemporaryFile` (`tools`) ;
  - `HomeController.open(String)` (`viewcontroller`).
- **Non garanti (`io`)** : `ContentDigestManager`, `DefaultHomeOutputStream`, `DefaultHomeInputStream`, `ContentRecording`, `HomeFileRecorder`, `HomeXMLExporter`, `HomeXMLHandler`. `HomeURLContent`, `HomeContentContext` et `PreferencesURLContent` ne sont même pas accessibles.
- **Diff mesuré** (lignes de code hors commentaires, fichiers extraits des archives officielles) :

| Fichier | 6.4 → 7.6.1 | 5.3 → 7.6.1 (signatures publiques) |
|---|---|---|
| `DefaultHomeOutputStream` | identique | identiques |
| `DefaultHomeInputStream` | +6 lignes (rattrapage d'`IllegalArgumentException("MALFORMED")`) | ajout de `isPrefixCorrect()` et de `protected resolveObjectInputStreamObject` |
| `HomeFileRecorder` | identique | ajout du constructeur à 6 arguments (`acceptUrl`) |
| `ContentDigestManager` | `isSignificant` ajouté au cas « ressource hors jar » (développement) | ajout de `getContentSize` |
| `ContentRecording`, `HomeURLContent`, `HomeContentContext`, `HomeRecorder`, `TemporaryURLContent` | identiques | identiques |
| `URLContent`, `SimpleURLContent` | identiques | ajout de `getSize()` |
| `ResourceURLContent` | identique | identique (espaces seulement) |

  La sémantique du digest (règles de dossier, `isSignificant`, exclusion de `SimpleURLContent`) et le traitement par type à l'enregistrement sont déjà présents en 5.3 (archive 5.3 : `io/ContentDigestManager.java` l. 125-249, `io/DefaultHomeOutputStream.java` l. 209-395). Les en-têtes de copyright datent `DefaultHomeOutputStream` et `DefaultHomeInputStream` de 2008, `ContentRecording` de 2012 et `ContentDigestManager` de 2014. L'entrée `ContentDigests` date de 4.4 (commentaire de `HomeContentContext.readContentDigests`).
- Inféré : malgré l'absence de garantie, ces classes `io` sont de fait stables depuis au moins 5.3. Le risque principal est qu'un changement de format futur modifie leur comportement, plus que leurs signatures.

## 9. Taille, mémoire, fichiers temporaires

- **Ordres de grandeur** :
  - les ressources du catalogue par défaut font 110 Mo (`src/com/eteks/sweethome3d/io/resources`) ;
  - 38 fichiers dépassent 1 Mo, le plus gros fait 5,6 Mo (`simple-door-4.obj`) ;
  - un import depuis un zip embarque le zip entier de l'utilisateur ;
  - l'application enregistre sans compression (niveau 0) ;
  - inféré : un modèle importé peut peser des dizaines de Mo, et un `.sh3d` des centaines.
- **Mémoire** : tout le code SH3D concerné lit et écrit en flux avec des tampons de 8 Ko : `writeZipEntry`, `updateMessageDigest`, `copyToTemporaryURLContent`, `CopiedInputStream`. Rien n'est chargé entièrement en mémoire. Inféré : le plugin doit faire de même (transfert par blocs), et éviter les `byte[]` de la taille d'un contenu (Java 8, heap par défaut de SH3D inconnu).
- **Coût CPU et disque** :
  - un enregistrement calcule le digest de chaque contenu (déduplication + `ContentDigests`), puis recopie ses octets. Un contenu est donc lu au moins deux fois, le digest restant en cache tant que l'instance vit ;
  - la relecture d'une maison depuis un flux écrit une copie complète sur disque, puis relit tout pour valider le zip.
- **Fichiers temporaires** (`tools/OperatingSystem`) :
  - `createTemporaryFile` crée le fichier dans `<dossier d'application>/work/7400-<UUID de session>/` (sous-dossier `temporarySubFolder`, surchargeable par la propriété `com.eteks.sweethome3d.tools.temporarySubFolder`) et l'appelle avec `deleteOnExit()` ;
  - un timer met à jour la date de modification du dossier de session chaque minute ;
  - au lancement suivant, les dossiers `7400-*` âgés de plus de 7 jours sont supprimés au bout de 10 minutes ;
  - `deleteTemporaryFiles()` vide le dossier de session.
- **Nettoyage côté plugin** (déduit) :
  - utiliser `OperatingSystem.createTemporaryFile` pour bénéficier de ce nettoyage ;
  - ne **pas** supprimer un fichier temporaire tant qu'un `Content` peut encore le référencer : modèle, pile d'undo/redo, presse-papiers, caches `WeakHashMap` de rendu ;
  - dédupliquer par digest côté récepteur, pour qu'un même asset reçu plusieurs fois ne crée qu'un seul fichier et une seule instance ;
  - écrire les entrées reçues dans un zip plutôt que de les extraire sur disque évite les chemins `../` hostiles (zip slip). Il faut quand même borner les tailles annoncées.

---

## Inconnues

- **Aucun des chemins « déduits » n'a été exécuté** : recréation par `TemporaryURLContent`, égalité des digests après transfert, emballage via un mini-home, `HomeController.open` sur une URL. Le premier prototype devrait vérifier `getContentDigest(original) == getContentDigest(recréé)` sur un modèle importé depuis un zip, un modèle multi-parties du catalogue, une texture `SimpleURLContent` et un contenu relu (`HomeURLContent`).
- **Entrées de dossier dans les zips** (noms finissant par `/`) : elles sont listées par `getZipURLEntries` et recopiées par `writeZipEntries`. Je n'ai pas vérifié ce que renvoie `openStream` sur une telle entrée `jar:`. Elles ne changent pas le digest si elles sont vides (inféré).
- **Catalogue de l'invité** : il peut différer de celui de l'hôte (bibliothèques `.sh3f` ajoutées, meubles supprimés du catalogue par l'utilisateur, « Mes meubles »). Je n'ai pas vérifié si la suppression d'un meuble du catalogue par défaut le retire de `getFurnitureCatalog()`. Il faut donc toujours prévoir le repli sur le transfert des octets.
- **`catalogId` des textures issues d'un modèle** : `null`, puisque `CatalogTexture(null, …)` est utilisé dans `ModelManager.getMaterials`. Ces contenus passent donc toujours par le digest et les octets.
- **Taille du heap et limites disque** : la mémoire maximale de la JVM selon les installeurs n'a pas été vérifiée. Le comportement du sandbox Mac App Store vis-à-vis du dossier temporaire `work` n'a pas été vérifié non plus (`sh3d-plugin-api.md` signale que les écritures sont restreintes au conteneur).
- **`HomeController.open(String)` avec une URL** : la lecture semble possible, mais le comportement de « Enregistrer » sur un home nommé par une URL n'a pas été testé. Probablement une erreur, ou un fichier au chemin étrange (inféré).
- **Version 5.3 et antérieures** : seules 5.3, 6.4 et 7.6.1 ont été comparées. Les versions intermédiaires sont supposées suivre la même trajectoire additive.
