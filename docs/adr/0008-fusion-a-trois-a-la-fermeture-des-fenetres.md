# Une fenêtre de modification ne réécrit pas les valeurs changées par d'autres pendant qu'elle était ouverte

Le plugin ne touche pas aux fenêtres de modification de Sweet Home 3D. Il les repère à un seul signe : une fenêtre modale est affichée. Il fait le test à chaque salve et avant d'appliquer une valeur distante. Tant que ce mode dure, la première valeur distante qui touche une paire (objet, groupe de propriétés) fait mémoriser la valeur connue de cette paire, avant d'être appliquée. À la première comparaison qui suit la fermeture ([ADR 0005](0005-detection-par-comparaison.md)), un groupe modifié localement et égal à sa valeur mémorisée est périmé : la fenêtre l'a remis à sa valeur d'ouverture. Le plugin remet alors la valeur connue, sans rien envoyer ni changer le dernier écrivain. Les autres groupes partent comme toute modification locale.

Pourquoi : au clic sur OK, une fenêtre réécrit en valeurs absolues tous les champs qu'elle a lus à son ouverture, y compris ceux que l'utilisateur n'a pas touchés. Ce qu'un autre participant avait changé entre-temps est alors effacé. Huit fenêtres sur neuf le font : meuble, mur, pièce, polyligne, cote, niveau, boussole et vue 3D. La fenêtre de texte ne le fait pas. La règle vaut pour toutes les fenêtres modales, celles de SH3D comme celles d'autres plugins, sans code propre à chaque fenêtre.

Elle s'appuie sur deux faits vérifiés sur SH3D 7.6.1 :
- Les opérations distantes sont appliquées pendant que la fenêtre est ouverte (boucle modale de l'EDT).
- La fenêtre écrit dans le modèle juste après s'être fermée, dans le même événement de l'EDT, donc avant la salve suivante. Aucune fenêtre modale n'écrit dans le modèle avant OK. Les fenêtres photo et vidéo écrivent en direct, mais elles ne sont pas modales et leurs écritures sont des modifications locales ordinaires.

## Considered Options

- Tenir la fenêtre à jour en direct, en poussant par réflexion les valeurs distantes dans son contrôleur : écarté. Il faudrait couvrir neuf contrôleurs de 300 à 2 200 lignes, atteints par des champs privés des panneaux, avec une correspondance contrôleur/modèle par type. Le tout casserait à chaque version de SH3D.
- Verrouiller l'objet tant que sa fenêtre est ouverte : écarté. Le verrou d'objet est hors du périmètre de la v1.

## Consequences

- Pendant qu'elle est ouverte, la fenêtre affiche des valeurs périmées. Le résultat après OK, lui, est juste.
- Si l'utilisateur ressaisit volontairement la valeur d'ouverture d'un champ qu'un autre a changé, sa saisie est perdue : rien ne la distingue d'un champ non touché.
- Quelques fenêtres remplacent `null` par la valeur par défaut des préférences (motif de mur, style d'un texte ou d'une cote). Ce remplacement compte comme une écriture de l'utilisateur et l'emporte sur un changement distant concurrent.
- Dans un même groupe, la modification de l'utilisateur l'emporte en entier sur la modification distante d'une autre propriété du groupe : c'est la dernière écriture gagnante ([ADR 0002](0002-hote-ordonne-derniere-ecriture-gagne.md)).
- Refaire une modification par fenêtre réécrit les valeurs d'ouverture. Le filtre par dernier écrivain ([ADR 0006](0006-annulation-filtree-par-dernier-ecrivain.md)) les écarte, puisque leur dernier écrivain est resté l'autre participant.
- La mémoire en plus se limite aux paires touchées à distance pendant la fenêtre. Elle est vidée à la fermeture.
