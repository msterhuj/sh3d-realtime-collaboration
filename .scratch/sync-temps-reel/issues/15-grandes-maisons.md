# Tenue des grandes maisons

Type: research
Status: claimed
Blocked by:

## Question

La synchronisation tient-elle sur une grande maison avec le tas le plus petit (640 Mio sous Windows 32 bits, [docs/research/bornes-ressources.md](../../../docs/research/bornes-ressources.md) §1.5) ? Mesurer, sur les maisons de la galerie et sur une maison plus grande construite pour l'occasion, avec le jar SH3D 7.5 :

- le nombre d'objets par classe et la taille estimée de l'état complet envoyé à l'arrivée par le codec (hors contenus, [ADR 0009](../../../docs/adr/0009-etat-complet-par-le-codec-et-reconnexion-par-fusion.md)) ;
- la mémoire de la copie connue et le coût d'une comparaison complète ([ADR 0005](../../../docs/adr/0005-detection-par-comparaison.md)) : à chaque salve pour les propriétés du `Home`, au dépôt d'une sélection de centaines d'objets ;
- le coût de l'empreinte de tout l'état toutes les 10 s ([ticket 03](03-protocole.md)) ;
- le débit d'un mouvement continu de nombreux objets (salves de 30 ms).

Quelle taille de maison fait céder l'une de ces mesures, et que faut-il changer à la conception si une maison réaliste l'atteint ?
