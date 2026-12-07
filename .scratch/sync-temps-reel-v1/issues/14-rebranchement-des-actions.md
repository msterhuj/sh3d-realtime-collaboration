# 14: Rebranchement des actions

**What to build:** le plugin exécute son code juste avant et juste après chaque annulation, rétablissement, enregistrement et fermeture, quelle que soit l'origine (raccourci, menu, barre d'outils, menu contextuel, barre de menus de macOS), sans réflexion. C'est le seam 3 de la spec. Spec : [../../sync-temps-reel/spec.md](../../sync-temps-reel/spec.md), module 9 ; [ticket 19 de la carte](../../sync-temps-reel/issues/19-interception-actions.md) et [docs/research/interception-actions.md](../../../docs/research/interception-actions.md).

**Blocked by:** 01

**Status:** ready-for-agent

- [x] Dans un `invokeLater` lancé depuis `init()`, `UNDO`, `REDO`, `SAVE`, `SAVE_AS`, `SAVE_AND_COMPRESS` et `CLOSE` sont remplacées dans l'`ActionMap` par des actions qui délèguent tout à l'originale et encadrent `actionPerformed` par « avant » et « après »
- [x] Chaque bouton de la barre de menus, de la barre d'outils et des menus contextuels qui portait l'originale est réaffecté avec un décorateur public du même type ; libellés et état actif suivent
- [x] Le nombre d'origines rebranchées est contrôlé à l'installation ; tout écart est journalisé
- [x] Test d'intégration sur le vrai jar, pour 7.5 et 7.6.1 : nombre d'origines, et chaque origine passe une fois par « avant → action → après »
- [ ] Vérification manuelle sous macOS ; sous Windows et Linux si possible

## Comments

- Interface pour les tickets suivants : `ActionRewiring.Hook` (`before(ActionType)`, `after(ActionType)`, « après » dans un `finally`). Le plugin installe pour l'instant un crochet vide.
- Test d'intégration : `ActionRewiringTest`, sur une vraie fenêtre SH3D (`HomeFrameController`, sans 3D), il faut un écran (ignoré en headless) ; la CI le lance sous `xvfb-run`, ce qui couvre le câblage Swing de Linux, mais n'a pas encore tourné. `./gradlew test` passe sur le jar 7.5 ; aucun jar 7.6.1 n'est publié, d'où `./gradlew test -Psh3dJars="<Sweet Home 3D.app>/Contents/app" --tests sh3drealtime.ActionRewiringTest` (`ContentCheckTest` compte les 100 modèles du catalogue 7.5 ; la 7.6.1 installée en a 178). Les deux passent.
- Vérification manuelle sous macOS partielle : les applications 7.5 (jar) et 7.6.1 (installée), avec 3D et barre de menus de l'écran, rebranchent 13 origines sans écart. Restent à faire à la main, ajoutés à `docs/checklist-manuelle.md` : Cmd+Z, menus, barre d'outils et menus contextuels sous macOS, et la même passe sous Windows et Linux.
