# Les contenus sont filtrés à l'émission et chez l'hôte ; un refus chez l'invité termine sa session

Les contrôles des contenus reçus (DOCTYPE, références hors de l'unité de transfert, bornes de ressources) sont déterministes : ils reposent sur des bornes fixes, et tous les participants ont la même version du plugin. Seuls l'émetteur et l'hôte filtrent :
- l'émetteur contrôle avant d'envoyer et annule son propre ajout s'il échoue ;
- l'hôte contrôle les contenus des invités ainsi que toute sa maison avant de l'ouvrir au réseau, et tient un budget unique pour la maison partagée ;
- un contenu refusé par l'hôte entraîne un refus de chaque opération qui l'utilise.

Un invité contrôle aussi tout ce qu'il reçoit, par sécurité. Mais s'il refuse un contenu, c'est que l'hôte est modifié ou que l'environnement diffère. Il quitte alors la session au lieu d'afficher un remplaçant.

Pourquoi : un invité n'a pas le droit de refuser une opération, puisque l'ordre de l'hôte fait foi ([ADR 0002](0002-hote-ordonne-derniere-ecriture-gagne.md)). Filtrer en amont garantit qu'un hôte honnête n'envoie que des contenus que tout invité accepte. Aucun participant ne voit donc jamais d'objet dégradé.

## Considered Options

- Remplaçant chez l'invité (boîte, meuble sans modèle) : écarté. L'empreinte devrait faire semblant d'avoir le SHA-1 annoncé, la copie locale enregistrerait la boîte, et les écritures suivantes porteraient sur un objet faux.
- Ouvrir au réseau une maison qui contient un contenu fautif, en le retirant ou en le remplaçant chez les invités : écarté pour la même divergence. L'ouverture est refusée, avec la liste des objets en cause.
- Budget par invité chez l'hôte : écarté. Un invité arrivé en cours de session pourrait refuser un contenu que l'hôte a accepté, et 5 invités pourraient faire monter la mémoire de l'hôte jusqu'à 5 Gio.

## Consequences

- L'hôte n'applique une opération qui utilise un contenu qu'une fois ce contenu validé, et un invité n'applique une salve qu'une fois validés les contenus qu'elle utilise. Les modifications attendent la fin du transfert.
- Un vandale peut épuiser le budget de la maison pour tout le monde. Y répondre revient à exclure un participant.
