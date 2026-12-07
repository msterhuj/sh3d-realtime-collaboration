# 13: Filtrage des contenus en session

**What to build:** aucun participant ne voit jamais d'objet dégradé ni ne charge un contenu dangereux : l'émetteur refuse lui-même un ajout fautif, l'hôte filtre les contenus des invités et sa propre maison avant de l'ouvrir au réseau, et un invité qui refuse un contenu quitte la session. Spec : [../../sync-temps-reel/spec.md](../../sync-temps-reel/spec.md), module 8 ; [ADR 0007](../../../docs/adr/0007-filtrage-des-contenus-a-l-emission-et-chez-l-hote.md) ; [ticket 13 de la carte](../../sync-temps-reel/issues/13-asset-refuse.md), [ticket 18](../../sync-temps-reel/issues/18-signalements.md).

**Blocked by:** 02, 04, 12

**Status:** ready-for-agent

- [ ] L'émetteur passe la fonction de contrôle hors de l'EDT avant l'annonce ; sur un échec, il se refuse l'ajout hors pile d'annulation, par le code des refus, et rien ne part
- [ ] Budget unique de la maison partagée chez l'hôte : 1 Gio et 4 096 contenus, réservé à l'annonce, jamais décompté ; chaque entrée comptée à la réception, un dépassement de l'annonce coupe la connexion
- [ ] L'hôte valide avant d'appliquer et ne relaie qu'un contenu validé ; un refus donne un « contenu refusé » (SHA-1, motif) puis un refus de chaque opération qui l'utilise
- [ ] Un invité contrôle aussi ce qu'il reçoit ; s'il refuse, il envoie `BYE` avec le motif, garde sa fenêtre et ne se reconnecte pas
- [ ] Ouverture au réseau : chaque contenu de la maison (sauf le catalogue reconnu) est contrôlé avec une progression, budget compris ; au premier échec, l'ouverture est refusée avec un tableau (objet, niveau, motif, valeurs mesurées) et un bouton « Copier »
- [ ] Dialogue « contenu refusé » qui nomme l'objet, le motif traduit, la valeur mesurée et la limite ; un refus `BUDGET` explique comment récupérer de la marge ; plusieurs refus d'une passe dans un seul dialogue
- [ ] Tests dans le harnais : refus par l'émetteur, par l'hôte (création et changement de texture), chez l'invité (hôte qui ne filtre pas), budget épuisé
