# Intercepter les actions d'annulation et d'enregistrement

Type: research
Status: claimed
Blocked by:

## Question

Le filtre d'annulation ([ticket 08](08-annuler-cas-limites.md), [ADR 0006](../../../docs/adr/0006-annulation-filtree-par-dernier-ecrivain.md)) suppose que le plugin enveloppe les actions `UNDO` et `REDO` partagées. Or les menus et barres d'outils gardent l'instance d'action prise à leur construction (`swing/HomePane.java:1405-1413`, `swing/ResourceAction.java:243-249`, [docs/research/modified-apres-annulation.md](../../../docs/research/modified-apres-annulation.md) §4). Remplacer l'entrée de l'`ActionMap` n'atteindrait donc pas les menus déjà construits (inféré, non testé). Dans SH3D 7.5/7.6.1, sous Windows, Linux et macOS (barre de menus de l'écran), comment un plugin peut-il exécuter son code juste avant et juste après chaque annulation et rétablissement, quelle que soit l'origine (Ctrl+Z, menu, barre d'outils, menu contextuel), sans réflexion ? Le même moyen couvre-t-il `SAVE`, `SAVE_AS`, `SAVE_AND_COMPRESS`, `SAVE_AS_AND_COMPRESS` et la fermeture avec « Enregistrer », pour fermer la course à l'enregistrement du [ticket 16](16-modified-apres-annulation.md) ? Si aucun moyen n'est fiable, avec quoi remplacer l'enveloppe dans l'ADR 0006 ?
