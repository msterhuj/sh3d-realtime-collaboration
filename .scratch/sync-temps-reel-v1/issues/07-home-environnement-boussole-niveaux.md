# 07: Home, environnement, boussole et niveaux

**What to build:** les réglages de la maison et ses niveaux se synchronisent : image de fond, impression, caméras mémorisées, sol, ciel, lumière, boussole, propriétés personnalisées, niveaux, sans que les opérations reçues changent le niveau que regarde chacun. Spec : [../../sync-temps-reel/spec.md](../../sync-temps-reel/spec.md) ; [table de propriétés](../../sync-temps-reel/table-proprietes.md), sections Home, HomeEnvironment, Compass, Level et « Règles communes ».

**Blocked by:** 06

**Status:** ready-for-agent

- [x] Tous les groupes de la table pour `Home`, `HomeEnvironment`, `Compass` et `Level` ; ce que la table marque comme vue ou non synchronisé reste local
- [x] Propriétés du `Home` comparées à chaque envoi ; propriétés personnalisées (une clé = un groupe) sur tous les objets et sur le `Home`, hors `com.eteks.sweethome3d.*`, `*.detachedView*` et clés du plugin
- [x] Caméras mémorisées et chemin vidéo : une liste = un groupe
- [x] `selectedLevel` mémorisé puis restauré autour de chaque salve ; une création fixe toujours son niveau ; niveaux appliqués avant les autres objets
- [x] Un niveau inconnu entraîne un refus ; un niveau imprimé inconnu devient `null`
- [x] `print` réécrit sans événement par `deleteLevel` est détecté par la comparaison
- [x] Le groupe « niveau » des meubles est synchronisé
- [x] Tests d'aller-retour dans le harnais : chaque groupe mis à une valeur non par défaut, à l'arrivée et en cours de session

## Comments

- Un refus pour niveau inconnu dans une modification porte l'objet entier, pas les seules valeurs du groupe : chez l'émetteur, la suppression du niveau reçue entre-temps a pu emporter l'objet par cascade, il le recrée ainsi. Une création qui nomme un niveau inconnu est refusée par l'absence de l'objet.
- Un niveau imprimé inconnu est retiré de `printedLevels` : une liste de niveaux ne peut pas porter `null`.
- Contenus des objets valeur (images de fond, textures) et propriétés `Content` : `SharedContent` comme tout contenu (ticket 12) ; un objet valeur voyage comme le tableau des valeurs de ses champs, où le transfert trouve ses contenus.
- Le filtre des clés (`com.eteks.sweethome3d.*`, `*.detachedView*`, `sh3drealtime.*`) ne s'applique qu'au `Home`, comme le dit la table.
