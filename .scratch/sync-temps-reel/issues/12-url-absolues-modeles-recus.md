# URL absolues dans les modèles reçus

Type: research
Status: resolved
Blocked by:

## Question

Un modèle reçu peut contenir des URL absolues : `init_from` d'un `.dae`, `mtllib` et `map_Kd` d'un `.obj`/`.mtl`, et l'équivalent dans les formats 3DS et LWS. Le récepteur irait alors chercher ces ressources chez l'hôte de son choix (requêtes vers le réseau local, fuite de l'IP), ou lirait des fichiers locaux via `file:` (voir [docs/research/xml-durcissement.md](../../../docs/research/xml-durcissement.md)). Quels chargeurs de SH3D résolvent quelles références, relatives ou absolues ? Peut-on refuser à la réception tout modèle qui référence quelque chose hors de son unité de transfert (ticket 06), sans rejeter les modèles légitimes du catalogue et des imports ? À quel coût ?

## Answer

Voir [docs/research/url-absolues-modeles.md](../../../docs/research/url-absolues-modeles.md).

- **Tous les chargeurs voient tout modèle reçu** : `ModelManager` essaie OBJ, DAE, 3DS puis LWS sur la même URL. Un chargeur ouvre une référence dès qu'il la lit, avant d'échouer plus loin. `OBJLoader` exécute aussi les lignes `mtllib` qu'il trouve dans un fichier d'un autre format.
- **OBJ, DAE et 3DS** résolvent par `new URL(base, réf)` (`mtllib`, `map_Kd`, `init_from`, `MATERIAL_MAPNAME`). Tout schéma connu du JDK remplace la base. Avec une base `jar:`, toute référence relative reste dans le zip, `../` et `//hôte` compris. Avec une base `file:`, elle peut remonter le disque ou partir en UNC/SMB sous Windows (mesuré).
- **LWS** ouvre des chemins disque bruts et des URL concaténées : aucune base ne le confine, et un LWS en zip ne se charge déjà pas dans SH3D (inféré).
- **Le catalogue ne référence que des fichiers relatifs** : aucun de ses 171 OBJ n'est refusé (mesuré). L'import d'un fichier seul est réécrit en OBJ. Seul un zip importé tel quel peut contenir une référence absolue (inféré) ; il serait refusé.
- **Garde retenue** :
  - tout modèle reçu est réécrit dans un zip neuf, même s'il ne contient qu'un fichier. Cela modifie la réception d'un modèle à fichier unique du ticket 06, qui passait par un simple fichier temporaire ;
  - avant la `TemporaryURLContent`, les règles des quatre chargeurs sont appliquées à toutes les entrées : la référence est acceptée seulement si le JDK la résout dans le même zip, ou si la résolution échoue ;
  - tout fichier principal `LWSC` est refusé ;
  - la passe SAX est partagée avec la barrière DOCTYPE (ticket 11).

  Coût : environ 80 lignes, 14 à 18 ms pour le plus gros modèle du catalogue. Les gardes globales à la JVM (gestionnaires d'URL, `SecurityManager`, `ProxySelector`) ne tiennent pas.
- **Reste à vérifier** :
  - avec SH3D et Java 3D réellement exécutés, et sous Java 8 ;
  - si la propriété `additionalLoaderClasses` est posée, refuser les modèles reçus ou le signaler ;
  - relire le contrôle à chaque montée de version de SH3D.

  Deux tickets ouverts : [Sort d'un asset refusé](13-asset-refuse.md) et [Bornes de ressources des contenus reçus](14-bornes-ressources.md).
