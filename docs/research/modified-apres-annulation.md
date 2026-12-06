# Indicateur « modifié » après une annulation

Recherche du 2026-12-06 pour le ticket `16-modified-apres-annulation`. Question : quels chemins écrivent `Home.modified`, et le plugin peut-il, sans réflexion, garder la maison modifiée tant qu'une opération distante n'est pas enregistrée ?

Sources :
- archive officielle `SweetHome3D-7.6.1-src.zip` (SourceForge, SHA-256 `b82de760…beee6`). Chemins relatifs à `src/com/eteks/sweethome3d/`, numéros de ligne de 7.6.1 ;
- archive 7.5 (`SweetHome3D-7.5-src`) : `HomeController`, `Home`, `HomeEnvironment`, `HomeFramePane`, `MacOSXConfiguration`, `AutoRecoveryManager`, `ThreadedTaskPanel` identiques à 7.6.1 hormis l'en-tête de copyright (diff). `SweetHome3D.java` diffère (accueil SourceForge) : ses numéros de ligne ne valent que pour 7.6.1.

Complète `sh3d-enregistrement-recuperation.md` (§1 récupération, §2 fermeture, §4 « Piège »), sans le répéter.

Étiquettes : **mesuré** = exécuté ici ; **lu** = lu dans la source citée ; **inféré** = conclusion tirée de la lecture, non exécutée. Environnement des mesures : macOS arm64, Corretto 17.0.9, `HomeController` et `Home` de 7.6.1 **compilés depuis les sources**, `DefaultUserPreferences`, vues remplacées par des proxys vides. Une modification locale est un `AbstractUndoableEdit` posté sur le support d'annulation du contrôleur. Une opération distante est un setter de mur suivi de `setModified(true)`.

## Résumé

1. **`modified` est dérivé de deux champs privés de `HomeController`** (lu). `saveUndoLevel` compte les edits depuis le dernier « propre ». `notUndoableModifications` note une modification hors pile d'annulation. `undo()` et `redo()` écrivent `modified = saveUndoLevel != 0 || notUndoableModifications`. Tout passage de `modified` à false remet les deux champs à zéro, par un écouteur de `HomeController` lui-même.
2. **Le défaut est réel** (mesuré). Maison enregistrée, opération distante (`setModified(true)`), modification locale, Ctrl+Z : `modified` vaut false. Même chose en rétablissant jusqu'au niveau enregistré après une annulation sous ce niveau. Un `setModified(true)` ne touche aucun des deux champs : l'annulation suivante l'efface.
3. **Mécanisme recommandé : faire passer l'opération distante pour une modification non annulable** (mesuré). SH3D fait lui-même `notUndoableModifications = true` sur un changement de certaines propriétés ; `HomeEnvironment.VIDEO_QUALITY` est la plus discrète. Basculer cette valeur puis la remettre suffit. Ensuite, annuler et rétablir laissent `modified` à true, et l'enregistrement le remet à false par le chemin normal de SH3D. Aucune interception d'action, aucune réflexion. Même code chez l'hôte et chez l'invité.
4. **Un écouteur `MODIFIED` qui remet true est à écarter** (mesuré). Il bloque aussi l'enregistrement : après `setModified(false)`, la maison reste modifiée, et « Enregistrer ? » revient à chaque fermeture. Il est réentrant : un écouteur inscrit après lui reçoit `false→true` puis `true→false`, alors que la maison vaut true. Pour distinguer l'enregistrement de l'annulation, il faudrait intercepter `UNDO`/`REDO`, ce que le §3 évite.
5. **Remettre true juste après l'annulation (enveloppe d'action) marche aussi** (mesuré), mais dépend de l'interception des actions `UNDO` et `REDO`, et d'un indicateur du plugin effacé au bon moment. Le §3 laisse SH3D tenir ses propres comptes.
6. **Reste une course à l'enregistrement** (lu, inféré). SH3D clone la maison au début, écrit hors EDT, puis fait `setModified(false)` dans un événement EDT ultérieur. Une opération distante appliquée entre les deux n'est pas dans le fichier, mais la maison redevient « non modifiée ». Aucun événement ne signale le début d'un enregistrement. La fenêtre de cette course dure le temps de l'écriture.
7. **Effets** (inféré de la lecture des chemins). Tant qu'une opération distante n'est pas enregistrée, la fermeture propose « Enregistrer ? », « Quitter » demande confirmation, le titre porte `*` (ou le point de macOS), et la récupération automatique écrit la maison à chaque tick. Après un enregistrement réussi ou l'écriture de la copie locale, tout redevient propre, et le `.recovered` disparaît au tick suivant.

