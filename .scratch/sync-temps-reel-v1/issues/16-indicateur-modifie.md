# 16: Indicateur « modifié » et course à l'enregistrement

**What to build:** la maison reste marquée modifiée tant qu'une opération reçue n'est pas enregistrée, même après une annulation ou pendant un enregistrement, pour que SH3D propose d'enregistrer et que sa récupération automatique couvre le travail des autres. Spec : [../../sync-temps-reel/spec.md](../../sync-temps-reel/spec.md), module 9 ; tickets de la carte [16](../../sync-temps-reel/issues/16-modified-apres-annulation.md) et [19](../../sync-temps-reel/issues/19-interception-actions.md).

**Blocked by:** 04, 14

**Status:** ready-for-agent

- [ ] Au premier lot distant appliqué après chaque passage de `modified` à false, bascule aller-retour de `HomeEnvironment.VIDEO_QUALITY` sous le drapeau d'application distante, puis `setModified(true)` ; la comparaison n'envoie rien
- [ ] L'encadrement de `SAVE*` et `CLOSE` note le dernier `seq` appliqué au clonage ; si un `seq` plus récent a été appliqué quand `modified` passe à false, rebascule dans un `invokeLater`
- [ ] Même code chez l'hôte et chez l'invité, sans réflexion
- [ ] Tests d'intégration sur le vrai jar (7.5 et 7.6.1) : scénarios S1 et S3 de [docs/research/modified-apres-annulation.md](../../../docs/research/modified-apres-annulation.md), plus une opération reçue pendant un enregistrement
