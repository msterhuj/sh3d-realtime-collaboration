# Cas limites d'annuler/refaire

Type: grilling
Status: resolved
Blocked by: 01, 05

## Question

Que doit faire Ctrl+Z quand l'objet concerné a été modifié ou supprimé entre-temps par un autre participant (annuler un déplacement d'un meuble supprimé ailleurs, annuler la suppression d'un mur dont un voisin a bougé, annuler sur une valeur écrasée par un autre) ?

## Answer

Règle : [ADR 0006](../../../docs/adr/0006-annulation-filtree-par-dernier-ecrivain.md). Faits lus dans les sources 7.6.1 (`viewcontroller/`) :
- l'annulation d'une fenêtre de modification réécrit tous ses champs en valeurs absolues (`ModifiedPieceOfFurniture.reset`) ;
- un déplacement de meuble s'annule en relatif ;
- annuler une suppression remet les mêmes instances, leur niveau et les jonctions des voisins (`doAddWalls`), sans contrôle ;
- annuler un ajout de niveau appelle `Home.deleteLevel`, qui supprime son contenu ;
- un mur n'est joint que si la jonction est réciproque ;
- Ctrl+Z, le menu, la barre d'outils et les menus contextuels partagent l'action `ActionType.UNDO`.

- **Filtre par dernier écrivain** : SH3D annule et rétablit tel quel. Ensuite, chaque paire (objet, groupe de propriétés) modifiée, ainsi que l'existence de l'objet, ne garde la nouvelle valeur que si le participant en est le dernier écrivain. Sinon, la valeur connue est remise sans envoi. La même règle vaut pour annuler et rétablir, chez l'hôte comme chez l'invité. Le filtre est posé en enveloppant les actions `UNDO` et `REDO` partagées.
- **Marqueur** « moi / un autre », par paire et par existence :
  - une écriture locale donne « moi », qui reste tant que l'écriture est en attente ;
  - une opération reçue donne « un autre » ;
  - un refus donne « un autre » ;
  - un état complet (arrivée, reconnexion, empreinte divergente) met tout à « un autre ».
- **Conteneurs** : un niveau ou un groupe de meubles dont un élément a pour dernier écrivain un autre participant compte lui-même comme écrit par un autre. L'annulation ne le supprime donc pas.
- **Annuler sa propre suppression** : recréation avec le même id, que l'hôte accepte après une suppression. Une création d'un id déjà présent reçoit un refus portant l'état qui fait foi, et l'émetteur retire son doublon.
- **Références disparues** : juste après l'annulation, la règle de l'hôte s'applique localement. Une jonction vers un objet absent devient `null`. Un objet dont le niveau ou le conteneur est absent est retiré.
- **Pile d'annulation** : intacte. Une annulation qui vise un objet supprimé ailleurs ne modifie qu'une instance détachée : elle n'a pas d'effet et consomme un Ctrl+Z.
- **Annulation partielle** acceptée (jonction de mur d'un seul côté, par exemple). Elle est silencieuse et seulement journalisée ; le retour à l'utilisateur relève de l'UX du plugin.
- **Cas du ticket** :
  - annuler le déplacement d'un meuble supprimé ailleurs : aucun effet ;
  - annuler la suppression d'un mur dont un voisin a bougé : le mur revient, et le voisin garde sa nouvelle extrémité ;
  - annuler sur une valeur écrasée par un autre : la valeur de l'autre reste.
- **Ticket 10** : l'annulation d'une fenêtre de modification est couverte ici. Le clic sur OK reste à traiter.
