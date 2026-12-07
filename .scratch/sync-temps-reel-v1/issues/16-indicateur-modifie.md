# 16: Indicateur « modifié » et course à l'enregistrement

**What to build:** la maison reste marquée modifiée tant qu'une opération reçue n'est pas enregistrée, même après une annulation ou pendant un enregistrement, pour que SH3D propose d'enregistrer et que sa récupération automatique couvre le travail des autres. Spec : [../../sync-temps-reel/spec.md](../../sync-temps-reel/spec.md), module 9 ; tickets de la carte [16](../../sync-temps-reel/issues/16-modified-apres-annulation.md) et [19](../../sync-temps-reel/issues/19-interception-actions.md).

**Blocked by:** 04, 14

**Status:** ready-for-agent

- [x] Au premier lot distant appliqué après chaque passage de `modified` à false, bascule aller-retour de `HomeEnvironment.VIDEO_QUALITY` sous le drapeau d'application distante, puis `setModified(true)` ; la comparaison n'envoie rien
- [x] L'encadrement de `SAVE*` et `CLOSE` note le dernier `seq` appliqué au clonage ; si un `seq` plus récent a été appliqué quand `modified` passe à false, rebascule dans un `invokeLater`
- [x] Même code chez l'hôte et chez l'invité, sans réflexion
- [x] Tests d'intégration sur le vrai jar (7.5 et 7.6.1) : scénarios S1 et S3 de [docs/research/modified-apres-annulation.md](../../../docs/research/modified-apres-annulation.md), plus une opération reçue pendant un enregistrement

## Comments

- Le cœur signale « changement distant appliqué » (`Host.Listener.remoteApplied`, `Guest.Listener.remoteApplied`) : lot d'un autre non vide, refus, état complet non vide. Le plugin compte ces signaux au lieu de lire le `seq` : l'hôte compte aussi ses propres lots dans `seq`, le compteur ne compte que ce qui vient des autres (et couvre refus et état complet).
- La bascule a lieu juste après l'application, hors du drapeau interne de `SyncedHome` : `VIDEO_QUALITY` n'est pas dans la table (vue), et la valeur finale est inchangée, donc la comparaison n'envoie rien.
- Le dernier compte appliqué est noté dans `after(SAVE*/CLOSE)` et non `before` : SH3D clone la maison dans l'action, après un éventuel dialogue de fichier ou « Enregistrer ? » (boucle imbriquée), et l'écriture ne commence qu'ensuite (`ThreadedTaskController.executeTask` rend la main).
- Limite : la croix de la fenêtre et « Quitter » de macOS appellent `HomeController.close()` sans passer par l'action `CLOSE` ; un enregistrement lancé par eux n'est pas encadré. La fenêtre se ferme ensuite, donc l'indicateur n'a plus d'effet ; les opérations reçues pendant l'écriture manquent au fichier de l'hôte (docs/research/modified-apres-annulation.md §5).
