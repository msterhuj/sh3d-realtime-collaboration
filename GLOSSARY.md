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
La participation d'une fenêtre Sweet Home 3D à une maison partagée, de l'arrivée au départ du participant ; elle survit aux reconnexions.
_Avoid_ : connexion, partie

**État complet** :
Toute la maison partagée telle que l'hôte la tient à un instant de son ordre, envoyée à un invité qui arrive ou se reconnecte.
_Avoid_ : snapshot, état initial

**Reconnexion** :
Le retour automatique d'un invité dans sa session après une coupure : il reçoit un nouvel état complet.
_Avoid_ : reprise, resync

**Opération** :
Un changement atomique de la maison partagée émis par un participant.
_Avoid_ : patch, delta, événement

**Contenu** :
Un fichier que la maison partagée référence et qui voyage avec elle : modèle 3D, texture, icône, image de fond.
_Avoid_ : asset, ressource

**Pièce** :
Une pièce du plan au sens de Sweet Home 3D (Room), jamais un espace de collaboration.

**Copie locale** :
Le `.sh3d` de la fenêtre d'un invité : écrit pendant la session, il lui reste ensuite comme une maison ordinaire. Il ne fait jamais foi.
_Avoid_ : sauvegarde, backup

**Groupe de propriétés** :
Les propriétés d'un objet qu'une même intention de l'utilisateur modifie ensemble et qui ne s'appliquent qu'en bloc (ex. la position d'un meuble, une extrémité de mur, la couleur ou la texture d'un sol) ; c'est l'unité de la dernière écriture gagnante.
_Avoid_ : champ, attribut

**Acquittement** :
La rediffusion par l'hôte d'une opération à son propre émetteur, qui lui confirme sa place dans l'ordre de l'hôte.
_Avoid_ : ack, confirmation

**Écriture en attente** :
Une modification qu'un invité a appliquée chez lui et que l'hôte n'a pas encore acquittée ; tant qu'elle attend, les valeurs distantes du même groupe de propriétés de l'objet sont ignorées.
_Avoid_ : pending, modification locale

**Refus** :
L'acquittement d'une opération que l'hôte n'a pas appliquée ; il porte l'état qui fait foi pour que l'émetteur s'y aligne.
_Avoid_ : rejet, nack, erreur

**Fenêtre de modification** :
La boîte de dialogue modale de Sweet Home 3D qui modifie les objets sélectionnés (meuble, mur, pièce, niveau…). Au clic sur OK, elle réécrit tous les champs qu'elle a lus à son ouverture.
_Avoid_ : dialogue, popup, formulaire

**Annulation** :
Le Ctrl+Z d'un participant. Il ne défait que ses propres modifications que personne n'a réécrites depuis.
_Avoid_ : undo, retour arrière

**Exclusion** :
La fin, décidée par l'hôte, de la session d'un invité ; l'invité garde sa fenêtre et sa copie locale, et peut refaire « Rejoindre ».
_Avoid_ : ban, kick, expulsion

**Barre de session** :
La bande en bas d'une fenêtre en session qui montre le rôle du participant, l'état de connexion et la copie locale.
_Avoid_ : barre d'état, status bar

**Journal de session** :
La suite horodatée des événements d'une session (arrivées, départs, coupures, refus, écritures de la copie locale), montrée au participant et conservée après la session.
_Avoid_ : log, console, historique

**Signalement** :
Un événement de session montré au participant pendant qu'il édite, dans la barre de session ou dans un dialogue, en plus du journal de session.
_Avoid_ : notification, alerte, toast
