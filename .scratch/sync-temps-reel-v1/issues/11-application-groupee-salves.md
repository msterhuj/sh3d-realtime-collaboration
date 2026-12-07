# 11: Application groupée des salves en attente

**What to build:** un récepteur plus lent que l'émetteur (hôte ou invité) ne prend pas de retard pendant un déplacement de masse et n'est pas coupé. Spec : [../../sync-temps-reel/spec.md](../../sync-temps-reel/spec.md), module 3 ; [ticket 15 de la carte](../../sync-temps-reel/issues/15-grandes-maisons.md).

**Blocked by:** 06

**Status:** ready-for-agent

- [ ] Le récepteur applique d'un bloc toutes les salves en attente : la dernière valeur par (objet, groupe), dans l'ordre des `seq`, puis les acquittements de chacune
- [ ] Créations, suppressions et refus gardent leur sens quand plusieurs salves sont fusionnées
- [ ] Test dans le harnais : déplacement continu de centaines d'objets avec un récepteur ralenti ; pas de coupure `LENT`, empreintes égales à la fin
