# Détecter les changements par comparaison au dernier état connu

Le plugin ne traduit pas les événements de Sweet Home 3D en opérations. Un événement ne fait que marquer l'objet comme touché. Au moment de l'envoi d'une salve, chaque objet touché est comparé, groupe de propriétés par groupe, à sa dernière copie connue, au moyen de la table de propriétés. Les propriétés du `Home` sont comparées à chaque envoi.

Pourquoi : les événements de SH3D ne reflètent pas fidèlement le modèle.
- Des setters modifient sans rien émettre (`boundToWall`, élévation des polylignes, `print`). `setModelTransformations` émet le mauvais événement.
- Les propriétés du `Home` ne sont observables que si l'on connaît leur nom.
- Les gestes passent par des états intermédiaires incohérents (`Wall.move`).
- Un regroupement de meubles se présente comme une suppression suivie d'un ajout.

La comparaison couvre tous ces cas d'un seul mécanisme, sans un détecteur par cas.

## Considered Options

- Un événement → une opération, avec des détecteurs pour chaque mutation silencieuse : écarté. Une liste à tenir à jour à chaque version de SH3D, et un oubli diverge sans bruit.
- Écouter les `UndoableEdit` : écarté. Les modifications sans annulation (caméras mémorisées, chemin vidéo, réglages) et les gestes en cours (tracé, glissement), qui doivent être diffusés en continu, n'en produisent pas.

## Consequences

- Une copie des valeurs synchronisées de chaque objet est gardée en mémoire. Elle se calcule avec la même table que l'empreinte.
- Lorsqu'on applique une salve distante, on envoie d'abord les modifications locales en attente. Ensuite, la copie connue des objets touchés pendant l'application est remise à jour sans rien envoyer. C'est ainsi que les cascades locales de SH3D sont absorbées.
