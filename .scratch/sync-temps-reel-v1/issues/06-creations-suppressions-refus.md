# 06: Créations, suppressions et refus

**What to build:** ajouter et supprimer des meubles se synchronise ; une suppression l'emporte sur une modification concurrente ; l'hôte n'écarte jamais une opération en silence et l'émetteur s'aligne sur l'état qui fait foi. Spec : [../../sync-temps-reel/spec.md](../../sync-temps-reel/spec.md), modules 3, 5 et 6 ; [ADR 0002](../../../docs/adr/0002-hote-ordonne-derniere-ecriture-gagne.md) ; [ticket 03 de la carte](../../sync-temps-reel/issues/03-protocole.md).

**Blocked by:** 03

**Status:** ready-for-agent

- [x] Création portant la classe (liste fermée), les champs de création et tous les groupes ; appliquée avec le même code qu'une modification ; index porté et ramené dans les bornes
- [x] Suppression par id ; sans effet sur un objet absent ; une suppression reçue s'applique toujours et purge les écritures en attente de l'objet
- [x] Ordre d'application d'une salve : envoi local en attente, créations, groupes, suppressions
- [x] Une opération que l'hôte n'applique pas reçoit un refus portant les valeurs du groupe qui font foi, ou l'absence de l'objet ; l'émetteur s'y aligne
- [x] Une création d'un id déjà présent reçoit un refus ; l'émetteur retire son doublon
- [x] Tests dans le harnais : ajout et suppression concurrents, déplacement d'un meuble supprimé ailleurs, id en double ; empreintes égales à la fin

## Comments

- Une suppression reçue est ignorée tant qu'une création locale du même id est en attente : l'hôte ordonne cette création après la suppression (annuler sa suppression pendant qu'une autre suppression du même objet circule).
- Refus portant les valeurs d'un groupe : appliqué par l'invité (sauf paire réécrite depuis), mais l'hôte n'en produit pas encore ; il refusera ainsi les niveaux et conteneurs inconnus (tickets 07 et 10). Une modification sur un objet d'une autre classe reçoit l'objet entier.
- Un objet ajouté localement avec l'id d'un objet connu remplace celui-ci localement et part en création ; l'hôte le refuse si l'id y est encore présent.
