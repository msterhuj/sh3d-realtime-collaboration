# Tenue des grandes maisons

Type: research
Status: resolved
Blocked by:

## Question

La synchronisation tient-elle sur une grande maison avec le tas le plus petit (640 Mio sous Windows 32 bits, [docs/research/bornes-ressources.md](../../../docs/research/bornes-ressources.md) §1.5) ? Mesurer, sur les maisons de la galerie et sur une maison plus grande construite pour l'occasion, avec le jar SH3D 7.5 :

- le nombre d'objets par classe et la taille estimée de l'état complet envoyé à l'arrivée par le codec (hors contenus, [ADR 0009](../../../docs/adr/0009-etat-complet-par-le-codec-et-reconnexion-par-fusion.md)) ;
- la mémoire de la copie connue et le coût d'une comparaison complète ([ADR 0005](../../../docs/adr/0005-detection-par-comparaison.md)) : à chaque salve pour les propriétés du `Home`, au dépôt d'une sélection de centaines d'objets ;
- le coût de l'empreinte de tout l'état toutes les 10 s ([ticket 03](03-protocole.md)) ;
- le débit d'un mouvement continu de nombreux objets (salves de 30 ms).

Quelle taille de maison fait céder l'une de ces mesures, et que faut-il changer à la conception si une maison réaliste l'atteint ?

## Answer

Voir [docs/research/grandes-maisons.md](../../../docs/research/grandes-maisons.md) (branche `research/grandes-maisons`, commit `7e8d778`).

- **SH3D cède avant la synchronisation** (mesuré, 640 Mio, vues réelles) :
  - une maison du type `AlpsHotel` empilée tient à 6 650 objets, échoue (`OutOfMemoryError`) pendant un déplacement de masse à 9 314 objets et ne s'ouvre plus à 13 302 objets, avec ou sans plugin ;
  - les déplacements de masse sont lents bien avant : 0,6 à 4,8 ms par meuble déplacé, parce que le tableau des meubles retrie tout à chaque événement.

  La galerie ne dépasse pas 1 332 objets.
- **Le plugin pèse peu à ce plafond** (13 302 objets) :
  - copie connue : 14 Mio ;
  - état complet : 5,8 Mo (1 Mo compressé), encodé en 136 ms ;
  - comparaison complète : 28 ms ;
  - empreinte : 48 ms toutes les 10 s ;
  - propriétés du `Home` : 5 µs par salve ;
  - dépôt de 300 objets : 0,6 ms.

  La trame de 64 Mio ne serait atteinte que vers 150 000 objets. Le réseau n'est jamais limitant, puisque SH3D impose la cadence.
- **Rien ne change** dans les ADR ni dans le protocole.
- **Précisions d'implémentation** pour la spec :
  1. L'index du groupe « conteneur » est lu dans une table construite une fois par passe, jamais par `indexOf` sur chaque meuble, sinon la comparaison devient quadratique (mesuré).
  2. Le récepteur, chez l'invité comme chez l'hôte, applique d'un bloc toutes les salves en attente : la dernière valeur par (objet, groupe), dans l'ordre des `seq`, puis les acquittements de chacun. Sinon un récepteur plus lent que l'émetteur prend du retard pendant un déplacement de masse, jusqu'à ce que la file d'écriture bornée le coupe.
  3. Option, seulement si des maisons de plusieurs milliers d'objets comptent : construire le `Home` de l'arrivée avant de le montrer. Créer les objets dans une fenêtre ouverte coûte environ 4 s d'EDT à 6 650 objets, contre 0,6 s pour la galerie. Cela toucherait l'ordre « fenêtre, puis dialogue de progression » du ticket 09.
- **Non exécutés** : Java 8, Windows 32 bits, maisons réelles de plusieurs milliers d'objets, déplacements de murs et de pièces dans SH3D réel.
- **Pour le ticket 17** : faut-il prévenir un invité dont le tas risque de ne pas suffire ? Aucun seuil n'est fiable, car le coût par objet dépend des modèles.
