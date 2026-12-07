# 15: Annulation filtrée par dernier écrivain

**What to build:** Ctrl+Z (et rétablir) ne défait que ses propres modifications que personne n'a réécrites depuis, chez l'hôte comme chez l'invité, et l'annulation est diffusée. Spec : [../../sync-temps-reel/spec.md](../../sync-temps-reel/spec.md), module 9 ; [ADR 0006](../../../docs/adr/0006-annulation-filtree-par-dernier-ecrivain.md) ; [ticket 08 de la carte](../../sync-temps-reel/issues/08-annuler-cas-limites.md).

**Blocked by:** 08, 10, 14

**Status:** ready-for-agent

- [ ] Marqueur « moi / un autre » par paire (objet, groupe) et par existence : écriture locale → moi ; opération reçue, refus, état complet → un autre
- [ ] « Avant » envoie la salve locale en attente ; SH3D annule tel quel ; « après » ne garde une nouvelle valeur (ou une existence) que si le dernier écrivain est « moi », sinon remet la valeur connue sans envoi ; le reste part comme une modification locale
- [ ] Un conteneur (niveau, groupe de meubles) dont un élément a « un autre » pour dernier écrivain compte comme écrit par un autre
- [ ] Références disparues nettoyées localement : jonction vers un absent → `null` ; objet dont le niveau ou le conteneur est absent → retiré
- [ ] Annuler sa propre suppression recrée l'objet avec le même id
- [ ] Le résultat (complet, partiel, sans effet) est exposé pour les signalements et journalisé
- [ ] Tests dans le harnais : annuler le déplacement d'un meuble supprimé ailleurs (aucun effet) ; annuler la suppression d'un mur dont un voisin a bougé (le voisin garde son extrémité) ; annuler sur une valeur écrasée par un autre (elle reste) ; annuler l'ajout d'un niveau garni par un autre (le niveau reste) ; annuler une modification par fenêtre