**Recommandation** : à chaque lot d'opérations distantes appliqué, si aucune bascule n'a eu lieu depuis le dernier passage de `modified` à false, basculer `VIDEO_QUALITY` aller-retour sous le drapeau « application distante », puis `setModified(true)` par sécurité. Un booléen suffit, pas de compteur. Après un échec d'écriture de la copie locale, refaire la bascule et pas seulement `setModified(true)`. Course du §6 : limite à documenter. Elle se ferme si l'interception d'actions du ticket 08 couvre aussi `SAVE*`, en notant le numéro de la dernière opération distante au début de l'enregistrement.

---

## 1. Qui écrit `modified`, et à partir de quoi (lu)

`Home.modified` est `transient` (`model/Home.java:99`). `setModified` ne notifie qu'en cas de changement (`Home.java:1448-1454`). `clone()` copie la valeur (`Home.java:1988`).

| Chemin | Effet | Source |
|---|---|---|
| Construction du `HomeController` | `notUndoableModifications = home.isModified()` | `viewcontroller/HomeController.java:211` |
| Edit posté sur le support d'annulation | `saveUndoLevel++`, `setModified(true)` | `HomeController.java:1111-1122` |
| Propriétés non annulables : `Home.STORED_CAMERAS` ; `HomeEnvironment` `OBSERVER_CAMERA_ELEVATION_ADJUSTED`, `VIDEO_WIDTH`, `VIDEO_ASPECT_RATIO`, `VIDEO_FRAME_RATE`, `VIDEO_QUALITY`, `VIDEO_CAMERA_PATH`, `CEILING_LIGHT_COLOR`, `PHOTO_QUALITY`, `PHOTO_ASPECT_RATIO`, `PHOTO_WIDTH`/`HEIGHT` (hors format de la vue 3D) ; `TIME` et `LENS` des caméras observateur et aérienne | `notUndoableModifications = true`, `setModified(true)` | `HomeController.java:693-731` |
| Vue détachée ou rattachée | idem | `HomeController.java:3133-3151` |
| `undo()` | `saveUndoLevel--`, puis `setModified(saveUndoLevel != 0 \|\| notUndoableModifications)` | `HomeController.java:1458-1472` |
| `redo()` | `saveUndoLevel++`, puis même formule | `HomeController.java:1477-1491` |
| Tout passage à false (écouteur `MODIFIED` de `HomeController`) | `saveUndoLevel = 0`, `notUndoableModifications = false` | `HomeController.java:1124-1131` |
| Fin d'enregistrement (`updateSavedHome`, dans un `invokeLater`) | `setName`, `setModified(false)`, `setRecovered(false)`, `setRepaired(false)` | `HomeController.java:2636-2656` |
| Applet | `setModified(true)` | `applet/HomeAppletController.java:305` (hors cible) |

Seules les actions `UNDO` et `REDO` de `HomePane` appellent `undo()`/`redo()` (`swing/HomePane.java:336-337`). Les autres `undo()` des sources sont des `super.undo()` d'edits. `AutoRecoveryManager`, `HomeRecorder` et `exitAfter3DError` lisent `modified` sans l'écrire.

Lecteurs : fermeture (`HomeController.java:2498`), `exit()` (`:2874`), « Quitter » de macOS, qui ferme la seule maison modifiée avec « Enregistrer ? » (`MacOSXConfiguration.java:354-377`), erreur 3D (`SweetHome3D.java:709-721`), titre (`HomeFramePane.java:244-252, 486, 515`), fermeture automatique de la première maison vierge (`SweetHome3D.java:671-676`), récupération (`io/AutoRecoveryManager.java:312`, sur le clone).

