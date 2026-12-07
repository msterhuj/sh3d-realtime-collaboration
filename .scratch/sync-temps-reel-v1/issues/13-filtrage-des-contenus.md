# 13: Filtrage des contenus en session

**What to build:** aucun participant ne voit jamais d'objet dégradé ni ne charge un contenu dangereux : l'émetteur refuse lui-même un ajout fautif, l'hôte filtre les contenus des invités et sa propre maison avant de l'ouvrir au réseau, et un invité qui refuse un contenu quitte la session. Spec : [../../sync-temps-reel/spec.md](../../sync-temps-reel/spec.md), module 8 ; [ADR 0007](../../../docs/adr/0007-filtrage-des-contenus-a-l-emission-et-chez-l-hote.md) ; [ticket 13 de la carte](../../sync-temps-reel/issues/13-asset-refuse.md), [ticket 18](../../sync-temps-reel/issues/18-signalements.md).

**Blocked by:** 02, 04, 12

**Status:** ready-for-agent

- [x] L'émetteur passe la fonction de contrôle hors de l'EDT avant l'annonce ; sur un échec, il se refuse l'ajout hors pile d'annulation, par le code des refus, et rien ne part
- [x] Budget unique de la maison partagée chez l'hôte : 1 Gio et 4 096 contenus, réservé à l'annonce, jamais décompté ; chaque entrée comptée à la réception, un dépassement de l'annonce coupe la connexion
- [x] L'hôte valide avant d'appliquer et ne relaie qu'un contenu validé ; un refus donne un « contenu refusé » (SHA-1, motif) puis un refus de chaque opération qui l'utilise
- [x] Un invité contrôle aussi ce qu'il reçoit ; s'il refuse, il envoie `BYE` avec le motif, garde sa fenêtre et ne se reconnecte pas
- [x] Ouverture au réseau : chaque contenu de la maison (sauf le catalogue reconnu) est contrôlé avec une progression, budget compris ; au premier échec, l'ouverture est refusée avec un tableau (objet, niveau, motif, valeurs mesurées) et un bouton « Copier »
- [x] Dialogue « contenu refusé » qui nomme l'objet, le motif traduit, la valeur mesurée et la limite ; un refus `BUDGET` explique comment récupérer de la marge ; plusieurs refus d'une passe dans un seul dialogue
- [x] Tests dans le harnais : refus par l'émetteur, par l'hôte (création et changement de texture), chez l'invité (hôte qui ne filtre pas), budget épuisé

## Comments

- « Changement de texture » : testé sur la texture du sol (`HomeEnvironment`, groupe `ground`).
- Chez l'invité qui refuse, la fin passe par `closed(Bye.CONTENT_REFUSED)` : le dialogue de fin donne la cause, pas le détail du refus (non journalisé).
- Pendant le contrôle de l'émetteur, seul le changement qui utilise le contenu attend (« retenu » hors de la copie connue, avec ce qui nomme un objet retenu) ; le reste part et les salves des autres s'appliquent. Une valeur distante d'une paire retenue ne va qu'à la copie connue : le changement retenu, envoyé ensuite, passe après elle ; refusé, il lui cède la place (`SyncedHome.withdraw`).
- Interface non testée automatiquement (dialogue « Contenu refusé », progression et tableau du refus d'ouverture) : cases ajoutées à `docs/checklist-manuelle.md`.
- L'invité tient le même budget, pour ce qu'il reçoit et ce qu'il ajoute : un hôte qui ne filtre pas et le dépasse le fait partir avec `CONTENT_REFUSED`.
- Une annonce au-delà des bornes d'un contenu (nombre d'entrées, noms, 64 Mio en tout) est refusée sans demander les octets.
