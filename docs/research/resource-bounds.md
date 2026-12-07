# Bornes de ressources des contenus reçus

Recherche du 2026-12-05 pour le ticket `14-bornes-ressources`. Menace : un participant authentifié envoie un contenu qui épuise la mémoire, le disque ou le temps du récepteur sans rien exécuter : zip à fort taux de compression, très grand nombre d'entrées, image aux dimensions énormes dans un petit fichier, OBJ de centaines de Mo, maison entière à l'arrivée.

Sources :
- archive officielle `SweetHome3D-7.6.1-src.zip` (SourceForge, SHA-256 `b82de760…beee6`). Chemins relatifs à `src/com/eteks/sweethome3d/` sauf mention contraire, numéros de ligne de 7.6.1. Réglages de tas : `build.xml`, `install/` ;
- Java 3D : `TextureLoader` de `j3dutils`, dépôt `hharrison/java3d-utils`, branche `master` (1.6.2), `src/com/sun/j3d/utils/image/TextureLoader.java`. SH3D embarque `lib/java3d-1.6/j3dutils.jar` 1.6.2a (manifeste) ;
- JDK : `src.zip` d'OpenJDK 21.0.1 (`java.desktop/com/sun/imageio/plugins/{png,jpeg,wbmp}/…`, `java.desktop/javax/imageio/ImageIO.java`, `java.base/java/util/zip/ZipInputStream.java`) ;
- corpus réels, téléchargés le 2026-12-05 : les 1 330 zips de modèles listés sur [sweethome3d.com/freeModels.jsp](https://www.sweethome3d.com/freeModels.jsp) (128 Mo ; 26 zips `reallusion/` sont servis tronqués à 256 Kio et ont été écartés, reste 1 304), et les 11 maisons `.sh3d` de [la galerie](https://www.sweethome3d.com/gallery.jsp) (5,9 à 74,9 Mo).

Complète `sh3d-contents.md` (§5 : recréation par `TemporaryURLContent` ; §9 : « borner les tailles annoncées »), `xml-hardening.md` et `absolute-urls-in-models.md` (zip toujours reconstruit par le récepteur, passe de contrôle par entrée), sans les répéter.

Étiquettes : **mesuré** = exécuté ici ; **lu** = lu dans la source citée ; **inféré** = conclusion tirée de la lecture, non exécutée. Environnement des mesures : macOS arm64. Corpus, en-têtes d'image et zips : OpenJDK 21.0.1, JDK seul. Chargeurs : Corretto 17.0.9, avec `OBJLoader`, `DAELoader`, `TextureManager` et `ModelManager` de SH3D 7.6.1 **compilés depuis les sources** (`--release 8`), les jars Java 3D 1.6.2a et les natifs JOGL `lib/java3d-1.6/macosx` de l'archive. **Java 8 n'a pas été exécuté** (le JDK 8 local est x86_64 et la machine n'a pas Rosetta). Les durées valent pour cette machine.

## Résumé

