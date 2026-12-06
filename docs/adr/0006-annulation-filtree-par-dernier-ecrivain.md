# Une annulation n'écrit que là où le participant est le dernier à avoir écrit

L'annulation et le rétablissement de Sweet Home 3D s'exécutent tels quels. Juste après, le plugin compare les objets touchés à leur dernière copie connue ([ADR 0005](0005-detection-par-comparaison.md)). Pour chaque groupe de propriétés modifié, et pour l'existence de l'objet, il ne garde la nouvelle valeur que si le dernier à avoir écrit est ce participant. Sinon, il remet la valeur connue sans rien envoyer. Le reste est diffusé comme toute modification locale.

Pourquoi : les annulations de SH3D ne connaissent pas les autres participants.
- L'annulation d'une fenêtre de modification réécrit en valeurs absolues tous les champs de la fenêtre, y compris ceux que l'utilisateur n'avait pas touchés.
- L'annulation d'une suppression remet les mêmes instances, ainsi que les jonctions des murs voisins, sans vérifier qu'ils sont encore dans la maison.
- L'annulation d'un ajout de niveau supprime tout ce qui se trouve sur ce niveau.

Sans filtre, Ctrl+Z défait le travail des autres. Le filtre applique le cadrage : on n'annule que ses propres actions.

## Considered Options

- Annulation telle quelle, la dernière écriture gagnant (façon Figma) : écartée. Elle efface les renommages des autres, ressuscite des objets supprimés ailleurs et vide un niveau garni par d'autres.
- Refuser toute l'annulation au moindre conflit : écartée. Soit la pile reste bloquée sur ce pas, soit elle le saute sans le dire.

## Consequences

- Le plugin tient un marqueur « moi / un autre » par paire (objet, groupe) et par existence d'objet, à côté de la copie connue.
- Un conteneur (niveau, groupe de meubles) dont un élément contenu a pour dernier écrivain un autre participant compte lui-même comme écrit par un autre : l'annulation ne le supprime pas.
- Une annulation peut ne s'appliquer qu'en partie (jonction de mur d'un seul côté, par exemple). C'est accepté.
- Après un état complet (arrivée, reconnexion, empreinte divergente), tout est marqué « un autre » : les annulations antérieures ne font plus rien.
- Le filtre encadre les actions `UNDO` et `REDO`. Les menus, la barre d'outils et les menus contextuels gardent l'action reçue à leur construction. Le plugin les rebranche donc après la construction de la fenêtre : il remplace l'action dans l'`ActionMap`, puis réaffecte chaque bouton qui portait l'originale ([docs/research/interception-actions.md](../research/interception-actions.md)). « Avant » envoie la salve locale en attente, pour qu'« après » ne compare que les effets de l'annulation. Le nombre d'origines rebranchées est vérifié à chaque version de SH3D visée.
