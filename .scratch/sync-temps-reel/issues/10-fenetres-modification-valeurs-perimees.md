# Fenêtres de modification et valeurs périmées

Type: prototype
Status: resolved
Blocked by:

## Question

Une fenêtre de modification (meuble, mur, pièce, polyligne, texte, cote…) réécrit au clic sur OK toutes ses valeurs telles qu'elles étaient à son ouverture, et annule ainsi les modifications faites entre-temps par d'autres participants (constaté dans le ticket 01). Peut-on tenir la fenêtre à jour en direct ? La piste : retrouver par réflexion le contrôleur SH3D de la fenêtre ouverte (`HomeFurnitureController`, `WallController`…, créés par `new` dans `HomeController`, `PlanController` et `FurnitureController`, la vue venant du `ViewFactory`), puis pousser les valeurs distantes dans ses setters publics sans écraser les champs que l'utilisateur a modifiés. Combien de types de fenêtres faut-il couvrir, à quel prix ? En repli : verrouiller l'objet tant que sa fenêtre est ouverte.

Autre piste : le marqueur de dernier écrivain de l'[ADR 0006](../../../docs/adr/0006-annulation-filtree-par-dernier-ecrivain.md). Au clic sur OK, une paire que la fenêtre remet à sa valeur d'ouverture alors qu'un autre participant l'a réécrite depuis garderait la valeur de cet autre. Il suffirait de photographier la copie connue à l'ouverture de la fenêtre.

## Answer

**Fusion à trois à la fermeture, sans toucher aux fenêtres de SH3D** ([ADR 0008](../../../docs/adr/0008-fusion-a-trois-a-la-fermeture-des-fenetres.md)). Prototype et logs : branche `prototype/fenetres-modification` (commit `091fd19`, jamais fusionnée), dossier `prototype/fenetres-modification/` (README, `logs/`).

- Le problème est confirmé sur les contrôleurs réels de SH3D 7.6.1 : huit fenêtres sur neuf réécrivent à OK les valeurs changées à distance pendant qu'elles étaient ouvertes (meuble, mur, pièce, polyligne, cote, niveau, boussole, vue 3D). La fenêtre de texte ne le fait pas. Un champ `null` à l'ouverture (valeurs différentes dans une multisélection) n'est jamais écrit.
- Règle retenue :
  - le mode fenêtre dure tant qu'une fenêtre modale est affichée (sondé à chaque salve et avant d'appliquer une valeur distante) ;
  - pendant ce mode, la valeur connue de chaque paire (objet, groupe) est mémorisée à la première valeur distante qui la touche ;
  - à la première comparaison après la fermeture, un groupe égal à sa valeur mémorisée reprend la valeur connue, sans envoi et sans changer le dernier écrivain.
- Vérifié sans interface sur les neuf contrôleurs (valeurs distantes gardées, modification de l'utilisateur appliquée). Vérifié aussi sur la vraie fenêtre de mur : les opérations distantes s'appliquent pendant la boucle modale, et `modifyWalls` s'exécute dans l'événement de fermeture, avant la salve suivante.
- Écartés : la mise à jour en direct par réflexion (neuf contrôleurs de 300 à 2 200 lignes, des champs privés, une correspondance par type, fragile d'une version de SH3D à l'autre) et le verrou d'objet (hors v1).
- Limites acceptées (voir l'ADR) :
  - la fenêtre affiche des valeurs périmées tant qu'elle est ouverte ;
  - ressaisir volontairement la valeur d'ouverture d'un champ changé ailleurs perd cette saisie ;
  - le remplacement de `null` par un défaut des préférences (motif de mur, styles de texte et de cote) compte comme une écriture de l'utilisateur ;
  - dans un même groupe, la dernière écriture gagne.
- Non testé : un objet supprimé à distance pendant que sa fenêtre est ouverte. La fenêtre écrit alors sur un objet détaché, que la comparaison ignore ; l'annulation est couverte par l'ADR 0006. À vérifier pour la fenêtre de niveau.