Conséquence (inféré) : la formule de `undo()`/`redo()` ignore la valeur courante de `modified`. Un `setModified(true)` qui ne passe ni par un edit ni par un écouteur non annulable est perdu dès que `saveUndoLevel` revient à 0.

## 2. Scénarios mesurés

| # | Séquence (après `setModified(false)` = maison enregistrée) | `modified` |
|---|---|---|
| S1 | distant, edit local, annuler | **false** |
| S1 | … puis rétablir | true |
| S2 | edit local, enregistrer, distant, annuler (sous le niveau enregistré) | true (`saveUndoLevel = -1`) |
| S2 | … puis rétablir (retour au niveau enregistré) | **false** |
| S3 | distant + bascule `VIDEO_QUALITY`, edit local, annuler | true |
| S3 | … rétablir, annuler | true |
| S3 | … `setModified(false)`, edit local, annuler | false (remise à zéro normale) |
| S4 | distant, edit local, annuler + `setModified(true)` | true |
| S4 | … rétablir, annuler + `setModified(true)` | true |
| S4 | … `setModified(false)`, edit local, annuler | false |
| S5 | écouteur `MODIFIED` « si false et distant non enregistré, remettre true » ; annuler | true ; un écouteur inscrit après voit `[false→true, true→false]` avec `isModified() == true` |
| S5 | … `setModified(false)` (comme un enregistrement) | **true** : l'enregistrement ne nettoie plus |

## 3. Mécanisme recommandé : bascule d'une propriété non annulable

