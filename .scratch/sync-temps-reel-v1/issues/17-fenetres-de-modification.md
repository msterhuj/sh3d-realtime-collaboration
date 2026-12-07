# 17: Fenêtres de modification

**What to build:** valider une fenêtre de modification n'écrase plus ce qu'un autre a changé pendant qu'elle était ouverte sur les champs que l'utilisateur n'a pas touchés, et applique ceux qu'il a touchés ; la règle vaut pour toute fenêtre modale. Spec : [../../sync-temps-reel/spec.md](../../sync-temps-reel/spec.md), modules 2 et 9 ; [ADR 0008](../../../docs/adr/0008-fusion-a-trois-a-la-fermeture-des-fenetres.md) ; [ticket 10 de la carte](../../sync-temps-reel/issues/10-fenetres-modification-valeurs-perimees.md).

**Blocked by:** 08, 10

**Status:** ready-for-agent

- [ ] Mode fenêtre : une fenêtre modale est affichée, testé à chaque salve et avant d'appliquer une valeur distante (simulable dans le harnais)
- [ ] Pendant ce mode, la première valeur distante qui touche une paire (objet, groupe) fait mémoriser la valeur connue de la paire avant d'être appliquée
- [ ] À la première comparaison après la fermeture, un groupe modifié localement et égal à sa valeur mémorisée reprend la valeur connue, sans envoi et sans changer le dernier écrivain ; la mémoire est vidée
- [ ] Un objet supprimé à distance pendant que sa fenêtre est ouverte : l'écriture sur l'objet détaché est ignorée, et ce cas est exposé pour les signalements
- [ ] Tests dans le harnais sur les neuf contrôleurs (meuble, mur, pièce, polyligne, cote, niveau, boussole, vue 3D, texte) : valeurs distantes gardées, modifications de l'utilisateur appliquées ; objet supprimé pendant la fenêtre, fenêtre de niveau comprise
