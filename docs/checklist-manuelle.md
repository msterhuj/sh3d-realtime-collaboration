# Checklist manuelle de l'interface

[English](manual-checklist.md) | Français

Les tests automatisés ne lancent l'interface de Sweet Home 3D que pour le rebranchement des actions, sans 3D ni clavier. Cette checklist la couvre, à passer avant chaque release. Chaque ticket qui touche l'interface y ajoute ses vérifications, dans la section concernée.

## Passes

Une release passe les trois. Chaque passe déroule toutes les vérifications, plus celles qui lui sont propres.

### Deux instances sur une machine

`./gradlew runTwoInstances` : Sweet Home 3D 7.5 (jar), puis `-Psh3d=<exécutable>` pour un Sweet Home 3D 7.6.1 installé. L'une ouvre au réseau, l'autre rejoint `127.0.0.1`.

### Deux machines réelles

Sur un même réseau local, puis par Tailscale.

- [ ] Si le pare-feu de l'hôte demande une autorisation à l'ouverture au réseau, l'accepter suffit pour que l'invité se connecte.
- [ ] Le dialogue des adresses liste l'adresse locale et l'adresse Tailscale (étiquetée) ; l'invité rejoint par chacune.

### Windows avec Java 8

Sweet Home 3D installé par l'installeur Windows 32 bits (Java 8 embarqué), hôte puis invité face à une autre machine.

## Vérifications

### Installation

- [ ] Le `.sh3p` téléchargé depuis une release s'installe par double-clic.

### Rebranchement des actions

