# Intercepter les actions d'annulation et d'enregistrement

Recherche du 2026-12-06 pour le ticket `19-interception-actions`. Question : sans réflexion, comment un plugin exécute-t-il son code juste avant et juste après chaque annulation et chaque rétablissement, quelle que soit l'origine (Ctrl+Z, menu, barre d'outils, menu contextuel), sous Windows, Linux et macOS ? Le même moyen couvre-t-il `SAVE*` et la fermeture avec « Enregistrer » ?

Sources :
- archive officielle `SweetHome3D-7.6.1-src.zip` (SourceForge, SHA-256 `b82de760…beee6`). Chemins relatifs à `src/com/eteks/sweethome3d/`, numéros de ligne de 7.6.1 ;
- archive 7.5 (`SweetHome3D-7.5-src`, SHA-256 `735ce7c7…12c6d`) : `ResourceAction`, `ControllerAction`, `HomeController`, `HomeView`, `HomeFramePane`, `MacOSXConfiguration`, `Plugin`, `PluginManager`, `HomePluginController`, `Home`, `ThreadedTaskController`, `ThreadedTaskPanel` identiques à 7.6.1 hormis l'en-tête de copyright (diff). `HomePane` ne diffère que par le bouton SourceForge de la barre d'outils (import ligne 216, deux lignes en 2641-2642) : en 7.5, ôter 1 aux numéros cités entre 216 et 2641, 3 au-delà ;
- sources Swing/AWT de Corretto 17.0.9 (`java.desktop`), pour `AbstractButton`, `Component` et `com.apple.laf.ScreenMenuItem`.

Étiquettes : **mesuré** = exécuté ici ; **lu** = lu dans la source citée ; **inféré** = conclusion tirée de la lecture, non exécutée. Environnement des mesures : macOS arm64, Corretto 17.0.9 (le JRE embarqué, Java 15.0.2, n'a pas de lanceur), jars de `SweetHome3D-7.5-macosx.dmg` et `SweetHome3D-7.6.1-macosx.dmg` officiels, `com.eteks.sweethome3d.no3D=true`, dossiers de préférences et de plugins isolés, plugin de test `.sh3p` jetable. Deux modes : Aqua avec barre de menus de l'écran (défaut macOS) et Metal sans barre de menus de l'écran, qui reproduit le câblage Swing de Windows et Linux (ces systèmes n'ont pas été mesurés eux-mêmes).

## Résumé

