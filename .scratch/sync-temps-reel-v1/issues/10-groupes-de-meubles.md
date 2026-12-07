# 10: Groupes de meubles

**What to build:** regrouper, dégrouper, réordonner et modifier des groupes de meubles se synchronise, y compris quand un autre déplace un meuble du groupe au même moment. Spec : [../../sync-temps-reel/spec.md](../../sync-temps-reel/spec.md), modules 2 et 3 ; [table de propriétés](../../sync-temps-reel/table-proprietes.md), section HomeFurnitureGroup ; [ticket 15 de la carte](../../sync-temps-reel/issues/15-grandes-maisons.md) (index par passe).

**Blocked by:** 09

**Status:** ready-for-agent

- [x] Chaque meuble porte un groupe « conteneur » (parent, index) ; l'index est lu dans une table construite une fois par passe, jamais par `indexOf` sur chaque meuble
- [x] Un groupe est créé avec ses enfants (créés dans la salve ou retirés de leur conteneur) ; un conteneur inconnu entraîne un refus
- [x] Seuls l'angle et les propriétés propres d'un groupe sont synchronisés, appliqués avant ses enfants
- [x] Un groupe vidé par un changement de conteneur ou une suppression est supprimé
- [x] Tests d'aller-retour dans le harnais : rotation, redimensionnement, miroir, groupes imbriqués, regroupement et dégroupement concurrents d'un déplacement d'enfant ; empreintes égales

## Comments

- Ordre des collections : deux réordonnancements concurrents d'une même liste peuvent laisser des ordres différents d'un participant à l'autre (hors empreinte, comme le prévoit la table).
- Prix, TVA et devise d'un groupe dérivent de ses enfants dans SH3D : le prix propre n'est écrit que si aucun enfant n'a de prix ; un prix propre qui redevient visible quand les enfants perdent le leur peut diverger jusqu'à la réparation par empreinte.
- La géométrie d'un groupe (x, y, taille) n'est pas synchronisée : elle se recalcule depuis les enfants, ce que fait le `PlanController` chez l'émetteur ; sans lui (tests sans interface), elle peut différer d'un participant à l'autre sans effet sur l'empreinte.
