# 08: Murs, pièces, polylignes, cotes et textes

**What to build:** tout ce qu'on dessine dans le plan se synchronise, y compris pendant le tracé, et un coin de murs partagé reste fermé quand deux personnes en tirent les extrémités. Spec : [../../sync-temps-reel/spec.md](../../sync-temps-reel/spec.md) ; [table de propriétés](../../sync-temps-reel/table-proprietes.md), sections Wall, Room, Polyline, DimensionLine, Label ; [ticket 05 de la carte](../../sync-temps-reel/issues/05-granularite-operations.md).

**Blocked by:** 07

**Status:** ready-for-agent

- [x] Tous les groupes de la table pour `Wall`, `Room`, `Polyline`, `DimensionLine` et `Label`, dans l'ordre de la table
- [x] Murs : un groupe par extrémité avec sa jonction, un groupe pour l'arc ; une jonction vers un id inconnu devient `null` ; motif de mur par nom (inconnu : ignoré)
- [x] Index de création porté pour les pièces et les polylignes
- [x] Polyligne : `visibleIn3D` avant `elevation` ; l'élévation modifiée sans événement est détectée
- [x] Objets en cours de tracé diffusés
- [x] Objets valeur (`HomeTexture`, `TextStyle`, `Baseboard`…) transmis en entier et remplacés
- [x] Tests dans le harnais : aller-retour de chaque groupe ; deux participants tirent en même temps les deux murs d'un angle partagé, l'angle reste fermé et les empreintes sont égales

## Comments

- Motif inconnu du catalogue local : le mur garde le sien, donc les empreintes divergent pour ce mur (comme `HomeXMLHandler`, voulu).
