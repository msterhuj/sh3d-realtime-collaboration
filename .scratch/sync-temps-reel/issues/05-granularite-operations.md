# Granularité des opérations et groupes de propriétés

Type: grilling
Status: resolved
Blocked by: 01, 04

## Question

Quelle forme prend une opération (création, suppression, modification) pour chaque type d'objet, quels groupes de propriétés sont traités en bloc par la règle « dernière écriture gagnante » (ADR 0002), et comment traite-t-on les relations entre objets (jointures de murs, groupes de meubles, niveaux) et les changements que Sweet Home 3D ne notifie pas ?

À trancher aussi, d'après l'inventaire (ticket 04) : statut de `basePlanLocked`, `Level.viewable`, réglages photo/vidéo, heure et objectif des caméras (modèle partagé ou état de vue) ; traitement des réactions automatiques de SH3D à une opération distante (tailles en plan, niveau sélectionné, hauteur du visiteur, recalcul des groupes).

Le résultat est la table de propriétés : pour chaque classe, ses groupes, l'accès à chaque propriété et l'ordre d'application des setters. Le codec binaire, les créations et l'empreinte de l'état sont tous pilotés par cette table (ticket 03).

## Answer

La table de propriétés : [table-proprietes.md](../table-proprietes.md) (groupes par classe, ordre d'application, création, références, ce qui n'est pas synchronisé).

- **Groupes** : un groupe correspond à une intention de l'utilisateur. Les alternatives exclusives de SH3D vont ensemble (couleur / texture / matériaux) ; les propriétés qui forment un seul élément géométrique aussi (un point, la position `x`, `y`, `angle`, la taille). Toute autre propriété forme son propre groupe.
- **Murs** : un groupe par extrémité, chacun avec sa jonction, plus un groupe pour l'arc. Ainsi, un angle partagé reste fermé sous des glissements concurrents. L'exemple de l'[ADR 0002](../../../docs/adr/0002-hote-ordonne-derniere-ecriture-gagne.md) a été corrigé.
- **Détection** ([ADR 0005](../../../docs/adr/0005-detection-par-comparaison.md)) : un événement ne fait que marquer l'objet comme touché ; à chaque envoi, on le compare à sa dernière copie connue. Cela couvre les mutations silencieuses, les gestes intermédiaires, les regroupements et les propriétés du home au nom inconnu. Les cascades de SH3D lors d'une application distante sont absorbées. `*InPlan` est synchronisé et appliqué après la taille.
- **Document ou vue** :
  - document : `basePlanLocked`, `Level.viewable`, `observerCameraElevationAdjusted`, `wallsAlpha`, ciel, sol et lumière, caméras mémorisées, chemin vidéo, propriétés personnalisées des autres plugins ;
  - vue : réglages photo et vidéo, `topCamera` et `observerCamera` entières (y compris `time` et `lens`), clés `com.eteks.sweethome3d.*`.
- **Réactions locales** : `selectedLevel` est sauvegardé puis restauré autour de chaque salve, et une création fixe toujours son niveau. `Level.visible`, `z` du visiteur et `fixedSize` restent locaux.
- **Groupes de meubles** :
  - chaque meuble porte un groupe « conteneur » (parent, index), qui couvre regrouper, dégrouper et réordonner ;
  - la géométrie d'un groupe vient de ses enfants ; seuls son angle et ses propriétés propres sont synchronisés, appliqués avant les enfants ;
  - un groupe vidé est supprimé ;
  - la spec exigera des tests d'aller-retour (rotation, redimensionnement, imbrication).
- **Salve** :
  1. envoi des modifications locales en attente ;
  2. créations ;
  3. groupes de propriétés (niveaux d'abord, groupe avant enfants) ;
  4. suppressions ;
  5. restauration de `selectedLevel`.

  Un niveau ou un conteneur inconnu entraîne un refus. Une jonction inconnue devient `null`.
- **Objets en cours de tracé** : ils sont diffusés.
- **Ordre des collections** : il n'est porté qu'à la création et par le conteneur des meubles, et il est hors de l'empreinte. Une petite divergence d'ordre est acceptée.
- **Caméras mémorisées et chemin vidéo** : chaque liste forme un seul groupe. On accepte de perdre une caméra si deux participants en mémorisent une en même temps.
- **Brouillard levé** : les « interactions qui changent le modèle par des chemins peu évidents » (import, glisser-déposer, etc.) passent toutes par la comparaison ; seules les fenêtres de modification posent encore problème (ticket 10).