1. **SH3D ne borne rien à la réception** (lu). Chargeurs, `TextureManager`, `IconManager`, `PlanComponent` et `DefaultHomeInputStream` lisent et décodent sans limite de taille, d'entrées ni de dimensions. Seuls les **assistants d'import** lisent les dimensions dans l'en-tête et *proposent* de réduire une image : texture au-delà de 640² px, image de fond au-delà de 10 Mpx. L'utilisateur peut garder l'original. Aucun gestionnaire d'exceptions non rattrapées n'est installé.
2. **Une image énorme tient dans un petit fichier, et l'en-tête suffit à la mesurer** (mesuré). Un PNG de 216 Ko se décode en 8192² px, un de 819 Ko en 16384² px (805 Mo en RVB). La lecture d'en-tête par `ImageReader` (même choix de lecteur qu'`ImageIO.read`) coûte 0,3 ms, quelle que soit la taille annoncée, y compris 65000² en JPEG. Au-delà d'environ 2³¹ octets de pixels, le JDK échoue vite, en 50 ms : `IllegalArgumentException: Invalid scanline stride` sous 17, que `ImageIO.read` enveloppe en `IIOException` sous 21. Entre « trop pour le tas » et 2³¹, il va à l'`OutOfMemoryError`.
3. **Le coût d'une texture dépend du redimensionnement en puissance de 2 de Java 3D** (lu, mesuré). `TextureLoader` arrondit chaque côté à la puissance de 2 la plus proche et recopie l'image. 4096² et 4500² se chargent avec un tas de 304 Mio. 6144² (porté à 8192²) passe avec 640 Mio mais pas avec 400. 8000² échoue avec 640 Mio, 10000² et 12000² passent avec 1 Gio. 14000² (porté à 16384²) échoue même avec 2 Go.
4. **Le tas d'un chargeur n'est pas proportionnel aux octets** (mesuré). Tas minimal pour charger : un OBJ réel de 48,6 Mo (galerie) entre 128 et 192 Mio, soit environ 4 fois sa taille ; un Collada réel de 11,8 Mo moins de 64 Mio (moins de 5,4 fois) ; un arbre OBJ de 8,8 Mo entre 128 et 192 Mio (15 à 22 fois). Sur ce dernier modèle, multiplié : 35 Mo passent avec 640 Mio, 44 Mo non ; 62 Mo passent avec 1 Gio, 70 Mo non ; 123 Mo passent avec 2 Go, 141 Mo non. Durée : 35 à 160 ms/Mo.
5. **Un `OutOfMemoryError` dans un chargeur n'arrête pas SH3D, mais bloque le contenu** (mesuré). Le fil du chargeur meurt avec une trace sur la sortie d'erreur. L'observateur n'est jamais rappelé, ni `modelUpdated` ni `modelError`. L'EDT continue et le modèle suivant se charge. L'entrée reste dans `loadingModelObservers` : toute nouvelle demande du même contenu attend indéfiniment (lu, `ModelManager.java:773-777`).
6. **Les contenus légitimes sont petits, avec de rares exceptions** (mesuré). Catalogue par défaut : contenu max 5,6 Mo, 7 entrées, images ≤ 1500 px de côté (0,93 Mpx). 1 304 zips du site : max 8,9 Mo, 16 entrées, 1,05 Mpx. Galerie : maison max 183 Mo décompressés, 358 contenus, contenu max 48,8 Mo (OBJ de 48,6 Mo), 18 entrées, image max 10177×4951 (50,4 Mpx), noms ≤ 87 octets. Taux de compression légitime ≤ 12,4 par entrée.
7. **Le zip n'est plus un vecteur si le fil transporte des octets décompressés** (inféré du ticket 12, mesuré pour le coût). Le récepteur reconstruit toujours le zip à partir des entrées reçues. Il compte donc les octets réels au fil de l'eau, et le taux de compression n'existe pas. Si un zip d'un pair devait un jour être décompressé (maison envoyée en `.sh3d` à l'arrivée), on arrête la décompression à la borne : 64 Mio extraits d'une bombe de 1 Mo (taux 1029) en 130 ms. Aucune borne de taux n'est nécessaire.
8. **Bornes retenues** (§4) : 64 Mio et 256 entrées par contenu, noms ≤ 1 024 octets, 2²⁶ px (67 Mpx) par image, et par session 1 Gio et 4 096 contenus reçus. Elles laissent passer tout le catalogue, les 1 304 zips et les 11 maisons de la galerie. Elles sont fixes, donc identiques chez tous et vérifiables par l'émetteur. Aucune borne de temps : les chargeurs ne sont pas interruptibles, et le temps découle des tailles.
9. **Limite assumée** : avec ces bornes, un contenu hostile ou extrême peut encore provoquer un `OutOfMemoryError` transitoire chez un récepteur à petit tas. C'est le cas d'un OBJ très dense de 40 à 64 Mio sur un tas de 640 Mio ou 1 Gio, ou d'une image de 40 à 67 Mpx sur un tas de 640 Mio. Avec 2 Go, les deux passent (mesuré). Pour l'empêcher sans refuser l'OBJ de 48,6 Mo de la galerie, il faudrait compter la géométrie (§5.2), pas les octets.

**Recommandation** : contrôler aux trois points du §4.2 : annonce, réception, passe par entrée avant la `TemporaryURLContent`, cette dernière partagée avec les tickets 11 et 12. Environ 50 lignes plus une table de tests. Coût à la réception : environ 0,2 s pour un contenu de 64 Mio, 0,3 ms par image.

---

## 1. Ce que fait SH3D

### 1.1 Décodage des images : aucune borne

Tous ces sites appellent `ImageIO.read` sur le contenu entier, sans lire les dimensions avant (lu) :

| Site | Contenu | Exceptions rattrapées | Effet d'une image trop grande |
|---|---|---|---|
| `j3d/TextureManager.java:243-298` (`loadTexture`), fil `texturesLoader` (pool de taille = nombre de processeurs) | textures des murs, sols, meubles… | `IOException` → `errorTexture` ; `RuntimeException` relancée sauf `ImageException` de Java 3D (l. 286-296) | `OutOfMemoryError`, ou `IllegalArgumentException` (> 2³¹ o) sous 17 : la tâche meurt et les observateurs ne sont jamais notifiés (inféré, même structure que §1.3). Sous 21, l'`IllegalArgumentException` arrive enveloppée en `IIOException` (§2.1) : `errorTexture` |
| `j3d/OBJLoader.java:1821-1846`, `j3d/DAELoader.java:663-690`, `j3d/Max3DSLoader.java:1363-1369` | textures référencées par le modèle (`map_Kd`, `init_from`, `MATERIAL_MAPNAME`) | `IOException` ignorée ; `RuntimeException` relancée sauf `ImageException` | sous 17, `IllegalArgumentException` remonte jusqu'à `ModelManager`, qui la prend pour un échec de chargeur et passe au suivant (l. 1003-1018) : le modèle échoue sur les quatre chargeurs. Sous 21, la texture est ignorée. `OutOfMemoryError` : §1.3 |
| `swing/IconManager.java:203-226` (`createIcon`) | icônes de meubles | `IOException` → icône d'erreur | décodage complet, puis mise à l'échelle |
| `swing/PlanComponent.java:2618-2643` (`readBackgroundImage`), fil `backgroundImageLoader` | image de fond du plan (`Home`, `Level`) | `IOException` → image 1×1 | décodage complet plus une copie ARGB sous macOS. Le cache reste `null` après un échec, si bien que chaque repeinte relance une tâche (l. 2557-2567, inféré). En mode impression ou export, la lecture a lieu dans le fil appelant (l. 2580-2582) |
| `j3d/Ground3D.java` | texture du sol | — | même schéma (non détaillé) |

Seuls les assistants d'import mesurent d'abord. Tous deux appellent `SwingTools.getImageSizeInPixels` (`swing/SwingTools.java:1076-1095`), qui fait `ImageIO.getImageReaders(stream)` puis `getWidth`/`getHeight` sur l'index minimal : c'est la technique retenue au §4.3.
- `swing/ImportedTextureWizardStepsPanel.java:96-98, 646-650` : au-delà de 640×640 px, l'assistant **propose** de ramener l'image à 512 px de côté. Les choix sont « réduire », « garder » (par défaut) et « annuler ».
- `swing/BackgroundImageWizardStepsPanel.java:98-99, 511-514` : au-delà de 10 Mpx, il propose 8 Mpx, avec les mêmes choix.

Une maison peut donc contenir légitimement des images plus grandes : la galerie en a une de 50,4 Mpx (§3).

### 1.2 Java 3D : copie en puissance de 2

`TextureManager` et les trois chargeurs font `new TextureLoader(image).getTexture()` sans drapeau (lu). Dans `TextureLoader` (lu) :
- `forcePowerOfTwo = true` par défaut (l. 136). `getTexture` arrondit chaque côté à la puissance de 2 **la plus proche** (`getClosestPowerOf2`, l. 532-534, 915-933), puis crée une image mise à l'échelle (`getScaledImage`, l. 577) et un `ImageComponent2D`.
- Aucune taille maximale n'existe. Le pic mémoire vaut donc l'image décodée plus une copie aux dimensions arrondies, plus les copies internes de Java 3D.
- `TextureManager.shareTexture` calcule en plus un `int[]` de tous les pixels pour comparer les textures (`getImageBits`, l. 460-493).

Mesures sous Corretto 17 (§2.2) : 8192² exact passe avec 640 Mio, alors que 8000², porté à 8192², échoue. Le coût dépend donc des dimensions arrondies, pas seulement des pixels du fichier.

### 1.3 Chargement des modèles : pas de borne, pas d'interruption, pas de rattrapage des `Error`

- `ModelManager.loadModel(Content, boolean, ModelObserver)` (`j3d/ModelManager.java:745-818`) : les chargements asynchrones passent par un pool fixe de N fils, N étant le nombre de processeurs (l. 771). La tâche ne rattrape que `IOException` (l. 804). Une `Error` (`OutOfMemoryError`) ou une `RuntimeException` qui sort de `loadModel(Content)` tue le fil et laisse `loadingModelObservers` rempli. Les demandes suivantes du même contenu s'y ajoutent sans jamais être servies (l. 773-777) (lu).
- `loadModel(Content)` (l. 914-1030) ne rattrape qu'`IllegalArgumentException`, `IncorrectFormatException`, `ParsingErrorException`, `IOException` et `ImageException` (lu).
- Aucun délai ni point d'annulation : les chargeurs lisent jusqu'au bout (lu). Un plugin ne peut pas interrompre un chargement lancé par SH3D (inféré : pas de `Thread.stop` utilisable, et aucun test d'interruption dans les chargeurs).
- Pas de `Thread.setDefaultUncaughtExceptionHandler` ni de `sun.awt.exception.handler` dans les sources (recherche, lu). Les seuls `catch (OutOfMemoryError …)` sont dans `PhotoPanel`, `PhotosPanel` et `VideoPanel`, pour le rendu de photos.
- L'import d'un modèle n'affiche aucun avertissement de taille (`ImportedFurnitureWizardStepsPanel`, aucune comparaison de taille de fichier, lu).

### 1.4 Zips et maison entière

- `DefaultHomeInputStream` recopie tout le flux dans un fichier temporaire. Elle relit ensuite chaque entrée pour valider le zip (`isZipFileValidUsingInputStream`, l. 390-420 ; `ZipFile` en repli, l. 422-449), sans borne de taille ni d'entrées (lu).
- `ZipInputStream` ne compare la taille décompressée à celle déclarée qu'**à la fin** de l'entrée (`readEnd`, `ZipInputStream.java:611-622` en 21, lu). La taille annoncée dans un en-tête ne protège donc de rien : il faut compter soi-même.

### 1.5 Tas maximal selon l'installation (lu)

| Installation | Tas max | Source |
|---|---|---|
| Windows 32 bits (Java 8) | 640 Mio | `install/windows/installerLaunch4j-x86.xml:52` |
| Windows 64 bits | 2 048 Mio, avec `maxHeapPercent` 50 | `installerLaunch4j-x64.xml:53-54` (règle de choix entre les deux propre à launch4j, non vérifiée) |
| Linux 32 bits, portable | 1 024 Mio | `install/linux/SweetHome3D:11`, `install/portable/*:11` |
| Linux 64 bits | 2 Gio | `build.xml:1429` remplace `-Xmx1024m` par `-Xmx2g` |
| macOS | 2 000 Mio | `install/macosx/Sweet Home 3D/Contents/app/SweetHome3D.cfg` |

Le plus petit tas réaliste est donc 640 Mio, partagé avec la maison ouverte, la vue 3D et le plugin.

## 2. Mesures des cas hostiles

### 2.1 Images : en-tête contre décodage

Images PNG générées en flux (RVB 8 bits, filtre « Up », lignes identiques), et JPEG réel 16×16 dont les dimensions du `SOF0` sont réécrites. Programme JDK seul plus `TextureManager` de SH3D. Chaque ligne est une JVM neuve.

| Fichier | Taille | En-tête (×1000) | `ImageIO.read` 640 Mio / 1 Gio / 2 Go | `TextureManager.loadTexture` 640 Mio / 1 Gio / 2 Go |
|---|---|---|---|---|
| PNG 2048² | 17 Ko | 360 ms | OK 0,1 s | OK 0,3 s |
| PNG 4096² | 59 Ko | — | OK 0,23 s | OK 0,5 s (passe aussi avec 304 Mio) |
| PNG 6144² | 0,1 Mo | — | — | OK 1,1 s / — / — (échoue avec 400 Mio) |
| PNG 8000² | 0,2 Mo | — | — | **OOM** / — / — |
| PNG 8192² | 216 Ko | — | OK 0,75 s | OK 1,0 s (les 3 tas) |
| PNG 10000², 12000² | 0,3–0,4 Mo | — | — | **OOM** / OK 1,7–2,1 s / OK |
| PNG 14000² | 0,6 Mo | — | — / — / OK 2,0 s | **OOM** (les 3 tas) |
| PNG 16384² | 819 Ko | 337 ms | `IIOException` / OK 2,7 s / OK 2,7 s | `errorTexture` / **OOM** / **OOM** |
| PNG 30000² | 2,7 Mo | 335 ms | `IllegalArgumentException` en 50 ms | idem |
| JPEG annonçant 30000² | 631 o | 317 ms | `IllegalArgumentException` en 52 ms | idem |
| JPEG annonçant 65000² | 631 o | 322 ms | — | — |

Lecture :
- la lecture d'en-tête coûte **0,3 ms** et ne dépend pas de la taille annoncée. `PNGImageReader.getWidth` n'appelle que `readHeader` (`PNGImageReader.java:1548-1553`), et `JPEGImageReader.getWidth` lit jusqu'au `SOF` (`readHeader`, l. 849-856) (lu) ;
- `ImageIO.read(ImageInputStream)` prend **le premier** lecteur renvoyé par `getImageReaders` et lit l'index 0 (`ImageIO.java:1456-1466` en 21, lu). Sous 21, il enveloppe toute `RuntimeException` du décodage en `IIOException` (l. 1465-1469) ; pas sous 17 (`src.zip` de Corretto 17.0.9, l. 1469-1474). Les colonnes ci-dessus viennent de 17. Sous 21, « `IllegalArgumentException` » devient une `IIOException`, que `TextureManager` transforme en `errorTexture` (inféré). Java 8, 11 et 15 n'ont pas été lus pour ce point. Un contrôle qui fait le même choix mesure exactement ce que SH3D décodera. C'est le même principe d'oracle que pour les URL (ticket 12) ;
- les 295 images du catalogue ont les mêmes dimensions à l'en-tête et au décodage (mesuré, aucun écart) ;
- `WBMPImageReaderSpi.canDecodeInput` n'accepte un flux commençant par `00 00` que si la longueur des données correspond aux dimensions (l. 78-122, lu). Une entrée binaire quelconque ne passe donc pas pour une image géante.

### 2.2 Modèles : tas minimal et durée

`OBJLoader`/`DAELoader` de SH3D appelés sur une URL `file:` (le chemin de `ModelManager.loadModel(Content)`, sans le post-traitement). « Min » = plus petit `-Xmx` essayé qui réussit.

| Modèle | Taille | Tas : échoue / passe | Rapport tas/octets | Durée |
|---|---|---|---|---|
| OBJ de la galerie (`Georgia`, contenu 333, réécrit par `OBJWriter`) | 48,6 Mo | 128 Mio / 192 Mio | ≈ 3 à 4 | 1,75 s |
| Collada de la galerie (`bedroom`, contenu 93) | 11,8 Mo | — / 64 Mio | < 5,4 | 1,06 s |
| `japaneseMaple.obj` (zip du site, arbre) | 8,8 Mo | 128 Mio / 192 Mio | ≈ 15 à 22 | 1,4 s |
| idem ×4 (copies concaténées, indices toujours valides) | 35 Mo | — / 640 Mio | | 2,9 s |
| ×5 | 44 Mo | 640 Mio / 1 Gio | | 3,2 s |
| ×7 | 62 Mo | — / 1 Gio | | 3,9 s |
| ×8 | 70 Mo | 1 Gio / — | | |
| ×14 | 123 Mo | — / 2 000 Mio | | 6,7 s |
| ×16 | 141 Mo | 2 000 Mio / — | | |
| `simple-door-4.obj` (plus gros du catalogue) | 5,6 Mo | — / 1 Gio | | 0,96 s |

Le rapport dépend de la géométrie : nombre de faces par octet, normales absentes recalculées par Java 3D… Un fichier construit pour maximiser les faces par octet fera au moins aussi mal que l'arbre (inféré). Aucune règle en octets ne prédit donc le tas.

### 2.3 Effet d'un `OutOfMemoryError` pendant un chargement

Programme : un `javax.swing.Timer` alloue 64 Kio toutes les 10 ms sur l'EDT. `ModelManager.getInstance().loadModel(content, false, observer)` (asynchrone) charge ensuite le 70 Mo ci-dessus avec 640 Mio de tas, puis un meuble du catalogue (mesuré) :
- `Exception in thread "pool-1-thread-1" java.lang.OutOfMemoryError: Java heap space` sur la sortie d'erreur ;
- aucun rappel de l'observateur en 20 s ;
- l'EDT a continué : 1 653 battements, aucune allocation en échec ;
- le meuble suivant s'est chargé (`modelUpdated`).

L'OOM est donc transitoire dans ce scénario isolé. Dans une vraie session, toute allocation d'un autre fil pendant le pic peut échouer : EDT, fil réseau du plugin, enregistrement automatique (inféré, non observé ici).

### 2.4 Zip à fort taux

Une entrée de 1 Gio de zéros, compressée au niveau 9, donne un zip de 1,04 Mo (taux 1029). `ZipInputStream`, avec un compteur qui arrête à 64 Mio : **129 à 131 ms** (mesuré, 3 essais). Le comptage borne donc le coût d'une bombe à celui de la borne elle-même.

## 3. Contenus légitimes (mesuré)

| Corpus | Contenus | Octets par contenu (décompressés) | Entrées par contenu | Image max | Divers |
|---|---|---|---|---|---|
| Catalogue par défaut (178 modèles, avec fermeture OBJ + MTL + textures ; dossier entier pour les 84 multi-parties) | 178 | médiane 0,06 Mo, p90 2,4 Mo, **max 5,6 Mo** | **max 7** | 1500×620 (0,93 Mpx) ; côté ≤ 1024 pour les modèles | 295 images, 8 Mo ; taux deflate max 9,0 par fichier |
| Zips de freeModels.jsp | 1 304 | médiane 0,12 Mo, p99 4,1 Mo, **max 8,9 Mo** | médiane 3, p99 8, **max 16** | 1024×1024 (1,05 Mpx) ; côté p99 912, max 1414 | 952 images ; taux par entrée max 12,4 ; aucune entrée de dossier |
| Maisons de la galerie | 11 maisons, 2 258 contenus | médiane 0,03 Mo, p99 3,5 Mo, **max 48,8 Mo** | **max 18** | **10177×4951 (50,4 Mpx)**, puis 3508×4961 (17,4 Mpx) ; 4 images > 2²² px | maisons de 19,6 à **183 Mo** décompressés, **≤ 358 contenus**, taux 2,2 à 3,4, `Home.xml` ≤ 0,74 Mo ; noms d'entrée ≤ 87 octets |

Contenus de la galerie au-delà de 8 Mio : 4 ; au-delà de 16 Mio : 1, l'OBJ de 48,6 Mo du contenu 333 de `Georgia`, un import Collada réécrit en OBJ.

Toutes ces maisons embarquent aussi les contenus du catalogue (`INCLUDE_ALL_CONTENT`, `sh3d-contents.md` point 6). Ceux-là ne sont pas transférés en session (`catalogId` + digest). Les chiffres « par maison » majorent donc ce qu'une arrivée transfère réellement.

## 4. Bornes retenues

### 4.1 Valeurs

| Borne | Valeur | Max légitime mesuré | Ce qu'elle protège |
|---|---|---|---|
| Octets par contenu (somme des entrées, comptés à la réception) | **64 Mio** | 48,8 Mo (galerie) ; 8,9 Mo (site) ; 5,6 Mo (catalogue) | disque, réseau, ordre de grandeur du tas des chargeurs |
| Entrées par contenu (hors entrées de dossier) | **256** | 18 | coût fixe par entrée (zip, digest, contrôles) ; une entrée vide ne coûte rien en octets |
| Longueur d'un nom d'entrée | **1 024 octets UTF-8** | 87 | taille de l'annonce |
| Pixels par image (`largeur × hauteur` en `long`, lus dans l'en-tête) | **2²⁶ = 67 108 864** (8192²) | 50,4 Mpx (galerie) ; 1,05 Mpx (site) | tas du décodage et de Java 3D (§2.1) |
| Octets reçus par session (contenus distincts, par digest) | **1 Gio** | maison la plus lourde : 183 Mo, tout compris | disque temporaire, durée de l'arrivée |
| Contenus reçus par session | **4 096** | 358 par maison | fichiers temporaires, instances |
| Temps de chargement | aucune borne propre | — | (§4.4) |

Choix :
- **Fixes, pas relatives au tas du récepteur.** Le même contenu reçoit la même réponse partout. L'émetteur peut donc appliquer la même fonction avant l'envoi et prévenir l'utilisateur (ticket 13). Une règle en octets relative au tas ne tient pas de toute façon : le rapport mesuré va de 4 à 22 (§2.2). Avec un diviseur prudent, elle refuserait l'OBJ réel de 48,6 Mo sur un tas de 640 Mio, alors qu'il s'y charge en moins de 192 Mio.
- **Calées sur les contenus réels.** Marge de 1,3 environ sur la galerie pour les octets et les pixels, et de 14 sur les entrées. La règle des pixels tient avec 1 Gio. Sous 2²⁶ px, la surface arrondie en puissances de 2 ne dépasse pas 2²⁶ (calcul sur `getClosestPowerOf2`). Or 10000², qui fait 100 Mpx décodés arrondis à 8192², donc plus lourd que tout cas admis, passe avec 1 Gio (mesuré).
- **Pas de borne de taux de compression** : on compte les octets décompressés, donc un taux élevé ne coûte que ce que coûte la borne (§2.4).
- **Session** : un compteur par connexion, côté récepteur. Chez l'hôte, un par invité. Chez l'invité, un seul, qui couvre l'arrivée et la session, puisque l'hôte relaie tout. Un contenu déjà reçu (même digest) ne compte pas deux fois. Un contenu de catalogue reconnu localement ne compte pas.
- Un dépassement **refuse le contenu** (sort d'un asset refusé : ticket 13) ; il ne coupe pas la connexion. Seule exception : un pair qui envoie plus d'octets qu'il n'en a annoncé. C'est une violation du protocole, pas un gros contenu.

### 4.2 Où vérifier, sans décoder

1. **À l'annonce**, avant le premier octet : l'émetteur annonce, pour chaque entrée, son nom et sa taille. Le récepteur vérifie ensuite :
   - la somme ≤ 64 Mio, le nombre d'entrées ≤ 256 et chaque nom ≤ 1 024 octets ;
   - que le budget de session reste suffisant (octets et nombre). On le **réserve** à ce moment-là, pour que des annonces simultanées ne dépassent pas le total.

   Refus = rien n'est transféré.
2. **À la réception**, en flux : chaque morceau est écrit directement dans le `ZipOutputStream` du zip neuf (ticket 12), jamais dans un `byte[]` de la taille du contenu (`sh3d-contents.md` §9). Un compteur par entrée compare les octets reçus à la taille annoncée. Au premier octet de trop, on abandonne le contenu et on coupe le pair (inféré : rien de légitime ne produit ce cas).
3. **Passe par entrée sur le zip écrit, avant `new TemporaryURLContent(…)`** : la même passe que la barrière DOCTYPE (ticket 11) et le contrôle des références (ticket 12). Pour **chaque** entrée, quel que soit son nom ou son rôle, on lit l'en-tête comme ci-dessous et on refuse au-delà de 2²⁶ px. Toutes les entrées sont concernées : un chargeur décode comme texture n'importe quelle entrée désignée par `map_Kd`, `init_from` ou `MATERIAL_MAPNAME`, et une texture, une icône ou une image de fond reçue seule est aussi un contenu à une entrée.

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

   Un en-tête illisible fait refuser l'entrée : on refuse ce qu'on ne sait pas mesurer. SH3D n'afficherait de toute façon pas l'image (inféré : `ImageIO.read` passe par le même lecteur et lit d'abord le même en-tête).
4. **Si un zip venant d'un pair est un jour décompressé** (arrivée par `.sh3d`, ticket 09) : appliquer les points 2 et 3 à chaque unité `N/…` pendant la reconstruction, en comptant les octets **décompressés**, jamais ceux des en-têtes zip (§1.4). Ne jamais remettre ce zip tel quel à SH3D (tickets 11, 12).
5. **Côté émetteur** : la même fonction, avant l'annonce, permet de prévenir l'utilisateur. Les bornes étant fixes, le résultat est celui des récepteurs.

Ces contrôles tournent hors de l'EDT. Le point 3 ne tourne pas non plus dans le fil de lecture réseau, pour ne pas retarder les opérations (ticket 03).

### 4.3 Ce que les bornes couvrent, cas par cas

| Cas du ticket | Arrêté par | Reste possible |
|---|---|---|
| Zip à fort taux | comptage des octets décompressés, 64 Mio | rien (130 ms au pire) |
| Très grand nombre d'entrées | 256 par contenu, 4 096 contenus par session | — |
| Image aux dimensions énormes | en-tête ≤ 2²⁶ px, avant tout décodage | OOM transitoire pour une image de 40 à 67 Mpx sur un tas ≤ 640 Mio, ou pour plusieurs grosses images décodées en parallèle (pool de N fils) |
| OBJ de centaines de Mo | 64 Mio | OOM transitoire pour un OBJ très dense de 40 à 64 Mio sur un tas ≤ 1 Gio |
| Maison entière à l'arrivée | 1 Gio, 4 096 contenus, plus les bornes par contenu | une maison légitime plus lourde que 1 Gio est refusée en partie (aucune dans la galerie) |

### 4.4 Temps

- **Les chargements de SH3D ne peuvent pas être bornés en temps** (§1.3). Ils tournent hors de l'EDT, dans les pools de `ModelManager` et `TextureManager`. Leur durée découle des tailles : 35 à 160 ms/Mo mesurés pour les modèles, soit quelques secondes à 64 Mio sur cette machine, et environ 0,5 s pour une texture 4096².
- **Nos contrôles sont linéaires** (mesuré) :
  - reconstruction du zip : 111 Mo (tout le catalogue) en 330 ms. Pour les 1 304 zips (449 Mo), décompression, reconstruction et en-têtes d'images ensemble prennent 3,5 s ;
  - en-tête d'image : 0,3 ms ;
  - scan des références (ticket 12) : environ 300 Mo/s ;
  - analyse complète de la plus grosse maison de la galerie (183 Mo, décompression et en-têtes) : 0,8 s.

## 5. Options écartées ou reportées

### 5.1 Écartées

| Option | Pourquoi non |
|---|---|
| Faire confiance à la taille déclarée (annonce ou en-tête zip) | `ZipInputStream` ne la vérifie qu'en fin d'entrée (§1.4). Seul un compteur sur les octets réels borne. |
| Borne de taux de compression | Redondante avec le comptage des octets décompressés. Rejetterait des fichiers très compressibles légitimes (OBJ à 12,4). |
| Borne par côté d'image (par exemple 8192) | Refuserait la texture 10177×4951 de la galerie, que Java 3D ramène à 8192×4096. C'est le nombre de pixels qui coûte. |
| Bornes relatives au tas du récepteur (octets × k ≤ tas) | k varie de 4 à 22 selon la géométrie (§2.2). Non déterministe d'un participant à l'autre : l'émetteur ne peut pas prévoir. |
| Délai sur le chargement | Impossible sans interrompre les fils de SH3D (§1.3). |
| Décoder à l'essai dans le plugin, puis rendre à SH3D | Double le coût, et c'est précisément le décodage qui épuise la mémoire. |

### 5.2 Reportée : garde de géométrie

Pour empêcher l'OOM d'un OBJ dense sur un petit tas, il faudrait estimer la géométrie : nombre de `v` et de sommets de `f` dans l'OBJ, attributs `count` des `float_array` et des `p` dans le Collada, blocs de sommets et de faces du 3DS. On comparerait ensuite cette estimation au tas du récepteur. Le scan des références du ticket 12 lit déjà chaque octet de l'OBJ, donc compter les lignes `v`/`f` y coûte peu. Mais la relation entre faces et tas n'a pas été mesurée, et le Collada et le 3DS demandent chacun leur analyse. À ouvrir seulement si les participants à 640 Mio de tas comptent (Windows 32 bits).

## 6. Coût

- **Code** (inféré) : environ 50 lignes.
  - 6 constantes ;
  - les contrôles de l'annonce et la réservation du budget de session ;
  - le compteur par entrée dans la boucle de réception, déjà écrite pour le zip neuf ;
  - `isOversizedImage` dans la passe par entrée des tickets 11 et 12 ;
  - une table de tests : les cas du §2.1 (PNG 16384² de 819 Ko, JPEG à `SOF0` réécrit), un zip annoncé de 64 Mio + 1 octet, un pair qui envoie plus qu'annoncé, 257 entrées, un échantillon du catalogue et la texture 10177×4951. Les fichiers de test se génèrent en flux, comme au §2.1, sans les versionner.
- **Par contenu reçu** (mesuré) : 0,3 ms par entrée image, plus le comptage, négligeable dans une écriture déjà faite. Soit environ 0,2 s pour un contenu de 64 Mio, et 0,8 s pour la plus grosse maison de la galerie à l'arrivée.
- **Fonctionnel** : aucun contenu du catalogue, du site ou de la galerie n'est refusé.

## 7. Risques résiduels et questions ouvertes

- **OOM transitoire sur petit tas** (§4.3). Les bornes arrêtent les ordres de grandeur absurdes, pas l'OOM d'un contenu extrême sur un tas de 640 Mio ou 1 Gio. Effet mesuré en isolement : le meuble ou la texture reste en chargement jusqu'au redémarrage, sans arrêter SH3D. Dans une vraie session, une allocation d'un autre fil (EDT, réseau) peut échouer pendant le pic. Le risque de perte de travail chez l'hôte est atténué par l'enregistrement automatique (`io/AutoRecoveryManager`, inféré). Piste reportée : §5.2.
- **Accumulation dans la session** : 1 Gio de modèles distincts, ajoutés un à un par un participant, retiennent environ 1,2 à 2,7 fois leur taille en tas tant qu'ils sont dans la maison (« retained » mesuré : 60 Mo pour l'OBJ de 48,6 Mo, 24 Mo pour l'arbre de 8,8 Mo). C'est le même coût que d'ouvrir cette maison dans SH3D, et cela relève du vandalisme, hors du modèle de menace du ticket 03. **Question pour le ticket 13 ou un nouveau ticket** : l'hôte peut-il exclure un participant ?
- **Parallélisme** : SH3D charge jusqu'à N modèles et N textures en même temps (N = nombre de processeurs). À l'arrivée, plusieurs gros contenus peuvent se décoder ensemble et additionner leurs pics. C'est aussi le cas quand SH3D ouvre la même maison (inféré). Étaler l'application des contenus reçus n'a pas été étudié.
- **Java 8 non exécuté**, ni sous Windows 32 bits. Les seuils de tas du §2 viennent d'une JVM 64 bits (Corretto 17, références compressées). Sous Java 8 32 bits, les objets sont plus petits mais le tas vaut 640 Mio (inféré : ordre de grandeur comparable). Le format des images du JDK 8 n'a pas été comparé.
- **3DS non mesuré** : aucun 3DS dans les corpus. Format binaire, donc probablement plus de faces par octet que l'OBJ (inféré).
- **Métadonnées d'image** : `ImageIO.read` passe `ignoreMetadata = true` (lu, `ImageIO.java:1463` en 21). Les blocs PNG compressés (`zTXt`, `iCCP`) n'ont pas été examinés ; ils restent bornés par les 64 Mio.
- **Lecteurs `ImageIO` ajoutés** par un autre plugin (`IIORegistry`) : l'oracle les voit puisqu'il interroge la même JVM, à condition qu'ils soient enregistrés avant le contrôle (inféré, comme au ticket 12).
- **Chiffres des corpus** : le site sert les 26 zips `reallusion/` tronqués (256 Kio exactement, sans répertoire central). Ils sont absents des mesures. Les imports d'utilisateurs hors galerie (Sketchfab, 3D Warehouse) n'ont pas été relevés. La valeur de 64 Mio repose sur un seul contenu réel au-delà de 16 Mio.
- **Évolution de SH3D** : relire à chaque version les sites du §1.1, les réglages de tas du §1.5 et l'usage de `TextureLoader` (drapeaux, puissance de 2).
