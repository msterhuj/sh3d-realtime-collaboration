# 11: Application groupée des salves en attente

**What to build:** un récepteur plus lent que l'émetteur (hôte ou invité) ne prend pas de retard pendant un déplacement de masse et n'est pas coupé. Spec : [../../sync-temps-reel/spec.md](../../sync-temps-reel/spec.md), module 3 ; [ticket 15 de la carte](../../sync-temps-reel/issues/15-grandes-maisons.md).

**Blocked by:** 06

**Status:** ready-for-agent

- [x] Le récepteur applique d'un bloc toutes les salves en attente : la dernière valeur par (objet, groupe), dans l'ordre des `seq`, puis les acquittements de chacune
- [x] Créations, suppressions et refus gardent leur sens quand plusieurs salves sont fusionnées
- [x] Test dans le harnais : déplacement continu de centaines d'objets avec un récepteur ralenti ; pas de coupure `LENT`, empreintes égales à la fin

## Comments

- La file d'écriture bornée et `BYE` `LENT` n'existent pas encore (ticket 05) : le test vérifie que le récepteur ralenti rattrape l'émetteur (moins de 1,5 s après la fin du geste au lieu d'environ 5 s) et reste connecté. Le fil de lecture ne bloque jamais : ce qui s'accumule chez un récepteur lent, ce sont les trames de sa boîte de réception, pas la file d'écriture de l'hôte.
- « Puis les acquittements » pris au sens strict ferait diverger : une valeur distante ordonnée après l'acquittement d'une écriture propre serait ignorée comme encore en attente. Chez l'invité, l'acquittement de sa propre salve (et un refus) clôt donc le bloc en cours ; les salves des autres restent groupées entre deux.
