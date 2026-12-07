# Checklist manuelle de l'interface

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
- [ ] Rejoindre sa propre maison sur `127.0.0.1` depuis une autre fenêtre : une nouvelle fenêtre s'ouvre avec un dialogue de progression, puis reçoit les meubles ; un meuble déplacé dans une fenêtre bouge dans l'autre pendant le geste, dans les deux sens.
- [ ] Même chose entre les deux instances de `runTwoInstances`.
- [ ] Rejoindre une adresse sans hôte (port fermé) : la nouvelle fenêtre se ferme, le dialogue « Rejoindre » se rouvre prérempli avec l'adresse et quoi vérifier. Vers une adresse qui ne répond pas (par exemple `10.255.255.1`), l'abandon arrive au bout de 10 s.
- [ ] « Annuler » pendant la progression ferme la nouvelle fenêtre avec un message ; la fenêtre d'origine est intacte.
- [ ] Fermer la fenêtre de l'hôte pendant qu'un invité est connecté : l'invité garde une fenêtre ordinaire et un message l'avertit.

### Barre de session

_À compléter._

### Fenêtre « Session »

_À compléter._

### Signalements

_À compléter._
