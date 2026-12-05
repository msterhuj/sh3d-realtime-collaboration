# Sweet Home 3D Realtime

Édition simultanée d'un même plan Sweet Home 3D par plusieurs personnes, depuis leur propre Sweet Home 3D.

## Language

**Maison partagée** :
Le plan qu'un hôte a ouvert au réseau pour que d'autres l'éditent en même temps que lui.
_Avoid_ : room, projet, salon

**Hôte** :
Le participant qui possède le fichier `.sh3d` et l'a ouvert au réseau ; sa version de la maison partagée fait foi.
_Avoid_ : serveur, propriétaire, admin

**Invité** :
Un participant qui a rejoint la maison partagée d'un hôte et n'en possède pas le fichier.
_Avoid_ : client, pair

**Participant** :
Une personne qui édite la maison partagée, hôte ou invité.
_Avoid_ : utilisateur, collaborateur

**Session** :
La connexion d'une fenêtre Sweet Home 3D à une maison partagée, de l'arrivée au départ du participant.
_Avoid_ : connexion, partie

**Opération** :
Un changement atomique de la maison partagée émis par un participant.
_Avoid_ : patch, delta, événement

**Pièce** :
Une pièce du plan au sens de Sweet Home 3D (Room), jamais un espace de collaboration.

**Copie locale** :
Le `.sh3d` qu'un invité conserve de la maison partagée ; il n'est plus relié à la session.
_Avoid_ : sauvegarde, backup