1. **Le plugin naît avant les menus, mais sans accès à la fenêtre** (mesuré, lu). `init()` s'exécute dans le constructeur de `HomePane`, après le remplissage de l'`ActionMap` et avant la barre de menus, la barre d'outils et les menus contextuels. Le plugin n'a alors aucune référence au `HomePane` : `getHomeController().getView()` en construirait un second. Remplacer les actions avant la construction des menus est donc impossible sans réflexion.
2. **Toutes les origines figent l'instance d'action à leur construction** (lu, mesuré). Menu, barre d'outils, menus contextuels du plan et de la liste des meubles enveloppent l'action prise dans l'`ActionMap` dans un décorateur `ResourceAction`. Ctrl+Z passe par l'accélérateur de l'élément du menu ; sous macOS, la barre de menus de l'écran rappelle `doClick` sur ce même élément. Remplacer seulement l'entrée de l'`ActionMap` n'atteint aucune de ces origines (mesuré : l'annulation passe, l'enveloppe n'est pas appelée).
3. **Mécanisme recommandé : réaiguiller les actions après la construction** (mesuré). Dans un `EventQueue.invokeLater` lancé depuis `init()` :
   - remplacer dans l'`ActionMap` `UNDO`, `REDO`, `SAVE`, `SAVE_AS`, `SAVE_AND_COMPRESS` et `CLOSE` par une action qui délègue tout à l'originale et encadre `actionPerformed` ;
   - parcourir la barre de menus de la fenêtre, ses composants et leurs menus contextuels, puis rebrancher chaque bouton dont l'action porte la marque posée sur l'originale (`setAction` avec un décorateur du même type autour de l'enveloppe).

   Mesuré en 7.5 et en 7.6.1, dans les deux modes : menu, bouton de barre d'outils, deux menus contextuels, Cmd+Z sur le plan et recherche dans l'`ActionMap` passent chacun une fois par « avant → annulation → après ». Les noms (« Annuler … ») et l'état activé suivent. Aucune réflexion : `HomePane`, `ResourceAction.MenuItemAction`, `PopupMenuItemAction` et `ToolBarAction` sont publiques.
4. **Les origines construites plus tard lisent déjà l'enveloppe** (lu, inféré). La vue 3D détachée relit l'`ActionMap` : la fenêtre séparée partage l'`ActionMap` et associe ses raccourcis à ses clés, et sous macOS multi-écran, une barre de menus neuve est construite au détachement. Le détachement à l'ouverture attend 500 ms, donc après le `invokeLater` du plugin.
5. **Aucune autre voie publique ne donne « avant » et « après »** (lu). Les écouteurs `UndoableEditListener` ne voient que les ajouts d'edits, pas les annulations. `HomeController` ne publie aucun événement d'annulation. Un `AWTEventListener` ne voit pas les `ActionEvent` des boutons. Un `EventQueue` poussé encadre tous les événements sans savoir lesquels annulent. Détail au §5.
6. **Enregistrement** (lu, mesuré). `SAVE`, `SAVE_AS` et `SAVE_AND_COMPRESS` passent par le même réaiguillage. `SAVE_AS_AND_COMPRESS` n'existe pas : ni `ActionType`, ni appelant de `saveAsAndCompress()`. Le clone de la maison a lieu dans l'appel de l'action, avant « après », et l'écriture se poursuit hors EDT (mesuré : `MODIFIED true→false` arrive après « après »). Noter le dernier `seq` distant appliqué dans « après » donne donc la coupure exacte du fichier. La fermeture avec « Enregistrer » passe par `close()` : couverte via `CLOSE` (menu, Ctrl+W), mais pas via la case de fermeture ni via « Quitter » de macOS, qui appellent `close()` directement. Pour ces deux voies, la règle du §6 reste prudente : la maison est redéclarée modifiée, ou la fenêtre se ferme.
7. **ADR 0006** : la décision tient. Une précision est à ajouter : l'enveloppe est posée par réaiguillage, différé après la construction de la fenêtre. « Avant » envoie la salve locale en attente, pour que la comparaison d'« après » ne voie que les effets de l'annulation. Le nombre d'origines rebranchées doit être vérifié à chaque version de SH3D (§3).

---

## 1. Cycle de vie du plugin et de la fenêtre (mesuré, lu)

Ordre du constructeur `HomePane(Home, UserPreferences, HomeController)` (`swing/HomePane.java:271-313`) :

| Étape | Ligne | Effet |
|---|---|---|
| `createActions` | 282 | `ControllerAction` de chaque `ActionType` mise dans l'`ActionMap` (`createAction`, `:596-608`) ; `UNDO`/`REDO` en 336-337, `CLOSE`/`SAVE*` en 325-328 |
| `createPluginActions(getPlugins())` | 284-286 | instanciation des plugins, `init()`, `getActions()` (`:705-715`) |
| `createMenuBar`, `setJMenuBar` | 295-296 | menus |
| `createToolBar` | 299 | barre d'outils |
| `createMainPane` | 300 | vues et menus contextuels (`:3192-3216` meubles, `:3328-3440` plan) |

Pile mesurée dans `init()` (7.5 et 7.6.1) : `PluginManager.getPlugins < HomePluginController.getPlugins < HomePane.<init> < SwingViewFactory.createHomeView < HomeController.getView < HomeFramePane.<init> < HomeFrameController.displayView < … HomeApplication.addHome`.

- `HomeController.getView()` n'affecte `homeView` qu'au retour de `createHomeView` (`viewcontroller/HomeController.java:373-376`). Pendant `init()`, l'appeler créerait un second `HomePane` (lu, déjà noté dans `sh3d-plugin-api.md`).
- `HomeFramePane` déplace la barre de menus du `HomePane` vers sa propre racine, sur tous les systèmes (`HomeFramePane.java:136-140`). La fenêtre est rendue visible dans le même événement (`:145`).
- Mesuré au premier `invokeLater` lancé depuis `init()` : `homePane.getJMenuBar() == null`, la fenêtre (`JFrameWithRootPane`) est visible et porte la barre de menus.

## 2. Comment chaque origine atteint l'action

| Origine | Construction | Instance appelée | Source |
|---|---|---|---|
| Menu Édition / Fichier | `addActionToMenu` : `new MenuItemAction(getActionMap().get(type))` | décorateur figé sur l'action d'origine | `HomePane.java:1405-1413`, `ResourceAction.java:243-301, 306` |
| Barre d'outils (`SAVE`, `UNDO`, `REDO`) | `new JButton(new ToolBarAction(action))` | idem | `HomePane.java:2571, 2578-2579, 2694-2722` |
| Menus contextuels du plan et des meubles | `new PopupMenuItemAction(action)` | idem | `HomePane.java:1462-1469, 3193-3194, 3329-3330` |
| Ctrl+Z, Ctrl+S, Ctrl+W | accélérateur de l'élément du menu (liaison clavier de la `JMenuBar`) | l'action de l'élément du menu | mesuré (Cmd+Z envoyé au plan) |
| Barre de menus de l'écran (macOS) | `ScreenMenuItem.actionPerformed` → `fMenuItem.doClick(0)` | l'action de l'élément du menu | `com/apple/laf/ScreenMenuItem.java:128-129` (JDK 17) |
| Vue 3D détachée, `JDialog` | `setActionMap(actionMap)` + raccourcis vers les clés `ActionType` (`CLOSE` exclu) | recherche dans l'`ActionMap` à chaque frappe | `HomePane.java:4167-4182` |
| Vue 3D détachée, `JFrame` (macOS multi-écran) | `createMenuBar` appelé au détachement | décorateur de l'entrée courante de l'`ActionMap` | `HomePane.java:4146` |

- Le décorateur garde l'action reçue dans un champ privé, et son `actionPerformed` est `final` (`ResourceAction.java:243-273`). Il transmet en revanche `getValue`, `putValue` et `setEnabled` à l'action décorée (`:278-296`) (lu).
- `ControllerAction.actionPerformed` appelle `HomeController.undo()` par `Method.invoke` (`swing/ControllerAction.java:123-126`). `undo()` et `redo()` ne sont appelés que par ces actions (`modified-apres-annulation.md` §1) (lu).
- `HomePane.setEnabled` et `setUndoRedoName` relisent l'`ActionMap` à chaque appel (`HomePane.java:2726-2769`). Une enveloppe placée dans l'`ActionMap` reçoit donc les mises à jour de nom et d'état, et doit les transmettre (lu, mesuré).
- Les menus contextuels ne sont construits qu'une fois. Les seuls menus reconstruits ensuite sont « Ouvrir récent » et les tris et colonnes des meubles, qui ne contiennent pas ces actions (lu).

## 3. Mécanisme recommandé : réaiguillage différé

Esquisse (inféré de la mesure, sur l'EDT) :

```java
// dans init()
EventQueue.invokeLater(() -> {
  HomePane pane = (HomePane) getHomeController().getView();
  ActionMap map = pane.getActionMap();
  for (ActionType t : EnumSet.of(UNDO, REDO, SAVE, SAVE_AS, SAVE_AND_COMPRESS, CLOSE)) {
    Action original = map.get(t);
    original.putValue(MARK, t);              // lisible à travers les décorateurs
    map.put(t, new Intercepted(t, original)); // délègue tout, encadre actionPerformed (try/finally)
  }
  Window w = SwingUtilities.getWindowAncestor(pane);
  walk(((RootPaneContainer) w).getRootPane().getJMenuBar());
  walk(w);
});

void walk(Component c) {
  if (c instanceof AbstractButton) rewire((AbstractButton) c);
  if (c instanceof JMenu) for (Component m : ((JMenu) c).getMenuComponents()) walk(m);
  if (c instanceof JComponent && ((JComponent) c).getComponentPopupMenu() != null)
    walk(((JComponent) c).getComponentPopupMenu());
  if (c instanceof Container && !(c instanceof JMenu)) for (Component k : ((Container) c).getComponents()) walk(k);
}

void rewire(AbstractButton b) {           // ignorer les actions déjà rebranchées
  Action a = b.getAction();
  Object t = a == null ? null : a.getValue(MARK);
  if (!(t instanceof ActionType)) return;
  Action w = map.get(t);
  b.setAction(a instanceof ResourceAction.PopupMenuItemAction ? new ResourceAction.PopupMenuItemAction(w)
            : a instanceof ResourceAction.MenuItemAction      ? new ResourceAction.MenuItemAction(w)
            : new ResourceAction.ToolBarAction(w));
}
```

- **`Intercepted`** : implémente `Action` et transmet `getValue`, `putValue`, `isEnabled`, `setEnabled` et l'inscription des `PropertyChangeListener` à l'originale. Les décorateurs de SH3D écoutent donc l'originale, et nom et état suivent (mesuré).
- **`setAction`** retire l'ancien décorateur des `ActionListener` du bouton avant d'ajouter le nouveau (`javax/swing/AbstractButton.java:1069-1089`) : l'action ne part qu'une fois (mesuré). Le décorateur conserve le filtrage par plateforme : pas d'icône ni de mnémonique dans les menus macOS, pas d'accélérateur dans les menus contextuels macOS.
- **Contrôle à l'installation** : le parcours doit trouver, pour `UNDO` et `REDO`, un élément de menu, un bouton et deux éléments de menu contextuel ; pour `SAVE`, un élément de menu et un bouton ; pour `SAVE_AS`, `SAVE_AND_COMPRESS` et `CLOSE`, un élément de menu (mesuré, 7.5 et 7.6.1). Un écart doit être journalisé. Un test d'intégration doit le vérifier à chaque version de SH3D visée.
- **Usage pour l'ADR 0006** (inféré) : « avant » envoie la salve locale en attente (comparaison immédiate, comme avant d'appliquer une salve distante, ADR 0005) et passe en mode annulation. « Après » compare les objets touchés avec le filtre par dernier écrivain, puis quitte le mode. Aucune salve distante ne s'intercale : l'annulation s'exécute d'un bloc dans l'événement, sans boucle modale. `UNDO`/`REDO` sont d'ailleurs désactivées pendant un geste en cours (`HomeController.java:1259-1263`).
- **Double événement** : `ResourceAction.isActionValid` ignore un doublon d'accélérateur sous macOS avec Java 1.7 à 9 et un clavier non latin (`ResourceAction.java:196-224`). Le JRE embarqué des versions 7.5 et 7.6.1 pour macOS est un Java 15.0.2 (fichier `release`) : ce filtre est inactif. S'il jouait, « avant/après » encadrerait une annulation vide, sans dommage (inféré).

## 4. Mesures

Dix edits postés par `getUndoableEditSupport()`, puis chaque origine déclenchée une fois. Trace de l'enveloppe et de `undo()` des edits :

| Origine | Réaiguillage complet | `ActionMap` seule |
|---|---|---|
| Élément du menu Édition (`doClick`) | avant → `edit.undo 9` → après | `edit.undo 9` seul |
| Bouton de barre d'outils | avant → `edit.undo 8` → après | `edit.undo 8` seul |
| Menu contextuel (meubles, plan) | avant → `edit.undo 7` / `6` → après | `edit.undo 7` / `6` seuls |
| `meta pressed Z` envoyé au plan (`MultipleLevelsPlanPanel`) | avant → `edit.undo 5` → après | `edit.undo 5` seul |
| `map.get(REDO).actionPerformed` (chemin de la vue détachée) | avant → `edit.redo 5` → après | idem |
| Élément de menu `SAVE`, maison nommée | avant → après, puis `MODIFIED true→false` à l'événement suivant, fichier écrit | `MODIFIED true→false` seul |

Résultats identiques en 7.5 (Aqua et Metal) et en 7.6.1 (Aqua). Texte des éléments rebranchés après l'annulation : « Annuler probe5 ». Non mesuré : le Cmd+Z natif de la barre de menus de l'écran (il faudrait un `Robot`). Son chemin aboutit au même `doClick` (§2, lu).

## 5. Pistes écartées

- **Remplacer l'entrée de l'`ActionMap` seule** : n'atteint que la vue 3D détachée (§4).
- **Remplacer avant la construction des menus** : pas de référence au `HomePane` dans `init()` (§1).
- **Écouter l'instance partagée** : `Action` n'a pas d'écouteur d'exécution. Ses `PropertyChangeEvent` (`enabled`, `Name`) arrivent après l'annulation, mais aussi à chaque nouvel edit (`HomeController.java:1112-1122`) et à chaque changement de mode (`:1259-1267`), et ne donnent pas d'« avant » (lu).
- **`ActionListener` ajouté à chaque bouton** : notifié avant l'action, car les écouteurs le sont du dernier au premier (`AbstractButton.java:1952-1975`). Mais il n'y a pas d'« après », et la vue détachée échappe à ce chemin. Le réaiguillage coûte le même parcours (lu).
- **`UndoableEditListener`** : il ne reçoit que `postEdit`. L'`UndoManager` est privé et inscrit en premier (`HomeController.java:209-210`) : il reçoit l'instance de l'edit avant le plugin, qui ne peut pas l'envelopper (lu).
- **Événement du modèle** : `undo()` finit par `home.setModified(…)`, qui ne notifie qu'en cas de changement. Aucun autre signal (lu).
- **`Toolkit.addAWTEventListener`** : voit les événements d'entrée avant leur traitement (`java/awt/Component.java:4907` avant `:5001`), mais ni les `ActionEvent` des boutons, émis directement, ni le menu natif de macOS. **`EventQueue.push`** : encadre tout événement de l'EDT, de toute fenêtre, sans savoir lequel annule. Les deux sont globaux à la JVM (lu, inféré).

## 6. Enregistrement et fermeture

- **Actions** : `CLOSE`, `SAVE`, `SAVE_AS` et `SAVE_AND_COMPRESS` sont créées comme `UNDO` (`HomePane.java:325-328`) et rebranchées par le même parcours (§3). `HomeView.ActionType` n'a pas de `SAVE_AS_AND_COMPRESS` (`viewcontroller/HomeView.java:41-42`), et `HomeController.saveAsAndCompress()` (`:2564`) n'a aucun appelant dans les sources (lu).
- **Coupure** : `save(String, …)` clone la maison dans l'EDT puis confie l'écriture à un exécuteur (`HomeController.java:2572-2630`). Entre le clone et le retour de l'action, aucune boucle d'événements ne tourne. Les dialogues (choix du fichier pour « Enregistrer sous », version plus récente, « Enregistrer ? ») viennent avant le clone, et les salves appliquées pendant ces dialogues sont dans le fichier (lu, inféré). Le `seq` de la dernière salve distante appliquée, lu dans « après », est donc exactement le contenu du fichier. Ordre mesuré : après `SAVE`, puis `MODIFIED true→false` dans un événement ultérieur (`updateSavedHome`, `:2636-2656`).
- **Règle pour le ticket 16** (inféré) : au passage de `modified` à false, si le dernier `seq` appliqué dépasse celui noté dans « après », rebasculer `VIDEO_QUALITY` (`modified-apres-annulation.md` §3) dans un `invokeLater`, pour éviter la réentrance de l'écouteur `MODIFIED`. Si l'enregistrement est annulé ou échoue, la marque reste sans effet. Elle est écrasée par l'enregistrement suivant.
- **Fermeture avec « Enregistrer »** : `close()` appelle `save(…, closeTask)` (`HomeController.java:2498-2502`). Trois voies y mènent :
  - l'action `CLOSE` (menu, Ctrl+W), rebranchée ;
  - la case de fermeture, par `windowClosing` (`HomeFramePane.java:207-209`) ;
  - « Quitter » de macOS quand une seule maison est modifiée (`MacOSXConfiguration.java:354-377`).

  Les deux dernières ne passent par aucune action. Les couvrir demanderait un `AWTEventListener` global (case de fermeture) ou le remplacement du gestionnaire « Quitter » de SH3D : écartés. Sans marque fraîche, la règle compare à un `seq` ancien et rebascule par prudence. De toute façon, `closeTask` retire la maison juste après `setModified(false)`. Reste chez l'hôte la limite du ticket 16 §5 : les salves appliquées pendant l'écriture de fermeture manquent à son fichier. Chez l'invité, `destroy()` réécrit la copie locale (ticket 07).

## 7. Limites

- Le réaiguillage repose sur des classes publiques mais non documentées comme API de plugin (`HomePane`, décorateurs de `ResourceAction`) et sur la composition des menus. Le contrôle du §3 détecte une origine nouvelle ou disparue.
- Un composant qui aurait capturé l'action d'origine avant le `invokeLater` du plugin, par exemple un autre plugin, échappe au réaiguillage. Rien de tel dans SH3D 7.5 et 7.6.1 (lu).
- Les mesures Metal reproduisent le câblage Swing de Windows et Linux. Elles n'ont pas été faites sur ces systèmes.