- [ ] Au démarrage, le journal de Sweet Home 3D ne contient pas « Rewired origins » (écart du nombre d'origines rebranchées).
- [ ] Annuler et rétablir par le raccourci clavier, le menu Édition, la barre d'outils et les menus contextuels du plan et des meubles : chacun annule ou rétablit une fois ; le libellé « Annuler … » et l'état grisé suivent.
- [ ] Enregistrer, Enregistrer sous, Enregistrer et compresser, Fermer par le menu et leurs raccourcis : comportement inchangé.

### Menu « Session »

- [ ] Le menu « Session » est juste avant Aide, avec « Ouvrir au réseau… », « Rejoindre… », « Quitter la session » ; aucun bouton de session dans la barre d'outils.
- [ ] Après l'ouverture, l'action devient « Fermer au réseau » ; la refermer rend « Ouvrir au réseau… », et un invité ne peut plus rejoindre.
- [ ] Dans une fenêtre d'invité, « Ouvrir au réseau… » est grisé et « Quitter la session » actif ; quitter rend une fenêtre ordinaire.
- [ ] Avec Sweet Home 3D en français, menu et dialogues sont en français ; dans une autre langue que le français, en anglais. Changer la langue dans les préférences renomme les actions.

### Dialogues

- [ ] Ouvrir au réseau : nom prérempli (le dernier, sinon le nom du compte), port 7654 la première fois, puis le dernier port ouvert, y compris après redémarrage.
- [ ] Ouvrir sur un port déjà pris (par exemple celui d'une autre fenêtre ouverte au réseau) : message dans le dialogue rouvert, valeurs conservées.
- [ ] Le dialogue des adresses liste chaque IPv4 non locale en `IP:port` ; « Copier » met l'adresse dans le presse-papiers ; une adresse 100.64/10 porte « Tailscale » ; l'avertissement sur le pare-feu est visible.
- [ ] Rejoindre : la liste propose les 5 dernières adresses, la plus récente en tête ; `127.0.0.1` sans port rejoint le port 7654 ; une adresse invalide rouvre le dialogue avec un message.
- [ ] Rejoindre sa propre maison sur `127.0.0.1` depuis une autre fenêtre : le dialogue « Connexion à … » s'affiche dans la fenêtre d'origine, puis une nouvelle fenêtre s'ouvre avec un dialogue de progression et reçoit les meubles ; un meuble déplacé dans une fenêtre bouge dans l'autre pendant le geste, dans les deux sens.
- [ ] Même chose entre les deux instances de `runTwoInstances`.
- [ ] Rejoindre une adresse sans hôte (port fermé) : aucune fenêtre ne s'ouvre, le dialogue « Rejoindre » se rouvre prérempli avec l'adresse et quoi vérifier. Vers une adresse qui ne répond pas (par exemple `10.255.255.1`), ou un port où écoute un autre service, l'abandon arrive au bout de 10 s.
- [ ] « Annuler » pendant la connexion donne un message sans ouvrir de fenêtre ; « Annuler » pendant la réception de la maison ferme la nouvelle fenêtre avec un message ; la fenêtre d'origine est intacte.
- [ ] Ouvrir au réseau et Rejoindre ont un champ « Mot de passe (facultatif) » masqué, vide à chaque ouverture du dialogue, y compris après redémarrage ; `sh3drealtime.properties` ne contient pas le mot de passe.
- [ ] Hôte avec mot de passe : le bon mot de passe rejoint ; un mot de passe faux ou vide rouvre « Rejoindre » prérempli avec « Mot de passe incorrect » au bout d'environ 1 s, sans ouvrir de fenêtre.
- [ ] Hôte sans mot de passe : rejoindre sans mot de passe fonctionne ; avec un mot de passe, il est refusé comme faux.
- [ ] Version différente (changer `version` dans `ApplicationPlugin.properties` d'une instance de `runTwoInstances`) : aucune fenêtre ne s'ouvre ; le message donne les deux versions du plugin et du format de fichier et l'adresse des releases, texte sélectionnable et copiable.
- [ ] L'hôte ferme au réseau pendant qu'un invité est connecté : l'invité reçoit « L'hôte a fermé la maison partagée ».
- [ ] Couper le réseau de l'invité (Wi-Fi coupé) pendant un déplacement de meuble, continuer à éditer des deux côtés, puis le rétablir dans les 2 min : la session reprend seule, les deux fenêtres ont les modifications des deux côtés, et la copie locale a été écrite à la coupure. « Quitter la session » reste disponible pendant la coupure.
- [ ] Couper le réseau de l'invité plus de 2 min : la session se termine, la copie locale est écrite et la fenêtre reste une maison ordinaire.
- [ ] Couper le réseau de l'invité, fermer puis rouvrir l'hôte au réseau sur le même port, rétablir le réseau : la session de l'invité se termine sans toucher à sa maison.
- [ ] Fermer la fenêtre de l'hôte pendant qu'un invité est connecté : l'invité garde une fenêtre ordinaire et un message l'avertit.

### Contenus refusés

Contenu fautif à importer : un fichier `.obj` qui commence par `<!DOCTYPE x>` (refusé `DOCTYPE`).

- [ ] Ouvrir au réseau une maison qui contient ce meuble : une progression s'affiche, puis l'ouverture est refusée avec un tableau (objet, niveau, motif, valeurs mesurées) ; « Copier » met le tableau dans le presse-papiers (collable dans un tableur) ; le port n'est pas ouvert. Supprimer le meuble, puis l'ouverture réussit.
- [ ] Une maison avec des meubles du catalogue par défaut seulement s'ouvre sans refus ; avec un gros modèle importé (plusieurs dizaines de Mio), la progression avance pendant le contrôle et la fenêtre reste redessinée.
- [ ] En session, importer le meuble fautif, chez l'hôte puis chez un invité : le meuble disparaît aussitôt, un dialogue « Contenu refusé » nomme le meuble et le motif ; l'autre participant ne voit rien. « Annuler » ensuite ne fait rien d'anormal. Le journal de session porte un avertissement par objet retiré.
- [ ] Importer deux meubles fautifs d'un coup (copier-coller) : un seul dialogue les liste.
- [ ] Texte du refus `SIZE` (un modèle de plus de 64 Mio) : la taille mesurée et la limite en Mio ; avec Sweet Home 3D en anglais, en anglais.
- [ ] Le dialogue d'un refus `BUDGET` explique comment récupérer de la marge (non provocable sans 1 Gio de contenus : vérifier le texte dans `Messages*.properties`).

### Copie locale de l'invité

- [ ] À l'arrivée, le titre de la fenêtre de l'invité est `<nom du fichier de l'hôte> <AAAA-MM-JJ HHhMM>` (« Maison partagée » si l'hôte n'a jamais enregistré), le fichier existe dans `Documents/Sweet Home 3D Realtime` (sous Windows, le dossier Documents de l'utilisateur) et figure en tête des maisons récentes ; deux arrivées dans la même minute donnent ` (2)`.
- [ ] Ctrl+S chez l'invité enregistre la copie locale sans dialogue ; « Enregistrer sous » la déplace : la copie suivante va au nouveau chemin.
- [ ] Quitter la session, puis fermer la fenêtre sans enregistrer : la copie locale contient les dernières modifications ; rouverte, c'est une maison ordinaire.
- [ ] Fermer la fenêtre de l'invité (ou quitter Sweet Home 3D) en répondant « Ne pas enregistrer » : la copie locale contient quand même les dernières modifications.
- [ ] Rendre le dossier non inscriptible pendant la session : la maison reste marquée modifiée et l'écriture reprend 5 min après qu'il redevient inscriptible.
- [ ] Après un arrêt forcé de Sweet Home 3D pendant une session, la récupération automatique rouvre la maison de l'invité au nom de sa copie locale, « [Récupéré] », hors session.

### Barre de session

- [ ] Hors session, aucune bande en bas de la fenêtre ; à l'ouverture au réseau, une bande apparaît sous le plan et la vue 3D (pas une barre d'outils déplaçable), avec « Hôte · 1 participant » à gauche et le bouton « Session » à droite ; elle disparaît à la fermeture au réseau.
- [ ] Un invité arrive : chez l'hôte « Hôte · 2 participants » et « Bob est arrivé » au centre, qui s'efface après 10 s ; il part : « Bob est parti ».
- [ ] Chez l'invité : « Invité chez Alice · connecté » à gauche, chemin de la copie locale au centre ; un clic dessus ouvre son dossier dans le gestionnaire de fichiers.
- [ ] Rendre le dossier de la copie non inscriptible, modifier la maison et attendre 5 min : le chemin passe en rouge (infobulle avec la raison) et le bouton devient « Session (1) » ; le rendre inscriptible et attendre 5 min de plus : le chemin redevient normal ; ouvrir la fenêtre « Session » remet le bouton à « Session ».
- [ ] « Fermer au réseau » avec un invité connecté demande confirmation (« 1 invité est connecté… ») ; « Non » laisse la session ouverte ; sans invité, aucune confirmation.
- [ ] « Quitter la session » demande confirmation en nommant le chemin de la copie locale ; « Oui » : la bande disparaît, la fenêtre reste ouverte comme maison ordinaire.
- [ ] Fermer la fenêtre de l'hôte (ou quitter Sweet Home 3D) avec un invité connecté : aucune confirmation de session ; chez l'invité, un dialogue « L'hôte a fermé la maison partagée » donne le chemin de la copie locale, puis la bande disparaît.
- [ ] Couper le réseau de l'invité : le dialogue de fin nomme la perte de connexion et le chemin de la copie locale.
- [ ] Interface en français puis en anglais : textes de la bande traduits.

### Fenêtre « Session »

- [ ] Le bouton « Session » ouvre une fenêtre non modale (le plan reste éditable derrière) ; un second clic ramène la même fenêtre, jamais une deuxième ; chaque fenêtre en session a la sienne.
- [ ] Participants : l'hôte d'abord, marqué « (hôte) » ; sa propre ligne porte « (vous) » ; deux invités nommés « Bob » apparaissent « Bob » et « Bob (2) » chez tous les participants.
- [ ] Sous les participants, le journal de session : ouverture au réseau ou arrivée chez l'hôte, arrivées, départs, écritures de la copie locale, une ligne horodatée chacune ; les avertissements en orange, les erreurs en rouge.
- [ ] « Copier » met tout le journal dans le presse-papiers ; « Ouvrir le dossier » ouvre `Documents/Sweet Home 3D Realtime/Journaux`, qui contient `<nom de la maison> <AAAA-MM-JJ HHhMM>.log` (chez l'invité, le même nom que sa copie locale) avec les mêmes lignes, et qui reste après la session.
- [ ] Chez l'hôte, « Exclure » est grisé tant qu'aucun invité n'est sélectionné, absent chez l'invité. Exclure Bob demande confirmation ; « Oui » : chez Bob, un dialogue dit que l'hôte l'a exclu et donne le chemin de sa copie locale, sa fenêtre reste ouverte comme maison ordinaire, sans reconnexion ; chez l'hôte et les autres invités, « Bob a été exclu » au journal.
- [ ] Bob peut refaire « Rejoindre » après son exclusion.

### Fenêtres de modification

Pour chaque fenêtre (meuble, mur, pièce, polyligne, cote, texte, niveau, boussole, vue 3D) : l'ouvrir chez l'un, changer chez l'autre un champ que la fenêtre montre (position, couleur, hauteur…), puis changer un autre champ dans la fenêtre et valider.

- [ ] Les deux changements restent, chez les deux participants ; pendant que la fenêtre est ouverte, la barre de celui qui l'a ouverte montre derrière elle « Alice modifie aussi … » (sauf pour la vue 3D, qui ne porte pas sur la sélection).
- [ ] Une porte reliée à un mur, déplacée le long du mur par l'autre pendant que sa fenêtre est ouverte : après OK, elle reste à la nouvelle position et reliée au mur.
- [ ] Supprimer chez l'autre l'objet dont la fenêtre est ouverte, puis valider : rien ne réapparaît, aucun autre objet ne change, et la barre avertit « Vos modifications de … sont perdues : Alice l'a supprimé ». Avec « Annuler » au lieu d'OK : une ligne au journal seulement. Pour la fenêtre de niveau (double-clic sur l'onglet), supprimer ce niveau : l'onglet voisin ne prend pas les valeurs saisies.
- [ ] Annuler une fenêtre de modification pendant laquelle l'autre a modifié l'objet : rien ne part.

### Annulation filtrée

- [ ] Bob déplace un meuble, Alice le déplace ailleurs ; Ctrl+Z chez Bob : le meuble reste chez tous là où Alice l'a mis ; la barre de Bob avertit « Rien à annuler » en nommant le meuble et Alice.
- [ ] Bob supprime un mur joint à un autre ; Ctrl+Z chez Bob : le mur revient chez tous avec le même id, joint ; menu Édition, bouton de la barre d'outils et menu contextuel du plan font de même.
- [ ] Bob ajoute un niveau, Alice y dessine un mur ; Ctrl+Z chez Bob : le niveau et le mur restent chez tous.
- [ ] Bob renomme un meuble par sa fenêtre de modification, Alice change sa largeur ; Ctrl+Z chez Bob : le nom revient, la largeur d'Alice reste ; la barre dit « Annulation partielle » (info, sans compteur). Une annulation complète ne dit rien.

### Signalements

- [ ] Chaque signalement de la barre porte l'icône de son niveau (info, avertissement, erreur) ; une info s'efface après 10 s ; un avertissement reste jusqu'au signalement suivant ou jusqu'à l'ouverture de la fenêtre « Session ».
- [ ] Le bouton « Session (n) » compte les avertissements et erreurs arrivés fenêtre fermée, jamais les infos (arrivées, départs, exclusions) ; ouvrir la fenêtre le remet à « Session ».
- [ ] Un clic sur le signalement ouvre la fenêtre « Session » sur sa ligne du journal.
- [ ] Bob glisse longuement un meuble pendant qu'Alice le supprime : un seul avertissement chez Bob, « Votre modification de … est perdue : en conflit avec une suppression par Alice » ; chez Alice (hôte), une seule ligne « … de Bob refusée » au journal, rien dans la barre.
- [ ] Alice part puis Bob reçoit un signalement sur ce qu'elle a fait (annulation sans effet) : il la nomme encore « Alice » (ou « Alice (2) » si c'était son nom désambiguïsé).
- [ ] Invité coupé puis reconnecté : info « Reconnecté. Vos actions précédentes ne peuvent plus être annulées. » ; après une empreinte divergente, avertissement « Écart avec l'hôte : maison resynchronisée… ».
- [ ] Chez l'hôte, un invité trop lent est coupé : info « Bob coupé : trop lent, il se reconnecte ».
- [ ] Aucun dialogue pendant l'édition, sauf un contenu refusé (son propre ajout défait) et la fin de session.
