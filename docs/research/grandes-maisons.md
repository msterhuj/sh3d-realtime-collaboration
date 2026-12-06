# Tenue des grandes maisons

Recherche du 2026-12-06 pour le ticket `15-grandes-maisons`. Question : la synchronisation tient-elle sur une grande maison avec le plus petit tas réaliste (640 Mio, Windows 32 bits, [bornes-ressources.md](bornes-ressources.md) §1.5) ? Quelle taille de maison fait céder l'état complet, la copie connue, la comparaison, l'empreinte ou le débit des mouvements, et que faudrait-il changer ?

Sources :
- archive officielle `SweetHome3D-7.6.1-src.zip` (SourceForge, celle de `bornes-ressources.md`) et `SweetHome3D-7.5-src.zip`. Chemins relatifs à `src/com/eteks/sweethome3d/`, numéros de ligne de 7.6.1. Le package `model` de 7.5 et celui de 7.6.1 ne diffèrent que par la ligne de copyright de chaque fichier (`diff -w`, lu). Les mesures utilisent donc le `SweetHome3D.jar` 7.6.1 officiel installé : ses classes du modèle valent celles de 7.5 ;
- les 11 maisons `.sh3d` de [la galerie](https://www.sweethome3d.com/gallery.jsp), téléchargées le 2026-12-05 pour `bornes-ressources.md` ;
- la [table de propriétés](../../.scratch/sync-temps-reel/table-proprietes.md), le [ticket 03](../../.scratch/sync-temps-reel/issues/03-protocole.md) (codec, salves de 30 ms, empreinte toutes les 10 s, trame ≤ 64 Mio, file d'écriture bornée), le [ticket 09](../../.scratch/sync-temps-reel/issues/09-arrivee-et-reconnexion.md), l'[ADR 0005](../adr/0005-detection-par-comparaison.md) et l'[ADR 0009](../adr/0009-etat-complet-par-le-codec-et-reconnexion-par-fusion.md).

Étiquettes : **mesuré** = exécuté ici ; **lu** = lu dans la source citée ; **inféré** = conclusion tirée de la lecture ou des mesures, non exécutée. Environnement : Apple M2 Max (12 cœurs), macOS arm64, Corretto 17.0.9 (64 bits, références compressées). **Ni Java 8 ni Windows 32 bits n'ont été exécutés.** Toutes les durées valent pour cette machine, rapide : une machine modeste peut être plusieurs fois plus lente (inféré). Le code jetable (codec approché, banc, greffon de mesure) n'est pas versionné.

## Résumé

1. **La galerie est petite** (mesuré). De 141 à 1 332 objets par maison (`AlpsHotel` : 4 niveaux, 232 murs, 40 pièces, 1 037 meubles). Avec un codec approché piloté par la table de propriétés, l'état complet fait de 47 à 522 Ko, soit 316 à 445 o par objet, et 10 à 100 Ko compressé. Côté plugin, tout y coûte moins de 10 ms.
2. **SH3D cède avant la synchronisation** (mesuré). Avec 640 Mio de tas et ses vues réelles (plan, 3D, tableau des meubles), une `AlpsHotel` empilée 5 fois (6 650 objets) tient à 381–431 Mio. Empilée 7 fois (9 314 objets), elle occupe 573 Mio au repos et provoque un `OutOfMemoryError` dans l'EDT et dans Java 3D pendant le déplacement de 1 000 meubles. Empilée 10 fois (13 302 objets), elle ne s'ouvre pas : `OutOfMemoryError` dès le chargement. Cela fait environ 50 Kio de tas par objet dans SH3D (inféré, pente des mesures).
3. **Le plugin pèse peu à ce plafond** (mesuré). À 13 302 objets :
   - copie connue : 14 Mio en un `byte[]` par (objet, groupe), soit 1,1 Kio par objet et environ 2 % de ce que SH3D tient pour le même objet. Concaténée en un `byte[]` par objet, elle tombe à environ 0,4 Kio par objet ;
   - état complet : 5,8 Mo (1,05 Mo compressé), encodé en 136 ms.

   La trame de 64 Mio du ticket 03 ne serait atteinte que vers 150 000 objets, hors de portée de SH3D.
4. **Un mouvement coûte d'abord à SH3D** (mesuré, lu). Dans SH3D, `setX` + `setY` coûtent de 0,6 ms par meuble déplacé (1 332 objets) à 4,8 ms (9 314 objets). La raison : chaque changement de propriété d'un meuble refiltre et retrie tout le tableau des meubles (`swing/FurnitureTable.java:698-706`). Détection, encodage et application du plugin coûtent environ 2 µs par objet, quelle que soit la taille de la maison. Une salve de 30 ms sature donc l'EDT du récepteur au-delà de quelques dizaines de meubles. Mais l'émetteur paie le même prix pour son propre geste : ses salves partent au rythme de SH3D, pas tous les 30 ms (inféré).
5. **Le réseau ne cède pas le premier** (mesuré, inféré). Un meuble déplacé coûte 66 o par salve, dont 55 pour l'id (UUID de 53 caractères). 1 000 meubles tous les 30 ms feraient 2,1 Mio/s par invité. Mais SH3D met environ 2 s à déplacer 1 000 meubles dans une maison de 4 000 objets (point 4), ce qui ramène le débit réel autour de 32 Kio/s.
6. **Le dépôt d'une sélection de centaines d'objets est gratuit côté plugin** (mesuré). 300 objets sont comparés et encodés en 0,6 ms. Leur déplacement par SH3D prend de 0,2 à 1,6 s selon la maison.
7. **L'empreinte de 10 s tient jusqu'au plafond de SH3D** (mesuré). Relue sur le modèle et triée par id, elle prend 6 ms à 1 332 objets, 48 ms à 13 302, 150 ms à 39 902 et 519 ms à 133 002. Calculée sur la copie connue, elle coûte environ moitié moins. La comparaison complète (fusion à la reconnexion) coûte environ 2 µs par objet : 28 ms à 13 302 objets. Les propriétés du `Home`, comparées à chaque salve, coûtent 5 µs.
8. **Un piège d'implémentation, mesuré** : l'index du groupe « conteneur ». `indexOf` sur la liste des meubles pour chaque meuble comparé rend la comparaison quadratique : 582 ms au lieu de 79 ms à 39 902 objets, 195 ms au lieu de 22 ms pour 10 000 meubles déplacés. Une table d'index construite une fois par passe ramène le coût à O(meubles) par salve : 2 ms à 31 000 meubles, 12 ms à 104 000.
9. **L'arrivée crée les objets un à un, et chaque ajout coûte O(n)** (lu, mesuré). `Home.addPieceOfFurniture` et ses semblables recopient toute la liste à chaque ajout (`model/Home.java:818`, 1009, 1069…). Sans vues, c'est négligeable : 39 ms pour 9 390 objets, 1,2 s pour 93 900. Avec les vues de SH3D, réajouter un à un les 3 335 meubles de premier niveau de la maison de 6 650 objets prend 3,2 s, plus 1 s de mise à jour de l'EDT.

**Réponse** : rien ne cède côté synchronisation avant que SH3D lui-même ne cède. À 640 Mio, SH3D cède vers 7 000 à 10 000 objets pour une maison du type `AlpsHotel` : c'est le tas pour l'ouverture, et le tri du tableau des meubles pour les déplacements de masse. Il cède aussi bien chez l'hôte que chez un invité, avec ou sans plugin. La conception n'a pas à changer. Trois précisions d'implémentation suffisent (§5) : index du conteneur calculé une fois par passe, application groupée des salves en attente chez le récepteur, et option d'arrivée sur un `Home` construit avant d'être montré.

---

## 1. Ce que fait SH3D (lu)

- **Ids** : `HomeObject.createId` renvoie `prefix + "-" + UUID.randomUUID()` (`model/HomeObject.java:61-62`). Le préfixe dépend de la classe (`pieceOfFurniture`, `light`, `doorOrWindow`, `label`…, constructeurs des classes du modèle). Un id de meuble fait 53 caractères (`pieceOfFurniture-` + 36). Dans la galerie, la moyenne va de 43 à 51 caractères (mesuré).
- **Listes du `Home` recopiées à chaque ajout et à chaque suppression** : `this.furniture = new ArrayList<HomePieceOfFurniture>(this.furniture)` (`model/Home.java:818`, 864). Il en va de même pour les pièces (1009, 1030), les murs (1069, 1099), les polylignes (1156, 1178), les cotes (1218, 1240), les textes (1280, 1301) et les niveaux (650, 727). Ajouter n objets un à un coûte donc O(n²) copies de références. À l'ouverture d'un fichier, SH3D ne passe pas par là : la désérialisation remplit les listes directement.
- **Le tableau des meubles retrie tout à chaque changement de propriété d'un meuble** : le `changeListener` de `swing/FurnitureTable.java:698-706`, posé sur chaque meuble et chaque enfant de groupe (l. 708-715), appelle `filterAndSortFurniture()` puis `updateTableSelectedFurniture`. Un `setX` sur un meuble coûte donc O(M log M), M étant le nombre de meubles de la maison.
- **Déplacement d'une sélection** : `PlanController.moveItems` (`viewcontroller/PlanController.java:6008-6036`) appelle `item.move(dx, dy)` objet par objet. Chaque meuble émet donc ses événements `X` et `Y` séparément, et SH3D paie le tri du tableau pour chacun. Une porte liée à un mur voit en plus son `boundToWall` recalculé (l. 6025-6032). Le banc l'a constaté : le groupe « liée au mur » change aussi dans la salve (mesuré).

## 2. Méthode

### 2.1 Codec approché (jetable)

Le banc lit chaque maison par `HomeFileRecorder.readHome`, sans interface. Il encode ensuite chaque objet avec un `DataOutputStream`, piloté par la table de propriétés recopiée ligne à ligne :
- une création porte une étiquette de classe, l'id, les champs fixés à la création (meubles), les ids des enfants (groupes), puis tous les groupes ;
- un groupe porte ses propriétés dans l'ordre de la table, lues par leur getter. Valeurs primitives brutes ; objets avec un octet de présence ; `String` en `writeUTF` ; énumérations sur un octet ; contenus sur 20 octets (SHA-1) ; objets du modèle par id ; motif de mur par nom. Les objets valeur (`HomeTexture`, `HomeMaterial`, `TextStyle`, `Camera`…) sont parcourus par leurs getters, dans l'ordre alphabétique ;
- les propriétés personnalisées valent un groupe chacune ;
- le `Home` (4 groupes), `HomeEnvironment` et `Compass` sont inclus.

Aucune valeur n'est tombée dans le cas « type inconnu » sur les 11 maisons (mesuré). Le format réel différera dans le détail, mais pas dans l'ordre de grandeur : ce sont les mêmes propriétés, avec les mêmes types (inféré).

**Copie connue** : un `byte[]` par (objet, groupe), produit par ce même encodage. La comparaison est alors une égalité d'octets, et l'empreinte un SHA-1 des mêmes octets, ce qui est le choix le plus simple compatible avec l'ADR 0005 (« la même table que l'empreinte »). Une variante concaténée (un `byte[]` par objet) a été mesurée pour la mémoire seulement.

### 2.2 Maison synthétique

`AlpsHotel`, la plus grande de la galerie, est empilée k fois. Chaque copie reçoit des niveaux dupliqués (`Level.duplicate`, élévation décalée) et tous les objets dupliqués par `Home.duplicate`, qui garde les jonctions de murs et les groupes. Les contenus (modèles, textures) sont partagés entre copies, comme dans une maison qui répète les mêmes meubles du catalogue. Une maison réelle de même taille avec plus de modèles distincts chargerait davantage la vue 3D : le seuil de SH3D serait plus bas, pas plus haut (inféré).

### 2.3 Deux bancs

- **Banc sans interface** (`-Xmx640m`, `java.awt.headless=true`) : coûts du plugin seul. Le même `Home` joue l'émetteur et le récepteur.
- **SH3D réel** : `SweetHome3D.jar` 7.6.1 lancé avec `-Xmx640m` (Corretto 17 ; le runtime jpackage de l'application n'a pas de lanceur `java`), la maison ouverte par `-open`, vues par défaut (plan, 3D, tableau des meubles). Un greffon jetable attend la fin du chargement, puis :
  - relève le tas après `System.gc()` toutes les 10 s ;
  - chronomètre dans l'EDT `setX` + `setY` sur n meubles de premier niveau (ni groupes ni portes et fenêtres), puis un `invokeAndWait` vide qui laisse passer les repeintes et mises à jour mises en file ;
  - supprime puis réajoute un à un, dans une seule tâche de l'EDT, tous les meubles de premier niveau. C'est le substitut d'une arrivée.

## 3. Mesures

### 3.1 Galerie (mesuré)

Objets : niveaux, murs, pièces, polylignes, cotes, textes, meubles (enfants de groupes compris, portes, lumières, étagères et groupes inclus), plus `HomeEnvironment` et `Compass`.

| Maison | Objets | Niveaux | Murs | Pièces | Meubles | Autres | État complet | Compressé (deflate 1) |
|---|---|---|---|---|---|---|---|---|
| `AlpsHotel` | 1 332 | 4 | 232 | 40 | 1 037 | 17 | 522 Ko | 100 Ko |
| `Georgia` | 682 | 3 | 138 | 30 | 509 | 0 | 304 Ko | 61 Ko |
| `Blues` | 420 | 3 | 117 | 30 | 268 | 0 | 163 Ko | 36 Ko |
| `bedroom` | 279 | 0 | 41 | 11 | 147 | 78 | 92 Ko | 20 Ko |
| `House-based-on-a-factory` | 277 | 4 | 47 | 21 | 203 | 0 | 97 Ko | 24 Ko |
| `Industrial_Loft` | 239 | 2 | 15 | 4 | 216 | 0 | 99 Ko | 22 Ko |
| `first-floor` | 230 | 2 | 56 | 19 | 151 | 0 | 85 Ko | 22 Ko |
| `Modern_Flat` | 191 | 0 | 21 | 6 | 162 | 0 | 60 Ko | 18 Ko |
| `Modern_Office` | 155 | 0 | 7 | 1 | 145 | 0 | 60 Ko | 10 Ko |
| `Loft_Apartment` | 145 | 2 | 17 | 4 | 120 | 0 | 55 Ko | 16 Ko |
| `Small-flat-35mq` | 141 | 0 | 10 | 1 | 128 | 0 | 47 Ko | 14 Ko |

- De 316 à 445 o par objet. L'id en représente une part notable : 43 à 51 caractères en moyenne, 53 au plus.
- Caméras mémorisées : 0 à 9 par maison. Groupes de meubles : jusqu'à 110 (`AlpsHotel`).
- `readHome` sans interface : 0,2 à 2,1 s par maison.

### 3.2 Coûts du plugin sur la maison synthétique (mesuré, sans interface, 640 Mio)

| k | Objets | Meubles | Tas du modèle | État complet (compressé) | Encodage | Copie connue, `byte[]` par groupe | Copie connue, `byte[]` par objet | Comparaison complète | Empreinte sur le modèle (dont tri) | Empreinte sur la copie |
|---|---|---|---|---|---|---|---|---|---|---|
| 1 | 1 332 | 1 037 | 3,0 Mio | 0,52 Mo (0,10) | 27 ms | 1,9 Mio | 0,4 Mio | 3,6 ms | 6,0 ms (0,4) | 2,6 ms |
| 10 | 13 302 | 10 370 | 8,0 Mio | 5,8 Mo (1,05) | 136 ms | 14,4 Mio | ≈ 5 Mio (inféré : 4,5 Mio de charge) | 28 ms | 48 ms (3,5) | 22 ms |
| 30 | 39 902 | 31 110 | 17,2 Mio | 17,6 Mo (3,2) | 400 ms | 43,2 Mio | 15,5 Mio | 79 ms | 150 ms (14) | 75 ms |
| 100 | 133 002 | 103 700 | 49,2 Mio | 58,8 Mo (10,6) | 1 323 ms | 144,1 Mio | 51,4 Mio | 313 ms | 519 ms (62) | 277 ms |

- « Tas du modèle » : le `Home` sans vues ni géométrie 3D, contenus non chargés. La copie connue en `byte[]` par groupe pèse 2 à 3 fois le modèle : environ 27 tableaux par objet, chacun avec son en-tête. Concaténée, elle descend à 1 fois.
- Toutes ces passes sont linéaires, à environ 2 µs par objet pour comparer et 4 µs pour l'empreinte relue (tri compris). L'empreinte sur la copie connue évite de réencoder.
- Propriétés du `Home` (4 groupes, 4 caméras mémorisées) : 5 µs par salve, indépendamment de k.

**Mouvement continu** (k = 100 ; mêmes chiffres à k = 30) : n meubles déplacés à chaque salve, médiane de 40 salves. L'émetteur détecte et encode tous les groupes de chaque objet touché. Le récepteur décode, applique `setX`/`setY`/`setAngle` et réencode la copie connue des objets touchés.

| n | Salve | Débit à 33 salves/s | Émetteur | Récepteur |
|---|---|---|---|---|
| 100 | 6,6 Ko | 216 Kio/s | 0,25 ms | 0,38 ms |
| 300 | 19,8 Ko | 643 Kio/s | 0,60 ms | 0,67 ms |
| 1 000 | 65,8 Ko | 2,1 Mio/s | 2,1 ms | 2,2 ms |
| 3 000 | 197 Ko | 6,3 Mio/s | 5,9 ms | 6,2 ms |
| 10 000 | 658 Ko | 20,9 Mio/s | 19,7 ms | 21,2 ms |
| 30 000 | 1,97 Mo | 62,7 Mio/s | 73 ms | 80 ms |

Le plugin seul tiendrait la cadence de 30 ms jusqu'à environ 10 000 objets déplacés ensemble sur cette machine. Dans ces chiffres, l'index du conteneur est exclu de la comparaison (§3.4).

### 3.3 SH3D réel, 640 Mio (mesuré)

| k | Objets | Tas après GC, au repos | Déplacer 100 meubles (setters / + vidage de l'EDT) | 300 | 1 000 | Supprimer les meubles de premier niveau | Les réajouter un à un (+ vidage) |
|---|---|---|---|---|---|---|---|
| 1 | 1 332 | 184 Mio | 62 / 109 ms | 177 / 222 ms | — (moins de 1 000 meubles déplaçables) | 667 en 445 ms | 234 ms (+ 372) |
| 3 | 3 990 | 322–363 Mio | 193 / 219 ms | 586 / 612 ms | 1,98 / 2,15 s | 2 001 en 3,2 s | 1,35 s (+ 1,0) |
| 5 | 6 650 | 381–431 Mio (pic de 506 au chargement) | 274 / 337 ms | 769 / 850 ms | 2,6 / 2,8 s | 3 335 en 6,4 s | 3,2 s (+ 1,0) |
| 7 | 9 314 | 551–573 Mio | 476 / 538 ms | 1,45 / 1,60 s | **`OutOfMemoryError`** (EDT, `J3D-MasterControl`) | — | — |
| 10 | 13 302 | 629–638 Mio | **`OutOfMemoryError`** au chargement (`J3D-RenderStructureUpdateThread`, EDT) | — | — | — | — |

- Le coût d'un meuble déplacé croît avec la maison : 0,6 ms (k = 1), 1,9 ms (k = 3), 2,7 ms (k = 5), 4,8 ms (k = 7). C'est le tri complet du tableau à chaque événement (§1).
- Le plugin ajoute 2 µs par objet (§3.2), soit 300 à 2 400 fois moins.
- Pente du tas : environ 65 Mio par tranche de 1 332 objets, soit environ 50 Kio par objet avec la vue 3D (inféré). La copie connue en ajoute 1,1 Kio (0,4 concaténée).

### 3.4 Index du groupe « conteneur » (mesuré)

La table range dans le groupe « conteneur » le parent et l'**index** du meuble dans la liste de son parent. SH3D ne donne cet index que par `indexOf`, en O(n).

| Variante | Comparaison complète, 39 902 objets | 10 000 meubles déplacés, 39 902 objets | 100 meubles déplacés, 133 002 objets |
|---|---|---|---|
| `indexOf` par meuble | 582 ms | 195 ms par salve | (non mesuré, quadratique) |
| Table d'index construite une fois par passe | 79 ms | 25 ms par salve | 11,9 ms par salve |
| Index exclu (parent seul) | 76 ms | 22 ms par salve | 0,25 ms par salve |

La table d'index coûte O(meubles) par salve : environ 2 ms à 31 000 meubles et 12 ms à 104 000. Elle ne se paie que si un meuble est touché.

## 4. Ce qui cède, par taille

| Mesure | 1 332 objets (galerie max) | ≈ 6 650 | ≈ 13 300 | Seuil où elle cède |
|---|---|---|---|---|
| Tas de SH3D à 640 Mio | 184 Mio | 431 Mio | `OutOfMemoryError` | **entre 6 650 et 9 314 objets** (mesuré) |
| Déplacement de masse dans SH3D | 0,6 ms/meuble | 2,7 ms/meuble | — | salve de 30 ms saturée au-delà d'environ 50 meubles (1 332 objets) ou 10 meubles (6 650) (mesuré, inféré) |
| Copie connue (`byte[]` par groupe) | 1,9 Mio | ≈ 7 Mio | 14 Mio | rien avant SH3D (mesuré) |
| État complet | 0,5 Mo | ≈ 2,9 Mo | 5,8 Mo | trame de 64 Mio vers 150 000 objets (inféré, 442 o/objet) |
| Empreinte toutes les 10 s, dans l'EDT | 6 ms | ≈ 24 ms | 48 ms | 100 ms vers 25 000 objets sur cette machine (inféré) |
| Comparaison complète (fusion) | 3,6 ms | ≈ 14 ms | 28 ms | rien avant SH3D |
| Dépôt de 300 objets | 0,6 ms | 0,6 ms | 0,6 ms | jamais : ne dépend pas de la maison (sans `indexOf`) |
| Réseau, mouvement continu | 66 o/meuble/salve | | | jamais le premier : SH3D limite la cadence (inféré) |
| Arrivée (création un à un) | 0,6 s d'EDT | ≈ 4–6 s | — | gel de l'EDT, pas d'échec (inféré pour la maison entière) |

Les valeurs « ≈ » sont interpolées entre les mesures de §3.2 et §3.3 (inféré).

Le premier seuil est donc celui de SH3D. Avec 640 Mio, SH3D s'arrête vers 7 000 à 9 000 objets pour une maison de ce type, et les déplacements de masse y sont lents bien avant. Avec 2 Go (macOS, Windows et Linux 64 bits), la même pente donnerait environ 37 000 objets (inféré, non mesuré). L'empreinte y prendrait environ 140 ms toutes les 10 s sur cette machine : ce serait le premier coût du plugin à se voir.

## 5. Ce qu'il faut changer

### 5.1 Rien dans les ADR ni dans le protocole

L'état complet par le codec (ADR 0009), la copie connue et la comparaison (ADR 0005), l'empreinte toutes les 10 s et les salves de 30 ms (ticket 03) tiennent jusqu'au plafond de SH3D à 640 Mio, avec une marge d'au moins un ordre de grandeur (§4). Une maison qui atteint ce plafond fait céder SH3D chez l'hôte comme chez l'invité, plugin ou non. La conception n'y peut rien et n'a pas à y répondre.

### 5.2 Trois précisions d'implémentation

1. **Index du conteneur : une table par passe, jamais `indexOf` par meuble** (mesuré, §3.4). À construire paresseusement au premier meuble comparé d'une salve, d'une comparaison complète ou d'un état complet. L'empreinte n'en a pas besoin : la table de propriétés exclut déjà l'ordre de l'empreinte.
2. **Le récepteur applique d'un bloc toutes les salves en attente** (inféré). Le fil de lecture accumule les salves reçues. La tâche de l'EDT prend toutes celles qui attendent et applique, dans l'ordre des `seq`, la dernière valeur par (objet, groupe), les créations et les suppressions. Elle traite ensuite les acquittements de chaque `seq`. Pourquoi : appliquer un meuble coûte à SH3D de 0,6 à 4,8 ms (§3.3). Un récepteur plus lent que l'émetteur prendrait du retard à chaque salve d'un déplacement de masse, jusqu'à ce que la file d'écriture bornée de l'hôte déborde et le coupe (ticket 03). Il passerait alors par une reconnexion, puis reprendrait du retard. Avec l'application groupée, le coût d'une tâche dépend du nombre d'objets déplacés, plus du retard accumulé. La même règle vaut chez l'hôte pour les salves d'un invité. Le ticket 03 parle déjà de garder « la dernière valeur par (objet, groupe) » à l'émission ; c'est la même règle à la réception.
3. **Arrivée : option à mesurer, construire le `Home` avant de le montrer** (inféré). Appliquer l'état complet dans une fenêtre déjà ouverte déclenche les vues à chaque création : 3,2 s plus 1 s d'EDT pour les 3 335 meubles de premier niveau de la maison de 6 650 objets (§3.3). Sans vues, la même création prend moins de 40 ms (§3.2). Remplir un `Home` neuf, puis l'ouvrir dans sa fenêtre (`HomeApplication.addHome`), éviterait ce coût, comme le fait l'ouverture d'un fichier. Cela touche l'ordre « fenêtre, puis dialogue de progression » du ticket 09. Pour les maisons de la galerie, l'arrivée ne dure qu'environ 0,6 s : ce n'est à faire que si des maisons de plusieurs milliers d'objets comptent.

### 5.3 Écarté

| Option | Pourquoi non |
|---|---|
| Ids courts par session (alias numérique) dans les salves | Divise une salve de mouvement par 5 environ : l'UUID fait 55 o sur 66. Mais le réseau n'est jamais limitant, puisque SH3D impose sa cadence (§4). Coût : une table d'alias de plus dans le codec. |
| Compresser les trames | L'état complet se compresse 5,5 fois, mais 5,8 Mo au plafond de SH3D ne justifient pas un second chemin. À rouvrir si des invités arrivent par Internet sur de grandes maisons. |
| Empreinte incrémentale (hachage par objet tenu à jour, combinaison sans tri) | Coût en O(objets touchés) au lieu de O(maison). Mais l'empreinte relue sur le modèle détecte aussi les mutations silencieuses qu'aucun événement n'a marquées (ADR 0005). 48 ms toutes les 10 s au plafond de SH3D ne justifient pas d'y renoncer. Repli possible : l'empreinte sur la copie connue coûte moitié moins. |
| Copie connue concaténée (un `byte[]` par objet) | 3 fois moins de mémoire, mais la comparaison par groupe doit alors découper. 14 Mio au plafond de SH3D ne le justifient pas. |
| Découper l'état complet en plusieurs trames | La trame de 64 Mio n'est atteinte que vers 150 000 objets. |

## 6. Risques résiduels et questions ouvertes

- **Java 8 et Windows 32 bits non exécutés.** Sous Java 8 32 bits, les références font 4 octets et les en-têtes 8, contre 4 et 12 ici : les objets sont plutôt plus petits, mais le seuil reste du même ordre (inféré). Les durées viennent d'un M2 Max : sur une machine modeste, le seuil de saturation des salves (§4) baisse d'autant, et celui de l'empreinte aussi.
- **Maison synthétique à contenus partagés.** Une maison réelle avec beaucoup de modèles distincts charge plus la vue 3D par objet. Le plafond de SH3D serait plus bas, et la conclusion (SH3D cède d'abord) d'autant plus vraie (inféré).
- **Vues mesurées : celles par défaut.** Un tableau des meubles trié ou filtré, plusieurs niveaux visibles ou la vue virtuelle changent le coût des événements. Non exploré.
- **Murs et pièces en mouvement** : non mesurés dans SH3D réel. `moveItems` traite les jonctions de murs (§1), et le plan recalcule ses zones (`resetAreaCache`). C'est probablement plus cher qu'un meuble par objet, mais sans le tri du tableau (inféré).
- **Maisons réelles de plusieurs milliers d'objets** : aucune dans la galerie (1 332 au plus), et les maisons d'utilisateurs n'ont pas été relevées. La taille réaliste maximale reste une hypothèse : un immeuble de 20 niveaux du type `AlpsHotel` fait environ 6 650 objets.
- **Prévenir un invité dont le tas ne suffira pas ?** L'état complet annonce le nombre d'objets et l'invité connaît son `Runtime.maxMemory()`. Mais le coût en tas par objet dépend des modèles (inféré, §2.2) : pas de seuil fiable. Question pour le ticket 17 (UX de session) si le cas se présente.
