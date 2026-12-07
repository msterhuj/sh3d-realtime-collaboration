# 14: Rebranchement des actions

**What to build:** le plugin exécute son code juste avant et juste après chaque annulation, rétablissement, enregistrement et fermeture, quelle que soit l'origine (raccourci, menu, barre d'outils, menu contextuel, barre de menus de macOS), sans réflexion. C'est le seam 3 de la spec. Spec : [../../sync-temps-reel/spec.md](../../sync-temps-reel/spec.md), module 9 ; [ticket 19 de la carte](../../sync-temps-reel/issues/19-interception-actions.md) et [docs/research/interception-actions.md](../../../docs/research/interception-actions.md).

**Blocked by:** 01

**Status:** ready-for-agent

- [ ] Dans un `invokeLater` lancé depuis `init()`, `UNDO`, `REDO`, `SAVE`, `SAVE_AS`, `SAVE_AND_COMPRESS` et `CLOSE` sont remplacées dans l'`ActionMap` par des actions qui délèguent tout à l'originale et encadrent `actionPerformed` par « avant » et « après »
- [ ] Chaque bouton de la barre de menus, de la barre d'outils et des menus contextuels qui portait l'originale est réaffecté avec un décorateur public du même type ; libellés et état actif suivent
- [ ] Le nombre d'origines rebranchées est contrôlé à l'installation ; tout écart est journalisé
- [ ] Test d'intégration sur le vrai jar, pour 7.5 et 7.6.1 : nombre d'origines, et chaque origine passe une fois par « avant → action → après »
- [ ] Vérification manuelle sous macOS ; sous Windows et Linux si possible
