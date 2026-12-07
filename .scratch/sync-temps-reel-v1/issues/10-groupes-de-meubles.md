# 10: Groupes de meubles

**What to build:** regrouper, dégrouper, réordonner et modifier des groupes de meubles se synchronise, y compris quand un autre déplace un meuble du groupe au même moment. Spec : [../../sync-temps-reel/spec.md](../../sync-temps-reel/spec.md), modules 2 et 3 ; [table de propriétés](../../sync-temps-reel/table-proprietes.md), section HomeFurnitureGroup ; [ticket 15 de la carte](../../sync-temps-reel/issues/15-grandes-maisons.md) (index par passe).

**Blocked by:** 09

**Status:** ready-for-agent

- [ ] Chaque meuble porte un groupe « conteneur » (parent, index) ; l'index est lu dans une table construite une fois par passe, jamais par `indexOf` sur chaque meuble
- [ ] Un groupe est créé avec ses enfants (créés dans la salve ou retirés de leur conteneur) ; un conteneur inconnu entraîne un refus
- [ ] Seuls l'angle et les propriétés propres d'un groupe sont synchronisés, appliqués avant ses enfants
- [ ] Un groupe vidé par un changement de conteneur ou une suppression est supprimé
- [ ] Tests d'aller-retour dans le harnais : rotation, redimensionnement, miroir, groupes imbriqués, regroupement et dégroupement concurrents d'un déplacement d'enfant ; empreintes égales
