# Conflits : l'hôte ordonne, la dernière écriture gagne par groupe de propriétés

L'hôte applique toutes les opérations dans l'ordre où il les reçoit ; cet ordre est la vérité. Deux modifications concurrentes du même groupe de propriétés (ex. une extrémité d'un mur avec sa jonction, ou position et angle d'un meuble) : la dernière appliquée par l'hôte gagne, en bloc, pour éviter des géométries mi-l'une mi-l'autre. Une suppression gagne contre une modification concurrente.

## Considered Options

- OT ou CRDT : écartés. Ils servent la fusion d'éditions faites hors ligne ou sans autorité centrale ; ici il n'y a pas d'édition hors ligne longue et l'hôte fournit un ordre total gratuitement.

## Consequences

- Un invité applique ses propres modifications immédiatement, sans attendre l'hôte ; le protocole doit garantir qu'il converge quand l'hôte a tranché autrement.
