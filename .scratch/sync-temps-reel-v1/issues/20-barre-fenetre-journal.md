# 20: Barre de session, fenêtre « Session » et journal de session

**What to build:** chaque participant voit en permanence son rôle, l'état de la connexion et sa copie locale ; il peut consulter les participants et le journal de session ; l'hôte peut exclure un invité ; toute fin de session est confirmée ou expliquée. Spec : [../../sync-temps-reel/spec.md](../../sync-temps-reel/spec.md), module 10, « Cycle de vie d'une session » ; [ticket 17 de la carte](../../sync-temps-reel/issues/17-ux-session.md).

**Blocked by:** 05, 18

**Status:** ready-for-agent

- [ ] Barre de session dans le `BorderLayout.SOUTH` du panneau de contenu du `HomePane`, absente hors session : rôle et état à gauche (« Hôte · 3 participants », « Invité chez Alice · connecté », « Reconnexion… 1:12 ») ; chemin de la copie locale au centre chez l'invité, cliquable, en rouge sur échec ; bouton « Session » à droite
- [ ] Fenêtre « Session » non modale, une par fenêtre en session : participants (hôte marqué, « vous », doublons « Alice (2) ») puis le journal
- [ ] Journal de session : événements de session seulement, une ligne horodatée par événement, niveaux info/avertissement/erreur ; 1 000 lignes en mémoire ; chaque ligne ajoutée à `Documents/Sweet Home 3D Realtime/Journaux/<nom de la maison> <AAAA-MM-JJ HHhMM>.log` ; boutons « Copier » et « Ouvrir le dossier »
- [ ] Exclusion par l'hôte après confirmation : `BYE` `EXCLU` ; l'invité garde sa fenêtre et sa copie locale, ne se reconnecte pas, et un message l'en informe
- [ ] Fins de session : « Fermer au réseau » confirme si des invités sont connectés, puis `BYE` à tous (fermer la fenêtre ou quitter SH3D fait de même) ; « Quitter la session » confirme, écrit la copie locale, la fenêtre devient une maison ordinaire ; fins subies chez l'invité dans un dialogue modal qui nomme la cause et le chemin de la copie locale
- [ ] Textes en français et en anglais
