# 09: Meubles complets

**What to build:** toutes les propriétés de tous les meubles se synchronisent : portes et fenêtres, lumières, étagères, apparence, taille, inclinaison, informations. Spec : [../../sync-temps-reel/spec.md](../../sync-temps-reel/spec.md) ; [table de propriétés](../../sync-temps-reel/table-proprietes.md), section HomePieceOfFurniture et sous-classes.

**Blocked by:** 07

**Status:** ready-for-agent

- [x] Création des quatre classes de meuble à partir d'un `PieceOfFurniture`, `DoorOrWindow`, `Light` ou `ShelfUnit` écrit par le plugin, qui porte les champs de création
- [x] Tous les groupes de la table, avec leurs conditions (`resizable`, `texturable`, `horizontallyRotatable`)
- [x] `*InPlan` appliqués après la taille, le modèle, le miroir et l'inclinaison : la valeur de l'émetteur écrase le calcul local
- [x] Porte/fenêtre : `boundToWall` appliqué en dernier ; sa remise à `false` sans événement est détectée
- [x] Couleur / texture / matériaux dans un même groupe ; `modelTransformations` comparé sans se fier à son événement
- [x] Tests d'aller-retour dans le harnais, chaque groupe de chaque sous-classe, à l'arrivée et en cours de session

## Comments

- Le groupe « conteneur » (parent et index, donc le réordonnancement des meubles) n'est pas dans la table : il vient avec les groupes de meubles (ticket 10). L'index n'est porté qu'à la création.
- Un `HomeFurnitureGroup` dans la maison n'est pas encore pris en charge (ticket 10) : `Kind.of` le refuse, y compris à l'ouverture d'une maison qui en contient.
- À vérifier en fenêtre : `PlanController` recalcule `*InPlan` après une opération distante ; si ce calcul est asynchrone (modèle 3D pas encore chargé), il pourrait réécrire la valeur de l'émetteur après l'application et repartir comme une modification locale.
