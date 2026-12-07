# 09: Meubles complets

**What to build:** toutes les propriétés de tous les meubles se synchronisent : portes et fenêtres, lumières, étagères, apparence, taille, inclinaison, informations. Spec : [../../sync-temps-reel/spec.md](../../sync-temps-reel/spec.md) ; [table de propriétés](../../sync-temps-reel/table-proprietes.md), section HomePieceOfFurniture et sous-classes.

**Blocked by:** 07

**Status:** ready-for-agent

- [ ] Création des quatre classes de meuble à partir d'un `PieceOfFurniture`, `DoorOrWindow`, `Light` ou `ShelfUnit` écrit par le plugin, qui porte les champs de création
- [ ] Tous les groupes de la table, avec leurs conditions (`resizable`, `texturable`, `horizontallyRotatable`)
- [ ] `*InPlan` appliqués après la taille, le modèle, le miroir et l'inclinaison : la valeur de l'émetteur écrase le calcul local
- [ ] Porte/fenêtre : `boundToWall` appliqué en dernier ; sa remise à `false` sans événement est détectée
- [ ] Couleur / texture / matériaux dans un même groupe ; `modelTransformations` comparé sans se fier à son événement
- [ ] Tests d'aller-retour dans le harnais, chaque groupe de chaque sous-classe, à l'arrivée et en cours de session
