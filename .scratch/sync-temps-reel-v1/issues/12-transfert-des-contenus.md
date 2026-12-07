# 12: Transfert des contenus

**What to build:** un modèle, une texture, une icône ou une image de fond ajoutés en cours de session arrivent chez tous les participants, sans retarder les mouvements, et sont enregistrés dans le `.sh3d` comme un import local ; un invité qui arrive ne télécharge que ce qui lui manque. Spec : [../../sync-temps-reel/spec.md](../../sync-temps-reel/spec.md), module 8 ; [ticket 06 de la carte](../../sync-temps-reel/issues/06-assets-en-session.md) et [docs/research/sh3d-contenus.md](../../../docs/research/sh3d-contenus.md).

**Blocked by:** 06

**Status:** ready-for-agent

- [ ] Identité par le SHA-1 de SH3D (entrées triées, sans noms ni `LICENSE.TXT`), recalculé sans le package `io` ; unité de transfert selon les 4 règles de `writeHome`
- [ ] Catalogue par défaut désigné par id + empreinte ; octets transférés seulement en cas d'écart
- [ ] Annonce, demande des seuls contenus manquants, morceaux entrelacés avec les salves, lus dans le zip au moment de l'envoi
- [ ] Recréation par zip temporaire puis `TemporaryURLContent`
- [ ] Une opération qui utilise un contenu attend qu'il soit reçu ; chez l'hôte, les opérations suivantes de cet invité attendent dans leur ordre d'arrivée, les autres invités ne sont pas touchés ; chez l'invité, les salves suivantes attendent dans l'ordre des `seq`
- [ ] À l'arrivée, rien n'est appliqué avant la réception des contenus demandés
- [ ] Tests dans le harnais : import d'un modèle multi-parties pendant un déplacement continu ; arrivée qui ne redemande pas un contenu déjà présent ; maison de l'invité enregistrée puis relue avec ses contenus
