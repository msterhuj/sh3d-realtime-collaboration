# 15: Annulation filtrée par dernier écrivain

**What to build:** Ctrl+Z (et rétablir) ne défait que ses propres modifications que personne n'a réécrites depuis, chez l'hôte comme chez l'invité, et l'annulation est diffusée. Spec : [../../sync-temps-reel/spec.md](../../sync-temps-reel/spec.md), module 9 ; [ADR 0006](../../../docs/adr/0006-annulation-filtree-par-dernier-ecrivain.md) ; [ticket 08 de la carte](../../sync-temps-reel/issues/08-annuler-cas-limites.md).

**Blocked by:** 08, 10, 14

**Status:** ready-for-agent

- [x] Marqueur « moi / un autre » par paire (objet, groupe) et par existence : écriture locale → moi ; opération reçue, refus, état complet → un autre
- [x] « Avant » envoie la salve locale en attente ; SH3D annule tel quel ; « après » ne garde une nouvelle valeur (ou une existence) que si le dernier écrivain est « moi », sinon remet la valeur connue sans envoi ; le reste part comme une modification locale
- [x] Un conteneur (niveau, groupe de meubles) dont un élément a « un autre » pour dernier écrivain compte comme écrit par un autre
- [x] Références disparues nettoyées localement : jonction vers un absent → `null` ; objet dont le niveau ou le conteneur est absent → retiré
- [x] Annuler sa propre suppression recrée l'objet avec le même id
- [x] Le résultat (complet, partiel, sans effet) est exposé pour les signalements et journalisé
- [x] Tests dans le harnais : annuler le déplacement d'un meuble supprimé ailleurs (aucun effet) ; annuler la suppression d'un mur dont un voisin a bougé (le voisin garde son extrémité) ; annuler sur une valeur écrasée par un autre (elle reste) ; annuler l'ajout d'un niveau garni par un autre (le niveau reste) ; annuler une modification par fenêtre

## Comments

- Le résultat est rendu par `Host.undone()` / `Guest.undone()` (`UndoOutcome` : effet + objets laissés tels quels avec leur auteur) et journalisé par `RealtimePlugin.undone` (info, avertissement si sans effet) ; les niveaux de signalement (barre, rien si complète) restent au ticket 21.
- Le déplacement d'un meuble entre groupes (paire « conteneur ») est filtré comme les autres paires : un meuble qu'un autre a mis dans un groupe y reste. SH3D, en défaisant un regroupement, remet ce meuble au niveau supérieur sans le sortir de l'autre groupe ; le filtre retire ce doublon.
- Auteur d'une cascade dans un bloc de salves de plusieurs auteurs : celui de la dernière salve du bloc (le marqueur « un autre » reste exact, le nom peut ne pas l'être).
- Annuler l'ajout d'un objet supprimé ailleurs ne produit aucun événement : « sans effet » sans objet nommé.
- Vérification manuelle dans le vrai Sweet Home 3D : voir docs/checklist-manuelle.md, « Annulation filtrée ».
