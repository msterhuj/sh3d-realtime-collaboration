# Références hors unité de transfert dans les modèles reçus (URL absolues, chemins locaux)

Recherche du 2026-12-05 pour le ticket `12-url-absolues-modeles-recus`. Menace : un participant authentifié envoie un modèle 3D dont un fichier référence une ressource hors de son unité de transfert (ticket 06) : URL `http:`/`https:`/`ftp:`/`jar:http:`, `file:` local ou UNC, chemin disque brut. À l'ouverture, le récepteur contacte l'hôte choisi par l'attaquant (requête sur le LAN, SSRF, authentification SMB sous Windows) ou lit un fichier local (blocage sur un FIFO, lecture de périphérique).

Sources :
- archive officielle `SweetHome3D-7.6.1-src.zip` (SourceForge), lue sans rien exécuter. Chemins relatifs à `src/com/eteks/sweethome3d/`, numéros de ligne de 7.6.1 ;
- chargeur LightWave : `com.sun.j3d.loaders.lw3d` de `j3dutils`. SH3D en embarque deux versions (`lib/j3dutils.jar` 1.5.2 et `lib/java3d-1.6/j3dutils.jar` 1.6.2, d'après leurs manifestes). Source lue : dépôt `hharrison/java3d-utils`, branche `master` (version 1.6.2, `build.xml`), chemins relatifs à `src/com/sun/j3d/loaders/lw3d/`. Le bytecode des deux jars embarqués a été comparé par `javap` sur les points cités (`getContent`, `TIMG`, `_sequence_`, `LWSC`, `FileInputStream`) : instructions aux mêmes offsets ;
- JDK : `java/net/URL.java` et `sun/net/www/protocol/{jar,file}/Handler.java` de `src.zip` d'OpenJDK 21.0.1 ; pour Java 8, `jdk/src/{share,windows,solaris}/classes/sun/net/www/protocol/…/Handler.java` du dépôt `openjdk/jdk8u` (branche `master`).

Complète `xml-durcissement.md` (point 6 et §5.3 : ce vecteur, la barrière « pas de DOCTYPE », l'ordre des chargeurs), `sh3d-contenus.md` (§5.1 : unité de transfert, recréation par `TemporaryURLContent`) et `sh3d-xml-fragments.md` (surcharge de `parseContent` pour les URL de `Home.xml`), sans les répéter. Ici, il s'agit des références **à l'intérieur des fichiers de modèle**. « inféré » = conclusion tirée de la lecture, non testée. Les mesures des §2 et §4.3 ont été faites avec le JDK seul (OpenJDK 21.0.1 et Corretto 17.0.9, macOS arm64, résultats identiques), sans exécuter de code de SH3D ni de Java 3D. **Java 8 n'a pas été exécuté** : seul son code a été lu.

## Résumé

1. **Tous les chargeurs sont atteints par tout modèle reçu, et un chargeur peut faire sa requête avant d'échouer.** `ModelManager.loadModel` essaie OBJ, DAE, 3DS puis LWS sur la même URL, quel que soit le nom (`xml-durcissement.md` §1.2). La base de résolution est toujours l'URL du contenu (aucun `setBaseUrl`). Les ressources sont lues **pendant** l'analyse : `mtllib` avant la fin du fichier OBJ, `init_from` avant une erreur XML plus loin. Un modèle qui échoue partout a donc déjà fait toutes ses requêtes. De plus, `OBJLoader` ignore les lignes inconnues : il lit ligne à ligne un `.dae` ou un texte quelconque et exécute toute ligne `mtllib` qu'il y trouve.
2. **OBJ, DAE et 3DS résolvent par `new URL(base, référence)`** (`OBJLoader.java:1594, 1810`, `DAELoader.java:668`, `Max3DSLoader.java:1358`). Les références lues sont `mtllib` (fichier OBJ), `map_Kd` (MTL), `init_from` (DAE) et `MATERIAL_MAPNAME` (3DS). Une valeur dotée d'un schéma connu du JDK remplace la base : `http:`, `https:`, `ftp:`, `file:`, `jar:…`, `jrt:`, `mailto:`, y compris en majuscules ou précédée d'espaces ou de `url:` (mesuré). Un schéma inconnu (`C:\…`, `foo:`) lève `MalformedURLException`, que les chargeurs ignorent.
3. **Une base `jar:` confine toutes les références relatives au zip, une base `file:` non** (mesuré, et code identique en 8, 17 et 21). Avec `jar:file:/…/recu.zip!/m/model.obj`, `../../../etc/passwd`, `/x`, `//evil/share/x` et `\\evil\x` restent des entrées du même zip. Avec une base `file:`, `../` remonte l'arborescence du récepteur et `//evil/share/x` devient `file://evil/share/x`. Sous Windows, ce dernier est ouvert comme chemin UNC `\\evil\share\x` (authentification SMB), puis en FTP. Sous Unix, il est ouvert en FTP (`file/Handler.java`).
4. **Le chargeur LWS est d'une autre nature : chemins disque bruts et URL construites par concaténation.** `TIMG` (textures LWO) est ouvert par `new FileInputStream(chemin)`. Un objet `_sequence_` est lu par `FileReader`. `LoadObject` essaie `new URL(base + fichier)`, puis `new URL(fichier)` seul, avec `getContent()` à chaque essai. Avec une base `jar:`, la base reconstruite devient `jar:file://<1er segment du chemin>/…` : le premier dossier devient un nom d'hôte, d'où une tentative FTP (UNC sous Windows) même pour un LWS légitime (mesuré pour la chaîne, connexion inférée du code). Aucune base ne confine ces références.
5. **Les modèles légitimes n'utilisent que des références relatives.** Le catalogue par défaut compte 178 entrées, toutes en OBJ ; aucune de ses 171 `.obj` et 84 `.mtl` n'est refusée par le contrôle du §4 (mesuré). L'assistant d'import réécrit tout modèle importé d'un fichier seul en OBJ, avec des noms de fichier nus (`OBJWriter`). Seuls les **imports de zip** sont gardés tels quels : un `.dae` exporté avec un `init_from` absolu (`file:///C:/…`) y est possible (inféré, aucun corpus relevé). Il serait refusé, alors qu'il n'affiche de toute façon pas sa texture ailleurs que chez son auteur. Un LWS dans un zip ne se charge déjà pas dans SH3D (inféré du point 4).
6. **Les gardes globales à la JVM ne tiennent pas.** `URL.setURLStreamHandlerFactory` ne peut redéfinir ni `file` ni un gestionnaire déjà en cache. Le `SecurityManager` est désactivé par défaut depuis Java 18. Un `ProxySelector` ne voit pas `file:`. Remplacer la base par une URL à gestionnaire maison laisse passer les références absolues, qui sont justement le problème.
7. **Garde retenue (coût faible)** : toujours matérialiser un modèle reçu dans un zip, puis, avant la `TemporaryURLContent`, contrôler les références avec les règles de **tous** les chargeurs à la fois. Le JDK sert d'oracle : on accepte une référence si `new URL(base, réf)` lève une exception ou reste dans le même zip ; on refuse sinon. On refuse aussi tout fichier principal qui commence par `LWSC`. Sur JDK 17 et 21, le contrôle analyse environ 300 Mo/s (le plus gros modèle du catalogue, 5,6 Mo : 14 à 18 ms). Il ne refuse rien dans le catalogue et refuse tous les cas hostiles testés. Environ 80 lignes, dont la passe SAX fusionnée avec la barrière DOCTYPE.

**Recommandation** : appliquer le §5 à chaque contenu de modèle reçu (en session, à l'arrivée, chez l'hôte comme chez l'invité). Ouvrir deux tickets : sort d'un asset refusé, et bornes de ressources des contenus reçus (§7).

---

## 1. Qui résout quoi

### 1.1 Chemin commun

- `ModelManager.loadModel(Content)` (`j3d/ModelManager.java:914-1030`) instancie `OBJLoader`, `DAELoader`, `Max3DSLoader` et `Lw3dLoader` (l. 922-925), plus les classes listées dans la propriété système `com.eteks.sweethome3d.j3d.additionalLoaderClasses` (l. 217, 239-249). Elle appelle `loader.load(urlContent.getURL())` (l. 975, 985), sans `setBaseUrl` ni `setBasePath`. La base de résolution est donc l'URL du contenu lui-même.
- Le premier chargeur qui réussit l'emporte. `IllegalArgumentException`, `IncorrectFormatException`, `ParsingErrorException` et `IOException` font passer au suivant (l. 1003-1010). Un modèle vide (« Empty model ») compte aussi comme un échec.
- Conséquence (inféré) : chaque chargeur s'exécute jusqu'à sa première erreur. Toutes les références qu'il a rencontrées d'ici là ont déjà été ouvertes. Le contrôle doit donc appliquer **l'union** des règles des quatre chargeurs au fichier principal, quel que soit le format réel.

### 1.2 OBJ et MTL (`j3d/OBJLoader.java`, SH3D)

| Référence | Où | Résolution | Ligne |
|---|---|---|---|
| `mtllib a.mtl [b.mtl …]` | fichier principal | chaque mot (séparé par une espace), puis la chaîne entière si aucun mot n'est valide ; `new URL(baseUrl, f.replace("%","%25").replace("#","%23"))` | 1483-1504, 1590-1600 |
| `map_Kd [-options] img` | tout MTL lu | le dernier mot, puis la chaîne entière ; même `new URL(baseUrl, …)`. La base est celle de l'**OBJ**, pas celle du MTL | 1760-1782, 1804-1821 |

- Ouverture : `url.openConnection().getInputStream()` (l. 1066-1072). Rien n'est filtré : tout gestionnaire du JDK convient.
- Aucune autre directive ne lit de fichier (`map_Ks`, `bump`, `refl`… tombent dans la branche « ligne ignorée »).
- Tokeniseur (l. 1523-1538) : décodage ISO-8859-1. Les mots sont faits de `!`…`~` et `0x80`…`0xFF`. Séparateurs : espace, tabulation, `\n`, `\r`. Les autres caractères de contrôle sont des jetons isolés. Une ligne qui commence par un mot inconnu est **ignorée** (l. 1505-1511), d'où le point 1 du résumé : `<?xml …` ou `<library_images>` sont des mots inconnus. Après une directive, la fin de ligne est exigée (l. 1514-1517). L'exception arrive **après** l'ouverture du MTL.
- Base `null` (lecture depuis un `Reader`) : `new FileInputStream(f)`. SH3D n'emprunte pas ce chemin (il passe toujours une URL).

### 1.3 Collada (`j3d/DAELoader.java`, SH3D)

- Seule référence externe : le texte de `init_from` dans un `image` qui a un `id` (l. 287, 579-581). `new URL(this.baseUrl, texte.replace("#", "%23"))`, puis `openStream` et `ImageIO.read` (l. 663-680). Le texte est celui accumulé depuis le dernier `startElement` (remise à zéro l. 270, `characters` l. 531-533), puis `trim()` (l. 619-621).
- Les `url`/`source`/`target` de `instance_geometry`, `instance_controller`, `instance_node`, `instance_material`, `instance_effect`, `instance_visual_scene` ne sont pris en compte **que** s'ils commencent par `#` (l. 293, 427, 459, 477, 517). Les références vers d'autres documents sont ignorées. Le `init_from` d'un `surface` désigne un id d'image, pas un fichier (l. 720).
- La requête a lieu pendant le parse SAX. Une erreur fatale plus loin dans le document ne l'annule pas.

### 1.4 3DS (`j3d/Max3DSLoader.java`, SH3D)

- Seule référence : la chaîne du bloc `MATERIAL_MAPNAME` (0xA300) dans un `MATERIAL_TEXMAP` (0xA200) (l. 1122-1123, 1240-1246). Les autres cartes (bump, spéculaire…) sont sautées. La chaîne est lue jusqu'au `\0`, en ISO-8859-1 (l. 1624-1636).
- Résolution : `new URL(baseUrl, nom.replace("%","%25").replace("#","%23"))` (l. 1353-1360). Si l'image n'est pas trouvée, le chargeur cherche le même nom à la casse près : dans le dossier parent pour une base `file:` (l. 1275-1289), dans les entrées **du même zip** pour une base `jar:` (l. 1290-1300, 1307-1348). Le résultat est relu par un nom relatif.

### 1.5 LightWave (`com.sun.j3d.loaders.lw3d`, Java 3D)

- **En-tête** : `load(Reader)` exige que le premier jeton soit `LWSC` (`Lw3dLoader.java:188`). Le tokeniseur (l. 575-599) traite `0`…`' '` comme des blancs, et `/` est un caractère de mot, donc pas de commentaire possible avant. Toute référence LWS est donc derrière ce contrôle. Le flux est décodé avec le **jeu de caractères par défaut** (`new InputStreamReader(…)` l. 144-145).
- **Base** : `setInternalBaseUrl` (l. 353-379) découpe `url.toString()` sur `/` et `\`, puis recolle les morceaux. Le premier morceau prend `//` s'il ne commence pas par `file:`. Pour `jar:file:/Users/…/recu.zip!/scene.lws`, on obtient `jar:file://Users/…/recu.zip!/`. Mesuré : l'URL interne est `file://Users/…`, d'hôte `Users` (`C` pour un chemin Windows).
- **`LoadObject <fichier>`** (`Lw3dLoader.java:222-235`, `LwsObject.java:119, 150-164`) → `getQualifiedURL` (`LwsObject.java:326-365`). Trois essais, chacun suivi de `url.getContent()` :
  1. `new URL(base + fichier)`, par concaténation de chaînes ;
  2. `new URL(fichier)`, donc toute URL absolue ;
  3. `new URL(protocole + ":" + fichier)`.

  Avec la base ci-dessus, le premier essai ouvre `file://Users/…`. Sous Unix, `file/Handler` tente alors une connexion FTP vers l'hôte `Users` (`Handler.java:64-86` en 21, `solaris/…/file/Handler.java:85-91` en 8). Sous Windows, il tente l'UNC `\\Users\…` puis le FTP (`windows/…/file/Handler.java:80-110`). Inféré du code : non exécuté.
- **`TIMG`** (texture d'un `.lwo`) : `new TargaReader(imageFile)` → `new FileInputStream(imageFile)` (`LwoTexture.java:217-235`, `TargaReader.java:68-72`). C'est un chemin disque **brut**, relatif au dossier courant du processus, absolu, ou UNC sous Windows.
- **`_sequence_`** dans un nom d'objet : `new File(suite).exists()` puis `new SequenceReader(suite)` → `FileReader` (`LwsObject.java:413, 442-462`, `SequenceReader.java:80-88`). C'est aussi un chemin disque brut.
- Conséquence : rien ne confine ces références, ni une base `jar:` ni une analyse d'URL. Un LWS légitime dans un zip échoue de toute façon : les trois essais échouent, `MalformedURLException` → `FileNotFoundException`, et c'est le dernier chargeur (inféré).

### 1.6 Récapitulatif

| Chargeur | Références | Mécanisme | Absolu accepté | Atteint pour un modèle reçu |
|---|---|---|---|---|
| OBJ | `mtllib` (principal), `map_Kd` (MTL) | `new URL(base, réf)` | oui, tout schéma du JDK | toujours (1er) |
| DAE | `init_from` d'un `image` | `new URL(base, réf)` | oui | si OBJ échoue |
| 3DS | `MATERIAL_MAPNAME` | `new URL(base, réf)`, puis recherche à la casse près dans le même dossier ou zip | oui | si OBJ et DAE échouent |
| LWS | `LoadObject`, `TIMG` (LWO), `_sequence_` | concaténation + `new URL(réf)` + `getContent()` ; `FileInputStream`/`FileReader` sur chemin brut | oui, plus les chemins disque | si les trois autres échouent et que le fichier commence par `LWSC` |

## 2. Ce qu'une base `jar:` confine (mesures)

Programme JDK seul : `new URL(base, spec)` pour une base `jar:file:/tmp/sh3d/recv123.zip!/dir/model.obj` et une base `file:/tmp/sh3d/recv123.obj`. Résultats identiques sous 17.0.9 et 21.0.1.

| `spec` | base `jar:` | base `file:` |
|---|---|---|
| `tex.png`, `sub/tex.png` | dans le zip | dossier du récepteur |
| `/tex.png`, `../tex.png`, `../../../../etc/passwd` | dans le zip (`!/tex.png`, `!/etc/passwd`) | **`file:/tex.png`, `file:/tmp/tex.png`**… |
| `//evil/share/x.png` | dans le zip (`!//evil/share/x.png`) | **`file://evil/share/x.png`** (UNC sous Windows) |
| `\\evil\share\x.png` | dans le zip | dossier du récepteur |
| `C:\tex\wood.jpg`, `c:/tex/wood.jpg`, `foo:bar`, `netdoc:/x` | `MalformedURLException` | idem |
| `file:/etc/passwd`, `file:///…`, `FILE:/…`, `file://evil/share/x.png` | **sort** | **sort** |
| `http://…`, `HTTP://…`, `␠http://…`, `url:http://…`, `https:`, `ftp:` | **sort** | **sort** |
| `jar:http://evil/x.zip!/a.png`, `jar:file:/tmp/other.zip!/a.png` | **sort** | **sort** |
| `jrt:/java.base`, `mailto:a@b` | **sort** | **sort** |
| `a b:c`, `x!/y.png`, `#frag`, `?q` | dans le zip | dossier du récepteur |

Pourquoi (sources) :
- `URL(URL, String)` retire les caractères `<= ' '` aux deux bouts et un préfixe `url:` (`URL.java:713-722` en 21). Il reconnaît un schéma avant le premier `/` (l. 730-736). Il n'hérite du contexte que si le schéma est absent ou identique (l. 742-768).
- `jar/Handler.parseContextSpec` garde tout ce qui précède `!/` et n'ajoute la référence qu'après (`Handler.java:190-213` en 21, `jdk8u` `share/…/jar/Handler.java:197-221`). La canonisation (`../`) ne s'applique qu'après `!/` (l. 164-168 en 21, l. 166-175 en 8). Une référence relative ne peut donc pas sortir du zip, quel que soit le nombre de `../`.
- `JarURLConnection` coupe au **premier** `!/` : `x!/y.png` désigne l'entrée `dir/x!/y.png` du même zip.

Effets d'une référence qui sort (inféré du code JDK, non exécuté contre un vrai serveur) :
- `http:`/`https:` : requête GET vers n'importe quel hôte et port, y compris sur le LAN ou `localhost` (SSRF en lecture seule, balise). L'attaquant connaît déjà l'IP du récepteur, qui est connecté à lui. Le danger est donc la requête vers des tiers, pas la fuite d'IP ;
- `ftp:` : connexion TCP vers n'importe quel port ;
- `jar:http:` : téléchargement complet d'une archive dans le cache JDK ;
- `file:` local : lecture de n'importe quel fichier comme image ou MTL. Le contenu reste chez le récepteur (aucun canal de retour dans notre protocole), mais un FIFO ou `/dev/stdin` bloque le fil de chargement ;
- `file://hôte/…` : sous Windows, l'accès UNC s'authentifie en SMB auprès de l'hôte de l'attaquant (fuite de hachage NTLM), avant de basculer en FTP.

## 3. Contenus légitimes : qui utilise des références absolues ?

- **Catalogue par défaut** : `io/DefaultFurnitureCatalog.properties` a 178 entrées `model#`, **toutes** `.obj`. Aucune `mtllib`/`map_Kd` des 173 `.obj` et 84 `.mtl` des sources ne contient `:`, ne commence par `/` ni ne contient `..`. Les valeurs sont des noms nus, parfois avec espaces (`TV Stand_136.mtl`) ou options (`map_Kd -bm 0.0000 Fabric_877.jpg`). Le contrôle du §4 sur les 171 `.obj` de `io/resources` (avec tous les fichiers de leur dossier comme MTL potentiels) : **0 refus** (mesuré). Rappel : ces contenus ne sont normalement pas transférés (`catalogId` + digest, `sh3d-contenus.md` §5.2).
- **Import d'un fichier seul** (OBJ, DAE, 3DS, LWS) : l'assistant charge le modèle, puis le réécrit en OBJ dans un zip (`swing/ImportedFurnitureWizardStepsPanel.java:1238-1241, 1448-1464`). `OBJWriter` écrit `mtllib` et `map_Kd` avec `File.getName()`, donc des noms nus (`j3d/OBJWriter.java:324, 1384`). Les références absolues de l'original ont été résolues **chez l'importeur**, au moment de l'import. Ce qui est enregistré et transmis est toujours conforme.
- **Import d'un zip** : l'assistant garde le zip tel quel et pointe la première entrée chargeable (`ImportedFurnitureWizardStepsPanel.java:1270-1340`). C'est le seul chemin par lequel une référence absolue entre dans une maison.
  - Les exporteurs Collada qui écrivent `init_from` en `file:///C:/…` produiraient un modèle refusé (inféré, aucun corpus relevé). Ce modèle n'affiche déjà sa texture que sur la machine qui a le fichier.
  - Un `map_Kd C:\…` (chemin Windows sans schéma) n'est **pas** refusé, puisque `MalformedURLException`. SH3D l'ignore déjà.
- **Bibliothèques `.sh3f`** : produites par l'éditeur de bibliothèques, qui réutilise l'assistant (inféré). Même profil que ci-dessus.
- **LWS** : importé seul, il est converti en OBJ. Dans un zip, il ne se charge pas (§1.5). Refuser tout fichier principal `LWSC` ne coûte donc rien en pratique (inféré).

## 4. Options

### 4.1 Retenue : zip systématique + contrôle des références par oracle JDK

**Étape 1 : toujours une base `jar:`.** Un modèle reçu est toujours matérialisé dans un zip temporaire, même s'il n'a qu'une entrée. Cela modifie `sh3d-contenus.md` §5.1, qui prévoyait un fichier simple pour un « OBJ sans dépendance ». Avec une base `file:`, `../` et `//hôte/` sortent sans schéma (§2). Le digest ne change pas : il porte sur les octets des entrées, sans les noms (`sh3d-contenus.md` point 3). La sauvegarde recopie le zip sous `N/…` (règle (c)) (inféré).

**Étape 2 : construire le zip nous-mêmes à partir des entrées reçues, et contrôler ces mêmes octets.** `JarURLConnection` lit via le répertoire central (`ZipFile`), alors qu'un `ZipInputStream` lit les en-têtes locaux. Si l'on contrôlait le zip reçu avec l'un et que SH3D le lisait avec l'autre, un zip forgé (entrées en double, répertoire central incohérent) pourrait montrer des octets différents à chacun. `ZipOutputStream.putNextEntry` refuse les noms en double (`ZipException: duplicate entry`).

**Étape 3 : contrôle**, avec `base` = l'URL exacte de la future `TemporaryURLContent` et `préfixe` = `base.getFile()` jusqu'au premier `!/` inclus :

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

Règles, union des quatre chargeurs, appliquées quel que soit le nom de l'entrée :
1. **LWS** : si l'entrée principale, après les octets `0x00`…`0x20`, commence par `LWSC` → refus. C'est un sur-ensemble du test de `Lw3dLoader` pour tout jeu de caractères par défaut compatible ASCII.
2. **OBJ** : dans l'entrée principale, chaque occurrence du mot `mtllib` (bornée par des non-mots), puis chaque mot jusqu'à la fin de ligne → `escapes(base, prefix, mot.replace("%","%25").replace("#","%23"))`. Un mot est une suite de `!`…`~` ou `0x80`…`0xFF` ; la ligne se termine à `\n` ou `\r`.
   - Pourquoi chaque mot suffit, même si le chargeur essaie aussi la chaîne entière (qui contient des espaces) : `URL` ne reconnaît un schéma que si tous les caractères avant `:` sont valides. Une chaîne de plusieurs mots ne sort donc que si son premier mot sort aussi.
   - Le mot-clé est cherché partout, pas seulement en début de ligne. C'est un sur-ensemble du chargeur.
3. **MTL** : même règle avec `map_Kd`, sur **toutes** les entrées du zip. Le MTL effectivement lu est forcément une entrée du zip, puisque la règle 2 a confiné `mtllib`.
4. **3DS** : pour chaque position de l'entrée principale qui contient les octets `00 A3` (identifiant 0xA300, petit-boutiste), lire la chaîne qui commence 6 octets plus loin, jusqu'au `\0`, en ISO-8859-1 → `escapes(…replace %, #…)`. C'est un sur-ensemble des chaînes que le chargeur lit comme `MATERIAL_MAPNAME`.
5. **DAE** : dans la passe SAX de la barrière DOCTYPE (`xml-durcissement.md` §4.1), même parseur et même décodage que `DAELoader`. Remettre un tampon à zéro à chaque `startElement`. À chaque `endElement` de nom qualifié `init_from`, tester `escapes(base, prefix, tampon.trim().replace("#","%23"))`, quel que soit le parent. Si le parse échoue, on garde la décision sur ce qui a été vu : `DAELoader` s'arrête au même endroit.

Propriétés :
- **Insensible à l'ordre des chargeurs** et au format réel : on applique toutes les règles à tout modèle. Un polyglotte OBJ/DAE est couvert, et un OBJ qui fait sa requête puis échoue aussi.
- **Même interprétation que les chargeurs** : on n'analyse pas les URL soi-même. On demande à `java.net.URL`, dans la JVM du récepteur, avec les gestionnaires du récepteur, ce que le chargeur obtiendrait. Les variantes `HTTP:`, ` http:`, `url:`, `jar:` imbriqué et les schémas propres à une version du JDK sont donc couverts sans liste.
- **Faux positifs** : uniquement une valeur à schéma connu dans une position de référence. Dans le catalogue, aucun (§3). Sur 50 binaires aléatoires de 1 Mo, aucun : il faudrait `00 A3`, puis 4 octets, puis un schéma valide suivi de `:` (mesuré).

### 4.2 Écartées

| Option | Pourquoi non |
|---|---|
| **Base à gestionnaire maison** (`new URL(null, "…", handler)`) | Les références relatives héritent du gestionnaire. Une référence avec un autre schéma prend le gestionnaire standard (`URL.java:742-768`). Or ce sont justement les seules qui sortent d'une base `jar:`. Le LWS n'est pas couvert non plus (`FileInputStream`). |
| **`URL.setURLStreamHandlerFactory`** | Ne s'appelle qu'une fois par JVM (`Error("factory already defined")`, l. 1389-1392). Les gestionnaires déjà en cache sont prioritaires (l. 1596-1598 en 21, l. 1156-1158 en 8). `file` et `jrt` ne sont **jamais** remplaçables (l. 1563-1568). La garde serait globale (mises à jour, aide) et ne couvrirait pas le LWS. |
| **`SecurityManager`** filtrant `checkConnect`/`checkRead` quand un chargeur est dans la pile | Exact et indépendant du format, LWS compris. Mais l'API est dépréciée pour suppression (Java 17). Depuis Java 18, `System.setSecurityManager` lève une exception sans `-Djava.security.manager=allow` au lancement, que le plugin ne contrôle pas. Elle est désactivée définitivement depuis Java 24. Elle impose aussi un coût sur toute la JVM. Les runtimes de 7.6.1 (8, 11, 15) l'acceptent aujourd'hui, mais ce serait une impasse. |
| **`ProxySelector.setDefault`** | Global, ne voit que les connexions réseau (`http`, `ftp`), ni `file:` local, ni l'UNC (faite par l'OS). |
| **Réécrire le modèle** (supprimer ou neutraliser les références) | Il faut analyser exactement autant que pour le contrôle, puis écrire un fichier. Le digest change : il ne correspond plus à l'original chez l'hôte. Passer par `OBJWriter` exige de charger le modèle, donc de déclencher les requêtes. |

### 4.3 Mesures du prototype (JDK seul)

Prototype des règles 1 à 5 (≈ 80 lignes, recherche par octets pour `mtllib`/`map_Kd`), sous 17.0.9 et 21.0.1 :
- **refusés** :
  - `mtllib http://…` ;
  - `mtllib a.mtl<TAB>url:file:/etc/passwd` ;
  - une ligne `mtllib jar:http://…` cachée dans un `.dae` ;
  - `map_Kd -bm 1 file://evil/share/x.png` dans un MTL ;
  - `init_from` `file:///etc/passwd`, `\n  HTTP://evil/a.png `, et `https://…` dans un document mal formé ;
  - un 3DS avec `MATERIAL_MAPNAME` `http://…` ;
  - un `  LWSC` ;
- **acceptés** :
  - `mtllib My Mat.mtl`, `mtllib C:\tex\m.mtl`, `mtllib ../../../etc/passwd` (reste dans le zip) ;
  - `map_Kd -bm 1 wood.jpg` ;
  - un `.dae` avec `init_from` `./tex/a.png` et une URL hors référence ;
  - `test.dae` des tests SH3D ;
  - les 171 `.obj` du catalogue.
- **coût** :
  - 105 Mo d'OBJ du catalogue en 282 à 354 ms (le plus gros, 5,6 Mo : 14 à 18 ms) ;
  - 7,3 Mo d'images passées comme MTL : 9 à 10 ms ;
  - le même contrôle écrit avec `StreamTokenizer` était 17 fois plus lent (6 s), d'où la recherche par octets.

## 5. Recommandation

1. **Réception d'un contenu de modèle** (en session, à l'arrivée d'un invité, chez l'hôte pour un modèle venu d'un invité) : écrire les entrées reçues dans un zip temporaire neuf (`ZipOutputStream`, noms relatifs, doublons refusés). Une entrée seule y va aussi. Puis, sur ces mêmes octets et avant `new TemporaryURLContent(base)` :
   - barrière DOCTYPE et règle 5 dans une seule passe SAX ;
   - règles 1 à 4.

   Refus = asset invalide.
2. **Une seule fonction**, sans dépendance à SH3D, testée par une table de cas comme au §4.3. Les cas hostiles doivent être refusés ; un échantillon du catalogue et un `.dae` réel doivent être acceptés.
3. **`com.eteks.sweethome3d.j3d.additionalLoaderClasses`** : si la propriété est posée, des chargeurs inconnus s'ajoutent à la liste. Refuser alors les modèles reçus, ou au moins le signaler au démarrage de la session (inféré : propriété rarissime).
4. **Côté émetteur**, la même fonction peut prévenir l'utilisateur avant l'envoi : « ce modèle référence des fichiers hors de son archive ; les autres participants le refuseront ». Ce qu'on fait ensuite d'un asset refusé reste à trancher (§7).
5. **Si l'on fait un jour ouvrir un `.sh3d` reçu par SH3D** (ticket 09) : les modèles y ont une base `jar:…sh3d!/N/…`, donc le même contrôle s'applique entrée par entrée. Préfixe = la `.sh3d` entière, ou `N/` pour coller exactement à l'unité de transfert.

## 6. Coût

- **Code** : environ 80 lignes (oracle, 4 analyses, en-tête LWS) plus la table de tests. La passe SAX est partagée avec la barrière DOCTYPE déjà prévue.
- **Par modèle reçu** :
  - une lecture des octets du fichier principal (≈ 3 ms/Mo) ;
  - une lecture de chaque autre entrée pour `map_Kd` (≈ 1,3 ms/Mo) ;
  - une passe SAX qui échoue au premier octet pour tout ce qui n'est pas du XML ;
  - l'écriture du zip, déjà nécessaire pour un modèle multi-parties.

  C'est négligeable devant le transfert et le chargement Java 3D (inféré).
- **Fonctionnel** : un modèle importé depuis un zip avec une référence absolue (surtout un `init_from file:///…`) est refusé, au lieu d'être affiché sans sa texture.

## 7. Risques résiduels et questions ouvertes

- **Java 8 non exécuté** : le confinement par `jar/Handler` est lu dans `jdk8u` `master`, pas dans le 8u202 embarqué (inféré identique, code inchangé depuis longtemps). Java 11 et 15 n'ont été ni lus ni exécutés pour ce point.
- **Rien n'a été exécuté avec SH3D ni Java 3D** : le comportement des chargeurs (requête avant échec, LWS en zip qui échoue, connexion vers l'hôte `Users`) est lu dans le code. À vérifier au premier prototype, avec un serveur local qui compte les requêtes.
- **Corpus d'imports en zip** : la fréquence des `init_from` absolus dans les `.dae` réels n'a pas été relevée.
- **Hors de ce ticket, non couverts** :
  - décodeurs d'images (`ImageIO`) et bombes de décompression : dimensions d'image énormes, zip à fort taux de compression, OBJ de centaines de Mo. `sh3d-contenus.md` §9 dit seulement « borner les tailles annoncées ». **Nouveau ticket proposé** : bornes de ressources sur les contenus reçus (octets, entrées, dimensions d'images, temps de chargement) ;
  - **nouveau ticket proposé** : sort d'un asset refusé. Que voit le récepteur (meuble sans modèle, boîte, message) ? Que fait l'hôte d'une opération qui le référence (refus au sens du protocole) ? L'émetteur doit-il être prévenu avant l'envoi ?
- **Évolution de SH3D** : une nouvelle version peut ajouter un chargeur ou une directive (`map_Ks`, `bump`…). Le contrôle est lié à 7.6.1 : le relire à chaque montée de version.
- **Autres plugins** : un plugin qui enregistre un gestionnaire d'URL maison élargit l'ensemble des schémas qui sortent. L'oracle le voit, puisqu'il consulte la même JVM, à condition que l'enregistrement ait lieu avant le contrôle.
