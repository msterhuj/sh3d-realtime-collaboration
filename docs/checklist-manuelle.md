# Checklist manuelle de l'interface

Les tests automatisés ne lancent jamais l'interface de Sweet Home 3D. Cette checklist la couvre, à passer avant chaque release. Chaque ticket qui touche l'interface y ajoute ses vérifications, dans la section concernée.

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

### Menu « Session »

_À compléter._

### Dialogues

_À compléter._

### Barre de session

_À compléter._

### Fenêtre « Session »

_À compléter._

### Signalements

_À compléter._
