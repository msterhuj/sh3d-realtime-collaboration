# Fenêtres de modification et valeurs périmées

Type: prototype
Status: claimed
Blocked by:

## Question

Une fenêtre de modification (meuble, mur, pièce, polyligne, texte, cote…) réécrit au clic sur OK toutes ses valeurs telles qu'elles étaient à son ouverture, et annule ainsi les modifications faites entre-temps par d'autres participants (constaté dans le ticket 01). Peut-on tenir la fenêtre à jour en direct ? La piste : retrouver par réflexion le contrôleur SH3D de la fenêtre ouverte (`HomeFurnitureController`, `WallController`…, créés par `new` dans `HomeController`, `PlanController` et `FurnitureController`, la vue venant du `ViewFactory`), puis pousser les valeurs distantes dans ses setters publics sans écraser les champs que l'utilisateur a modifiés. Combien de types de fenêtres faut-il couvrir, à quel prix ? En repli : verrouiller l'objet tant que sa fenêtre est ouverte.

Autre piste : le marqueur de dernier écrivain de l'[ADR 0006](../../../docs/adr/0006-annulation-filtree-par-dernier-ecrivain.md). Au clic sur OK, une paire que la fenêtre remet à sa valeur d'ouverture alors qu'un autre participant l'a réécrite depuis garderait la valeur de cet autre. Il suffirait de photographier la copie connue à l'ouverture de la fenêtre.
