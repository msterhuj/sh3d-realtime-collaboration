# Intercepter les actions d'annulation et d'enregistrement

Type: research
Status: resolved
Blocked by:

## Question

Le filtre d'annulation ([ticket 08](08-annuler-cas-limites.md), [ADR 0006](../../../docs/adr/0006-annulation-filtree-par-dernier-ecrivain.md)) suppose que le plugin enveloppe les actions `UNDO` et `REDO` partagées. Or les menus et barres d'outils gardent l'instance d'action prise à leur construction (`swing/HomePane.java:1405-1413`, `swing/ResourceAction.java:243-249`, [docs/research/modified-apres-annulation.md](../../../docs/research/modified-apres-annulation.md) §4). Remplacer l'entrée de l'`ActionMap` n'atteindrait donc pas les menus déjà construits (inféré, non testé). Dans SH3D 7.5/7.6.1, sous Windows, Linux et macOS (barre de menus de l'écran), comment un plugin peut-il exécuter son code juste avant et juste après chaque annulation et rétablissement, quelle que soit l'origine (Ctrl+Z, menu, barre d'outils, menu contextuel), sans réflexion ? Le même moyen couvre-t-il `SAVE`, `SAVE_AS`, `SAVE_AND_COMPRESS`, `SAVE_AS_AND_COMPRESS` et la fermeture avec « Enregistrer », pour fermer la course à l'enregistrement du [ticket 16](16-modified-apres-annulation.md) ? Si aucun moyen n'est fiable, avec quoi remplacer l'enveloppe dans l'ADR 0006 ?

## Answer

Voir [docs/research/interception-actions.md](../../../docs/research/interception-actions.md).

- **Constat** (mesuré en 7.5 et 7.6.1) : `init()` s'exécute avant la construction des menus, mais sans accès au `HomePane`. Menu, barre d'outils, menus contextuels, Ctrl+Z et barre de menus de l'écran macOS gardent tous l'action d'origine dans un décorateur `ResourceAction`. Remplacer l'entrée de l'`ActionMap` seule n'atteint que la vue 3D détachée.
- **Mécanisme retenu : rebrancher les actions après la construction de la fenêtre**, dans un `invokeLater` lancé depuis `init()`, sans réflexion.
  - Remplacer `UNDO`, `REDO`, `SAVE`, `SAVE_AS`, `SAVE_AND_COMPRESS` et `CLOSE` dans l'`ActionMap` par une action qui délègue tout à l'originale et encadre `actionPerformed`.
  - Parcourir la barre de menus, les composants et leurs menus contextuels, puis réaffecter (`setAction`) chaque bouton qui portait l'originale, avec un décorateur public du même type.

  Chaque origine passe une fois par « avant → annulation → après ». Les noms et l'état activé suivent. Mesuré sous macOS en Aqua et en Metal ; Metal reproduit le câblage de Windows et Linux, qui n'ont pas été mesurés eux-mêmes.
- **ADR 0006** : la décision tient. Le moyen de l'accrocher est précisé dans ses conséquences. Le plugin contrôle à l'installation le nombre d'origines rebranchées et journalise tout écart. Un test d'intégration le vérifie à chaque version de SH3D visée.
- **Course à l'enregistrement du ticket 16 : fermée** pour `SAVE`, `SAVE_AS`, `SAVE_AND_COMPRESS` et `CLOSE`. SH3D clone la maison avant « après ». Le dernier `seq` distant appliqué, noté dans « après », correspond donc exactement au contenu du fichier. Au passage de `modified` à false, si un `seq` plus récent a été appliqué, le plugin rebascule `VIDEO_QUALITY` dans un `invokeLater`. `SAVE_AS_AND_COMPRESS` n'existe pas.
- **Limite restante** : la case de fermeture et « Quitter » de macOS appellent `close()` sans passer par une action. La règle prudente rebascule, mais chez l'hôte, les salves appliquées pendant l'écriture de fermeture manquent au fichier.
