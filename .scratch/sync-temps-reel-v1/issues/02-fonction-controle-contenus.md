# 02: Fonction de contrôle des contenus

**What to build:** la fonction pure qui décide si un contenu reçu est sûr : à partir de ses octets, elle rend « accepté » ou un motif de la liste fermée avec le nom de l'entrée et les valeurs mesurées. C'est le seam 2 de la spec. Spec : [../../sync-temps-reel/spec.md](../../sync-temps-reel/spec.md), module « Contenus » ; tickets de la carte [11](../../sync-temps-reel/issues/11-xxe-modeles-recus.md), [12](../../sync-temps-reel/issues/12-url-absolues-modeles-recus.md), [14](../../sync-temps-reel/issues/14-bornes-ressources.md) et les recherches qu'ils citent.

**Blocked by:** None (can start immediately)

**Status:** ready-for-agent

- [x] Tout modèle est réécrit dans un zip neuf, même à fichier unique, puis contrôlé en une seule passe par entrée
- [x] Bornes par contenu : 64 Mio décompressés (octets réels comptés), 256 entrées, noms de 1 024 octets au plus ; 2²⁶ px par image, lus dans l'en-tête sans décoder
- [x] Refus de tout DOCTYPE, texte décodé comme SH3D (UTF-16, BOM), vérifié sur le contenu et non sur l'extension
- [x] Références des quatre chargeurs (OBJ, DAE, 3DS, LWS) : acceptées seulement si le JDK les résout dans le même zip, ou si la résolution échoue ; tout fichier principal LWS est refusé
- [x] Motifs : `SIZE`, `ENTRIES`, `NAME`, `PIXELS`, `UNREADABLE_IMAGE`, `DOCTYPE`, `EXTERNAL_REFERENCE`, `LWS` (`BUDGET` est décidé ailleurs, mais fait partie du même type)
- [x] Tests sur table : chaque motif, chaque borne de part et d'autre, DOCTYPE en UTF-16 et avec BOM, références relatives, absolues, `../`, `//hôte`, UNC, extensions trompeuses
- [x] Tous les modèles du catalogue par défaut sont acceptés
