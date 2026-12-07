# 06: Créations, suppressions et refus

**What to build:** ajouter et supprimer des meubles se synchronise ; une suppression l'emporte sur une modification concurrente ; l'hôte n'écarte jamais une opération en silence et l'émetteur s'aligne sur l'état qui fait foi. Spec : [../../sync-temps-reel/spec.md](../../sync-temps-reel/spec.md), modules 3, 5 et 6 ; [ADR 0002](../../../docs/adr/0002-hote-ordonne-derniere-ecriture-gagne.md) ; [ticket 03 de la carte](../../sync-temps-reel/issues/03-protocole.md).

**Blocked by:** 03

**Status:** ready-for-agent

- [ ] Création portant la classe (liste fermée), les champs de création et tous les groupes ; appliquée avec le même code qu'une modification ; index porté et ramené dans les bornes
- [ ] Suppression par id ; sans effet sur un objet absent ; une suppression reçue s'applique toujours et purge les écritures en attente de l'objet
- [ ] Ordre d'application d'une salve : envoi local en attente, créations, groupes, suppressions
- [ ] Une opération que l'hôte n'applique pas reçoit un refus portant les valeurs du groupe qui font foi, ou l'absence de l'objet ; l'émetteur s'y aligne
- [ ] Une création d'un id déjà présent reçoit un refus ; l'émetteur retire son doublon
- [ ] Tests dans le harnais : ajout et suppression concurrents, déplacement d'un meuble supprimé ailleurs, id en double ; empreintes égales à la fin
