# 17: Fenêtres de modification

**What to build:** valider une fenêtre de modification n'écrase plus ce qu'un autre a changé pendant qu'elle était ouverte sur les champs que l'utilisateur n'a pas touchés, et applique ceux qu'il a touchés ; la règle vaut pour toute fenêtre modale. Spec : [../../sync-temps-reel/spec.md](../../sync-temps-reel/spec.md), modules 2 et 9 ; [ADR 0008](../../../docs/adr/0008-fusion-a-trois-a-la-fermeture-des-fenetres.md) ; [ticket 10 de la carte](../../sync-temps-reel/issues/10-fenetres-modification-valeurs-perimees.md).

**Blocked by:** 08, 10

**Status:** ready-for-agent

- [x] Mode fenêtre : une fenêtre modale est affichée, testé à chaque salve et avant d'appliquer une valeur distante (simulable dans le harnais)
- [x] Pendant ce mode, la première valeur distante qui touche une paire (objet, groupe) fait mémoriser la valeur connue de la paire avant d'être appliquée
- [x] À la première comparaison après la fermeture, un groupe modifié localement et égal à sa valeur mémorisée reprend la valeur connue, sans envoi et sans changer le dernier écrivain ; la mémoire est vidée
- [x] Un objet supprimé à distance pendant que sa fenêtre est ouverte : l'écriture sur l'objet détaché est ignorée, et ce cas est exposé pour les signalements
- [x] Tests dans le harnais sur les neuf contrôleurs (meuble, mur, pièce, polyligne, cote, niveau, boussole, vue 3D, texte) : valeurs distantes gardées, modifications de l'utilisateur appliquées ; objet supprimé pendant la fenêtre, fenêtre de niveau comprise

## Comments

- Mode fenêtre : `SyncedHome.ModalWindows` (sondé à chaque collecte et au début de chaque application), que `Host.Listener` et `Guest.Listener` étendent ; le plugin le sonde par `Window.getWindows()` (une `Dialog` modale affichée, n'importe laquelle). Le dialogue de progression de l'arrivée compte aussi : sans effet, rien n'est modifié localement pendant qu'il est ouvert.
- La règle s'applique à chaque comparaison tant que la mémoire n'est pas vide, et la mémoire est vidée à la première collecte où aucune fenêtre modale n'est affichée.
- Une porte reliée à un mur que la fenêtre remet à sa position d'ouverture est déliée en silence par SH3D : quand un groupe est remis à sa valeur connue, les groupes « remis par les autres » (`boundToWall`) le sont aussi.
- Objet supprimé : SH3D le retire de la sélection, et les fenêtres d'objets n'écrivent qu'à la sélection au moment d'OK, donc rien. La fenêtre de niveau, elle, écrit sur le niveau sélectionné à OK, celui que SH3D a choisi à la place du niveau supprimé : quand le niveau sélectionné est supprimé sous une fenêtre modale, toute modification locale de niveau trouvée avant la fermeture reprend sa valeur connue.
- Signalements (ticket 21) : `editedUnderModalWindow` (un objet sélectionné, ou le niveau sélectionné, touché à distance sous une fenêtre modale, une fois par objet et par fenêtre) et `deletedUnderModalWindow` (sélectionné et supprimé sous la fenêtre, dit à la fermeture, que ce soit OK ou Annuler) ; le plugin les journalise seulement (info, avertissement), sans auteur ni barre.
- Vérifications dans les vraies fenêtres : `docs/checklist-manuelle.md`, « Fenêtres de modification ».
