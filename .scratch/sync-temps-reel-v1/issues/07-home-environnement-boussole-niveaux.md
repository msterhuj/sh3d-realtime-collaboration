# 07: Home, environnement, boussole et niveaux

**What to build:** les réglages de la maison et ses niveaux se synchronisent : image de fond, impression, caméras mémorisées, sol, ciel, lumière, boussole, propriétés personnalisées, niveaux, sans que les opérations reçues changent le niveau que regarde chacun. Spec : [../../sync-temps-reel/spec.md](../../sync-temps-reel/spec.md) ; [table de propriétés](../../sync-temps-reel/table-proprietes.md), sections Home, HomeEnvironment, Compass, Level et « Règles communes ».

**Blocked by:** 06

**Status:** ready-for-agent

- [ ] Tous les groupes de la table pour `Home`, `HomeEnvironment`, `Compass` et `Level` ; ce que la table marque comme vue ou non synchronisé reste local
- [ ] Propriétés du `Home` comparées à chaque envoi ; propriétés personnalisées (une clé = un groupe) sur tous les objets et sur le `Home`, hors `com.eteks.sweethome3d.*`, `*.detachedView*` et clés du plugin
- [ ] Caméras mémorisées et chemin vidéo : une liste = un groupe
- [ ] `selectedLevel` mémorisé puis restauré autour de chaque salve ; une création fixe toujours son niveau ; niveaux appliqués avant les autres objets
- [ ] Un niveau inconnu entraîne un refus ; un niveau imprimé inconnu devient `null`
- [ ] `print` réécrit sans événement par `deleteLevel` est détecté par la comparaison
- [ ] Le groupe « niveau » des meubles est synchronisé
- [ ] Tests d'aller-retour dans le harnais : chaque groupe mis à une valeur non par défaut, à l'arrivée et en cours de session