Code (inféré, sur l'EDT, sous le drapeau « application distante » du ticket 01) :

```java
HomeEnvironment env = home.getEnvironment();
int q = env.getVideoQuality();
env.setVideoQuality(q == 0 ? 1 : q - 1);
env.setVideoQuality(q);
home.setModified(true);
```

- **Pourquoi `VIDEO_QUALITY`** (lu) : le seul écouteur de cette propriété dans SH3D est celui de `HomeController` (`HomeController.java:706`, recherche sur tout `src`). `VideoController` lit la valeur à l'ouverture sans l'écouter. Le setter notifie toute valeur différente, sans validation (`model/HomeEnvironment.java:579-585`). La valeur finale est identique : la comparaison du plugin (ADR 0005) ne voit rien à diffuser (inféré).
- **Quand basculer** : au premier lot distant appliqué après chaque passage de `modified` à false (enregistrement, écriture de la copie locale, ou maison neuve). Un booléen `bascule faite`, remis à faux par un écouteur `MODIFIED` du plugin, suffit. Basculer à chaque lot est correct aussi : deux événements de plus par lot.
- **Annuler/rétablir** : `notUndoableModifications` reste true jusqu'au prochain passage à false. La formule donne donc true (S3). Valable quel que soit le chemin de l'annulation, sans intercepter `UNDO`/`REDO`.
- **Enregistrement** : `updateSavedHome` met false, l'écouteur de SH3D remet les deux champs à zéro, celui du plugin remet `bascule faite` à faux. Un Ctrl+Z ultérieur sous le niveau enregistré redonne true, comportement normal de SH3D (S2).
- **Copie locale de l'invité** (ticket 07) : clone puis `setModified(false)` dans le même événement EDT. Pas de course, la copie contient tout. En cas d'échec, `setModified(true)` seul ne remet pas `notUndoableModifications` : il faut refaire la bascule.
- **Réentrance** : aucune. La bascule a lieu dans le flux d'application, pas dans un écouteur `MODIFIED`.
- **Version** : champs, écouteurs et formule identiques en 7.5 et 7.6.1 (diff). `VIDEO_QUALITY` existe depuis 2.3 (`@since`). C'est un détail d'implémentation de `HomeController` : un test d'intégration (S1 et S3) doit le surveiller à chaque version de SH3D visée. Le `setModified(true)` final garde au moins le comportement actuel si ce câblage disparaît.

## 4. Mécanismes écartés

- **Écouteur `MODIFIED` qui remet true tant qu'un compteur est non nul** (S5). L'écouteur ne voit que l'événement, pas sa cause. Annulation et enregistrement passent tous deux par `setModified(false)`. Le compteur ne retombe donc jamais à zéro, sauf à intercepter `UNDO`/`REDO` pour marquer « dans une annulation ». L'appel imbriqué inverse l'ordre des événements pour les écouteurs suivants (`PropertyChangeSupport`). Les écouteurs de SH3D relisent `home.isModified()` et s'en tirent ; un écouteur qui se fierait à `getNewValue()` finirait faux (inféré).
- **`setModified(true)` dans une enveloppe des actions `UNDO`/`REDO`** (S4). Correct, mais il faut l'interception (ticket 08) et un indicateur « distant non enregistré » à effacer sur le bon `false`. Remarque pour le ticket 08 : les menus et barres d'outils capturent l'instance d'action au moment de leur construction (`HomePane.java:1405-1413`, `ResourceAction.AbstractDecoratedAction`, `swing/ResourceAction.java:243-249`). Remplacer l'entrée de l'`ActionMap` après coup n'atteint donc pas les menus déjà construits (inféré).
- **Poster un `UndoableEdit` par opération distante** : il entrerait dans la pile locale. Exclu par le ticket 01.

## 5. Course à l'enregistrement (§6 du résumé)

- `save(String, …)` clone la maison dans l'EDT (`HomeController.java:2584`). L'écriture a lieu dans une tâche (`:2593-2600`). `updateSavedHome` passe par `invokeLater` (`:2636-2656`) (lu).
- Pendant ce temps, l'EDT tourne. Le dialogue de progression est modal et n'apparaît qu'après 200 ms (`swing/ThreadedTaskPanel.java:132-168`). Les opérations distantes continuent donc d'être appliquées (inféré).
- Une opération appliquée après le clone n'est pas dans le fichier. Le `setModified(false)` final l'efface pourtant de l'indicateur, quel que soit le mécanisme (inféré).
- Aucun événement de modèle ne marque le début de l'enregistrement. Le clone n'a pas d'écouteur (`Home.java:444`) (lu). Le plugin ne peut le détecter qu'en interceptant `SAVE`, `SAVE_AS`, `SAVE_AND_COMPRESS` et `SAVE_AS_AND_COMPRESS`, avec la même technique que `UNDO` au ticket 08. Il noterait le numéro de la dernière opération distante appliquée, puis rebasculerait au `false` final si ce numéro a avancé.
- La fermeture avec « Enregistrer » passe par `close()` (`:2498-2502`), appelée aussi par `windowClosing` (`HomeFramePane.java:207-209`), et pas par l'action `SAVE`. Après l'enregistrement, la fenêtre se ferme : chez l'invité, `destroy()` réécrit la copie locale (ticket 07) ; chez l'hôte, les opérations de cette fenêtre de temps manquent au fichier (inféré).

## 6. Effets sur la fermeture et la récupération (inféré des lectures du §1)

- **Fermeture d'une fenêtre** : « Enregistrer ? » tant qu'une opération distante n'est pas enregistrée, même après Ctrl+Z de toutes les modifications locales.
- **Quitter** : `exit()` demande confirmation dès qu'une maison est modifiée. Sur macOS, si une seule maison est modifiée, elle passe par `close()` et « Enregistrer ? ».
- **Titre** : `*` (ou point de la case de fermeture sur macOS) tant que `modified` est vrai.
- **Récupération automatique** : la maison modifiée est clonée et écrite à chaque tick (`AutoRecoveryManager.java:312`). Le `.recovered` couvre donc les opérations distantes jusqu'à l'enregistrement, puis disparaît au tick suivant. La copie locale de l'invité, écrite toutes les 5 min, remet `modified` à false. Entre deux opérations distantes, un tick de récupération peut donc supprimer le `.recovered` : la copie locale est alors à jour.
- **Fermeture automatique de la première maison vierge** (`SweetHome3D.java:448-450, 671-676`) : son écouteur se désinscrit au premier événement `MODIFIED`. Une maison qui reçoit des opérations distantes n'est donc plus fermée automatiquement.
