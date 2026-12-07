# Enregistrement et récupération automatique dans Sweet Home 3D

Recherche du 2026-12-05 pour le ticket `07-copie-locale-invite`. Sources : archive officielle `SweetHome3D-7.6.1-src.zip` (SourceForge). Chemins relatifs à `src/com/eteks/sweethome3d/`. « inféré » = déduit, non lu tel quel.

## 1. Récupération automatique (`io/AutoRecoveryManager`)

- **Démarrage** : créé au lancement (`SweetHome3D.java:504`). Les homes récupérés sont rouverts sans dialogue, par un simple `addHome` (`AutoRecoveryManager.java:210-229`).
- **Ce qui est écrit** : à chaque tick, tous les homes ouverts sont clonés dans l'EDT, puis écrits dans un thread de priorité minimale (`:257-277`, `:85-91`). Seuls les homes où `isModified()` est vrai sont écrits. Pour les autres, le `.recovered` existant est supprimé (`:312`, `:338-340`). Les homes sans nom sont aussi couverts (`:306-308`).
- **Intervalle** : préférence `autoSaveDelayForRecovery`, 10 min par défaut (`io/DefaultUserPreferences.properties:90`). Une valeur `<= 0` désactive la récupération (`:239-240`). Dans les Préférences, une case à cocher et un réglage de 1 à 60 min (`swing/UserPreferencesPanel.java:766-807`).
- **Dossier** : `<dossier d'application>/recovery` (`:64,365-370`). Sur macOS : `~/Library/Application Support/eTeks/Sweet Home 3D/recovery`.
- **Nom du fichier** :
  - `<nom de fichier>.recovered`, ou `<UUID>-<nom de fichier>.recovered` si ce fichier existe déjà ;
  - `<UUID>.recovered` pour un home sans nom (`:299-309`) ;
  - le fichier est verrouillé après écriture (`:315-334`).
- **Suppression** : le fichier est supprimé à la fermeture du home, y compris après « Ne pas enregistrer » (`:104-123`). Après un enregistrement, il disparaît au tick suivant, puisque le home n'est plus modifié. Une course reste possible : un `.recovered` peut survivre à une sortie propre (inféré, `:96-101`).
- **Au lancement suivant** :
  - `name` reprend le chemin d'origine, `recovered = true`, `modified = false` ;
  - le titre affiche « [Récupéré] » (`:137-170`, `HomeFramePane.java:477-478`) ;
  - si un home de même nom est déjà ouvert, le home récupéré est ouvert sans nom (`:215-218`).
- **Exclure un home** : aucune API ne le permet. Un home dont `modified` reste à false n'est simplement pas écrit.

## 2. Enregistrer, Enregistrer sous, fermer (`viewcontroller/HomeController`)

- **Choix du chemin** : `save()` passe par `saveAs()` si `name == null` ou si le home est `repaired`. Sinon il écrit directement sur `name` (`:2519-2526`).
- **Dialogues possibles** :
  - confirmation d'écrasement ;
  - avertissement « home plus récent », seulement si `version > CURRENT_VERSION` (`:2578-2580`) ;
  - erreurs, dont le disque plein (`:2585-2626`).
- **Écriture** : clone dans l'EDT, puis écriture dans une tâche avec barre de progression (`:2584,2593-2630`).
- **Après succès** : `setName(path)`, `setModified(false)`, `setRecovered(false)`, `setRepaired(false)`, mise à jour des récents (`:2638-2656`, `:2398-2410`).
- **Fermeture d'une fenêtre** :
  - si le home est `modified`, `recovered` ou `repaired`, SH3D propose Enregistrer / Ne pas enregistrer / Annuler (`:2498-2503`) ;
  - aucun point d'accroche officiel pour un plugin ;
  - `Plugin.destroy()` est appelé sur l'événement `DELETE` du home (`plugin/PluginManager.java:359-370`), donc après la réponse et l'enregistrement éventuel.
- **Quitter** : `exit()` n'affiche qu'une confirmation, sans proposer d'enregistrer, puis ferme tous les homes (`:2872-2887`).
- **Fermeture automatique** : le premier home sans nom et non modifié est fermé dès qu'un home nommé s'ouvre (`SweetHome3D.java:448-450,640-676`).

## 3. Écrire un home sans interface

- **API** : `HomeApplication.getHomeRecorder()` puis `HomeRecorder.writeHome(Home, String)` (`model/HomeRecorder.java:46`).
- **Façon de faire** : cloner dans l'EDT, puis écrire le clone hors EDT, comme SH3D.
- **Effets sur le home** :
  - `name`, `modified` et `recovered` ne changent pas ; `version` passe à `CURRENT_VERSION` ;
  - le nom enregistré dans le fichier est `home.getName()` ;
  - ni les récents ni le titre ne sont mis à jour.
- **Écriture non atomique** : le home est d'abord écrit dans un fichier temporaire, puis l'espace disque est vérifié. Le temporaire est ensuite recopié en écrasant la cible, sans renommage (`io/HomeFileRecorder.java:183-287`). Un crash pendant cette copie laisse la cible tronquée (inféré).

## 4. Nom, titre et `MODIFIED`

- **Nom** : un `setName(path)` fait par le plugin suffit. Ctrl+S écrit ensuite sur ce chemin sans dialogue (`HomeController.java:2520-2526`).
- **Titre** : il suit `NAME`, `MODIFIED`, `RECOVERED` et `REPAIRED` (`HomeFramePane.java:244-252`).
- **Ce qui passe `MODIFIED` à true** :
  - l'écouteur des edits annulables (`HomeController.java:1111-1124`) ;
  - quelques propriétés non annulables : caméras stockées, réglages vidéo, vues détachées (`:693-705`).

  Une modification appliquée sans edit ne marque donc pas le home comme modifié (inféré).
- **Piège** : `undo()` et `redo()` recalculent `modified` à partir de champs privés (`:1471,1490`). Un `setModified(true)` du plugin peut donc être effacé par une annulation.

## 5. Dossier proposé par « Enregistrer »

- SH3D mémorise le dernier dossier dans `java.util.prefs`, sous `lastDirectory#<type>` et `lastDefaultDirectory` (`SweetHome3D.java:286,943-995`).
- `UserPreferences` n'a pas de dossier des maisons par défaut.
- Sans dossier mémorisé, c'est le défaut de l'OS ou du sélecteur Java qui s'applique (inféré).

## 6. Version Mac App Store

- **Sandbox** : l'application est sandboxée, plugins compris. E. Puybaret, forum : « any Java plug-in is sandboxed too » ([post 22097](https://www.sweethome3d.com/support/forum/printpost_post,22097)). Un plugin ne peut écrire que dans `~/Library/Containers/` ou là où un dialogue l'autorise ([post 47769](https://www.sweethome3d.com/support/forum/printpost_post,47769), [post 53372](https://www.sweethome3d.com/support/forum/printpost_post,53372)).
- **`user.home`** : il pointe sur le conteneur `~/Library/Containers/com.eteks.sweethome3d.SweetHome3D/Data` (OpenJDK, `java_props_macosx.c`, `setUserHome`).
- **Accès hors du conteneur** : il faut une sélection par l'utilisateur, un bookmark ou un entitlement ([Apple](https://developer.apple.com/documentation/security/accessing-files-from-the-macos-app-sandbox)).
- **Non vérifié** :
  - les entitlements réels de la version MAS (absents de l'archive source) ;
  - en particulier, s'il y a un droit d'écoute réseau, nécessaire à l'hôte.
