# Intercepting the undo and save actions

Research of 2026-12-06 for ticket `19-action-interception`. Question: without reflection, how does a plugin run its code right before and right after each undo and each redo, whatever the origin (Ctrl+Z, menu, toolbar, context menu), on Windows, Linux and macOS? Does the same means cover `SAVE*` and closing with "Save"?

Sources:
- official archive `SweetHome3D-7.6.1-src.zip` (SourceForge, SHA-256 `b82de760…beee6`). Paths relative to `src/com/eteks/sweethome3d/`, line numbers from 7.6.1;
- 7.5 archive (`SweetHome3D-7.5-src`, SHA-256 `735ce7c7…12c6d`): `ResourceAction`, `ControllerAction`, `HomeController`, `HomeView`, `HomeFramePane`, `MacOSXConfiguration`, `Plugin`, `PluginManager`, `HomePluginController`, `Home`, `ThreadedTaskController`, `ThreadedTaskPanel` identical to 7.6.1 except for the copyright header (diff). `HomePane` only differs by the SourceForge toolbar button (import line 216, two lines at 2641-2642): in 7.5, subtract 1 from the line numbers cited between 216 and 2641, 3 beyond;
- Swing/AWT sources of Corretto 17.0.9 (`java.desktop`), for `AbstractButton`, `Component` and `com.apple.laf.ScreenMenuItem`.

Labels: **measured** = executed here; **read** = read in the cited source; **inferred** = conclusion drawn from reading, not executed. Measurement environment: macOS arm64, Corretto 17.0.9 (the embedded JRE, Java 15.0.2, has no launcher), jars from the official `SweetHome3D-7.5-macosx.dmg` and `SweetHome3D-7.6.1-macosx.dmg`, `com.eteks.sweethome3d.no3D=true`, isolated preferences and plugins folders, throwaway `.sh3p` test plugin. Two modes: Aqua with the screen menu bar (macOS default) and Metal without the screen menu bar, which reproduces the Swing wiring of Windows and Linux (those systems were not measured themselves).

## Summary

1. **The plugin is born before the menus, but without access to the window** (measured, read). `init()` runs in the `HomePane` constructor, after the `ActionMap` is filled and before the menu bar, the toolbar and the context menus. The plugin then has no reference to the `HomePane`: `getHomeController().getView()` would build a second one. Replacing the actions before the menus are built is therefore impossible without reflection.
2. **All origins freeze the action instance when they are built** (read, measured). Menu, toolbar, and the context menus of the plan and of the furniture list wrap the action taken from the `ActionMap` in a `ResourceAction` decorator. Ctrl+Z goes through the menu item's accelerator; on macOS, the screen menu bar calls `doClick` on that same item. Replacing only the `ActionMap` entry reaches none of these origins (measured: the undo goes through, the wrapper is not called).
3. **Recommended mechanism: rewire the actions after construction** (measured). In an `EventQueue.invokeLater` launched from `init()`:
   - replace `UNDO`, `REDO`, `SAVE`, `SAVE_AS`, `SAVE_AND_COMPRESS` and `CLOSE` in the `ActionMap` with an action that delegates everything to the original and wraps `actionPerformed`;
   - walk the window's menu bar, its components and their context menus, then rewire each button whose action carries the mark placed on the original (`setAction` with a decorator of the same type around the wrapper).

   Measured in 7.5 and 7.6.1, in both modes: menu, toolbar button, two context menus, Cmd+Z on the plan and lookup in the `ActionMap` each go once through "before → undo → after". The names ("Undo …") and the enabled state follow. No reflection: `HomePane`, `ResourceAction.MenuItemAction`, `PopupMenuItemAction` and `ToolBarAction` are public.
4. **Origins built later already read the wrapper** (read, inferred). The detached 3D view re-reads the `ActionMap`: the separate window shares the `ActionMap` and binds its shortcuts to its keys, and on macOS multi-screen, a new menu bar is built on detaching. Detaching at opening waits 500 ms, so after the plugin's `invokeLater`.
5. **No other public path gives "before" and "after"** (read). `UndoableEditListener` listeners only see edit additions, not undos. `HomeController` publishes no undo event. An `AWTEventListener` does not see buttons' `ActionEvent`s. A pushed `EventQueue` wraps all events without knowing which ones undo. Details in §5.
6. **Saving** (read, measured). `SAVE`, `SAVE_AS` and `SAVE_AND_COMPRESS` go through the same rewiring. `SAVE_AS_AND_COMPRESS` does not exist: neither an `ActionType` nor a caller of `saveAsAndCompress()`. The home is cloned within the action call, before "after", and the write continues off the EDT (measured: `MODIFIED true→false` arrives after "after"). Recording the last remote `seq` applied in "after" therefore gives the exact cut of the file. Closing with "Save" goes through `close()`: covered via `CLOSE` (menu, Ctrl+W), but not via the close box nor via macOS "Quit", which call `close()` directly. For these two paths, the rule of §6 stays cautious: the home is declared modified again, or the window closes.
7. **ADR 0006**: the decision holds. One clarification is to be added: the wrapper is installed by rewiring, deferred until after the window is built. "Before" sends the pending local batch, so that the comparison in "after" only sees the effects of the undo. The number of rewired origins must be checked for each SH3D version (§3).

---

## 1. Lifecycle of the plugin and of the window (measured, read)

Order of the `HomePane(Home, UserPreferences, HomeController)` constructor (`swing/HomePane.java:271-313`):

| Step | Line | Effect |
|---|---|---|
| `createActions` | 282 | `ControllerAction` of each `ActionType` put in the `ActionMap` (`createAction`, `:596-608`); `UNDO`/`REDO` at 336-337, `CLOSE`/`SAVE*` at 325-328 |
| `createPluginActions(getPlugins())` | 284-286 | plugin instantiation, `init()`, `getActions()` (`:705-715`) |
| `createMenuBar`, `setJMenuBar` | 295-296 | menus |
| `createToolBar` | 299 | toolbar |
| `createMainPane` | 300 | views and context menus (`:3192-3216` furniture, `:3328-3440` plan) |

Stack measured in `init()` (7.5 and 7.6.1): `PluginManager.getPlugins < HomePluginController.getPlugins < HomePane.<init> < SwingViewFactory.createHomeView < HomeController.getView < HomeFramePane.<init> < HomeFrameController.displayView < … HomeApplication.addHome`.

- `HomeController.getView()` only assigns `homeView` when `createHomeView` returns (`viewcontroller/HomeController.java:373-376`). During `init()`, calling it would create a second `HomePane` (read, already noted in `sh3d-plugin-api.md`).
- `HomeFramePane` moves the `HomePane`'s menu bar to its own root, on all systems (`HomeFramePane.java:136-140`). The window is made visible in the same event (`:145`).
- Measured at the first `invokeLater` launched from `init()`: `homePane.getJMenuBar() == null`, the window (`JFrameWithRootPane`) is visible and carries the menu bar.

## 2. How each origin reaches the action

| Origin | Construction | Instance called | Source |
|---|---|---|---|
| Edit / File menu | `addActionToMenu`: `new MenuItemAction(getActionMap().get(type))` | decorator frozen on the original action | `HomePane.java:1405-1413`, `ResourceAction.java:243-301, 306` |
| Toolbar (`SAVE`, `UNDO`, `REDO`) | `new JButton(new ToolBarAction(action))` | same | `HomePane.java:2571, 2578-2579, 2694-2722` |
| Context menus of the plan and of the furniture | `new PopupMenuItemAction(action)` | same | `HomePane.java:1462-1469, 3193-3194, 3329-3330` |
| Ctrl+Z, Ctrl+S, Ctrl+W | accelerator of the menu item (key binding of the `JMenuBar`) | the menu item's action | measured (Cmd+Z sent to the plan) |
| Screen menu bar (macOS) | `ScreenMenuItem.actionPerformed` → `fMenuItem.doClick(0)` | the menu item's action | `com/apple/laf/ScreenMenuItem.java:128-129` (JDK 17) |
| Detached 3D view, `JDialog` | `setActionMap(actionMap)` + shortcuts to the `ActionType` keys (`CLOSE` excluded) | lookup in the `ActionMap` on each keystroke | `HomePane.java:4167-4182` |
| Detached 3D view, `JFrame` (macOS multi-screen) | `createMenuBar` called on detaching | decorator of the current `ActionMap` entry | `HomePane.java:4146` |

- The decorator keeps the received action in a private field, and its `actionPerformed` is `final` (`ResourceAction.java:243-273`). It does however forward `getValue`, `putValue` and `setEnabled` to the decorated action (`:278-296`) (read).
- `ControllerAction.actionPerformed` calls `HomeController.undo()` through `Method.invoke` (`swing/ControllerAction.java:123-126`). `undo()` and `redo()` are only called by these actions (`modified-after-undo.md` §1) (read).
- `HomePane.setEnabled` and `setUndoRedoName` re-read the `ActionMap` on each call (`HomePane.java:2726-2769`). A wrapper placed in the `ActionMap` therefore receives the name and state updates, and must forward them (read, measured).
- The context menus are built only once. The only menus rebuilt later are "Open recent" and the furniture sorts and columns, which do not contain these actions (read).

## 3. Recommended mechanism: deferred rewiring

Sketch (inferred from the measurement, on the EDT):

```java
// in init()
EventQueue.invokeLater(() -> {
  HomePane pane = (HomePane) getHomeController().getView();
  ActionMap map = pane.getActionMap();
  for (ActionType t : EnumSet.of(UNDO, REDO, SAVE, SAVE_AS, SAVE_AND_COMPRESS, CLOSE)) {
    Action original = map.get(t);
    original.putValue(MARK, t);              // readable through the decorators
    map.put(t, new Intercepted(t, original)); // delegates everything, wraps actionPerformed (try/finally)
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

void rewire(AbstractButton b) {           // skip actions already rewired
  Action a = b.getAction();
  Object t = a == null ? null : a.getValue(MARK);
  if (!(t instanceof ActionType)) return;
  Action w = map.get(t);
  b.setAction(a instanceof ResourceAction.PopupMenuItemAction ? new ResourceAction.PopupMenuItemAction(w)
            : a instanceof ResourceAction.MenuItemAction      ? new ResourceAction.MenuItemAction(w)
            : new ResourceAction.ToolBarAction(w));
}
```

- **`Intercepted`**: implements `Action` and forwards `getValue`, `putValue`, `isEnabled`, `setEnabled` and `PropertyChangeListener` registration to the original. SH3D's decorators therefore listen to the original, and name and state follow (measured).
- **`setAction`** removes the old decorator from the button's `ActionListener`s before adding the new one (`javax/swing/AbstractButton.java:1069-1089`): the action fires only once (measured). The decorator keeps the per-platform filtering: no icon or mnemonic in macOS menus, no accelerator in macOS context menus.
- **Check at installation**: the walk must find, for `UNDO` and `REDO`, a menu item, a button and two context menu items; for `SAVE`, a menu item and a button; for `SAVE_AS`, `SAVE_AND_COMPRESS` and `CLOSE`, a menu item (measured, 7.5 and 7.6.1). A discrepancy must be logged. An integration test must check it for each targeted SH3D version.
- **Use for ADR 0006** (inferred): "before" sends the pending local batch (immediate comparison, as before applying a remote batch, ADR 0005) and enters undo mode. "After" compares the touched objects with the last-writer filter, then leaves the mode. No remote batch gets in between: the undo runs in one go within the event, without a modal loop. `UNDO`/`REDO` are moreover disabled during an ongoing gesture (`HomeController.java:1259-1263`).
- **Double event**: `ResourceAction.isActionValid` ignores a duplicate accelerator on macOS with Java 1.7 to 9 and a non-Latin keyboard (`ResourceAction.java:196-224`). The embedded JRE of versions 7.5 and 7.6.1 for macOS is Java 15.0.2 (`release` file): this filter is inactive. If it applied, "before/after" would wrap an empty undo, without harm (inferred).

## 4. Measurements

Ten edits posted through `getUndoableEditSupport()`, then each origin triggered once. Trace of the wrapper and of the edits' `undo()`:

| Origin | Full rewiring | `ActionMap` only |
|---|---|---|
| Edit menu item (`doClick`) | before → `edit.undo 9` → after | `edit.undo 9` alone |
| Toolbar button | before → `edit.undo 8` → after | `edit.undo 8` alone |
| Context menu (furniture, plan) | before → `edit.undo 7` / `6` → after | `edit.undo 7` / `6` alone |
| `meta pressed Z` sent to the plan (`MultipleLevelsPlanPanel`) | before → `edit.undo 5` → after | `edit.undo 5` alone |
| `map.get(REDO).actionPerformed` (detached view path) | before → `edit.redo 5` → after | same |
| `SAVE` menu item, named home | before → after, then `MODIFIED true→false` at the next event, file written | `MODIFIED true→false` alone |

Identical results in 7.5 (Aqua and Metal) and in 7.6.1 (Aqua). Text of the rewired items after the undo: "Annuler probe5". Not measured: the native Cmd+Z of the screen menu bar (it would need a `Robot`). Its path ends in the same `doClick` (§2, read).

## 5. Rejected leads

- **Replacing only the `ActionMap` entry**: only reaches the detached 3D view (§4).
- **Replacing before the menus are built**: no reference to the `HomePane` in `init()` (§1).
- **Listening to the shared instance**: `Action` has no execution listener. Its `PropertyChangeEvent`s (`enabled`, `Name`) arrive after the undo, but also on each new edit (`HomeController.java:1112-1122`) and on each mode change (`:1259-1267`), and give no "before" (read).
- **`ActionListener` added to each button**: notified before the action, since listeners are notified from last to first (`AbstractButton.java:1952-1975`). But there is no "after", and the detached view escapes this path. Rewiring costs the same walk (read).
- **`UndoableEditListener`**: it only receives `postEdit`. The `UndoManager` is private and registered first (`HomeController.java:209-210`): it receives the edit instance before the plugin, which cannot wrap it (read).
- **Model event**: `undo()` ends with `home.setModified(…)`, which only notifies on change. No other signal (read).
- **`Toolkit.addAWTEventListener`**: sees input events before they are processed (`java/awt/Component.java:4907` before `:5001`), but neither buttons' `ActionEvent`s, emitted directly, nor the native macOS menu. **`EventQueue.push`**: wraps every EDT event, from every window, without knowing which one undoes. Both are global to the JVM (read, inferred).

## 6. Saving and closing

- **Actions**: `CLOSE`, `SAVE`, `SAVE_AS` and `SAVE_AND_COMPRESS` are created like `UNDO` (`HomePane.java:325-328`) and rewired by the same walk (§3). `HomeView.ActionType` has no `SAVE_AS_AND_COMPRESS` (`viewcontroller/HomeView.java:41-42`), and `HomeController.saveAsAndCompress()` (`:2564`) has no caller in the sources (read).
- **Cut**: `save(String, …)` clones the home in the EDT then hands the write to an executor (`HomeController.java:2572-2630`). Between the clone and the return of the action, no event loop runs. The dialogs (file choice for "Save as", newer version, "Save?") come before the clone, and batches applied during these dialogs are in the file (read, inferred). The `seq` of the last remote batch applied, read in "after", is therefore exactly the content of the file. Measured order: after `SAVE`, then `MODIFIED true→false` in a later event (`updateSavedHome`, `:2636-2656`).
- **Rule for ticket 16** (inferred): when `modified` goes to false, if the last applied `seq` exceeds the one recorded in "after", toggle `VIDEO_QUALITY` again (`modified-after-undo.md` §3) in an `invokeLater`, to avoid reentrancy of the `MODIFIED` listener. If the save is cancelled or fails, the mark has no effect. It is overwritten by the next save.
- **Closing with "Save"**: `close()` calls `save(…, closeTask)` (`HomeController.java:2498-2502`). Three paths lead there:
  - the `CLOSE` action (menu, Ctrl+W), rewired;
  - the close box, through `windowClosing` (`HomeFramePane.java:207-209`);
  - macOS "Quit" when a single home is modified (`MacOSXConfiguration.java:354-377`).

  The last two go through no action. Covering them would require a global `AWTEventListener` (close box) or replacing SH3D's "Quit" handler: rejected. Without a fresh mark, the rule compares with an old `seq` and toggles again out of caution. In any case, `closeTask` removes the home right after `setModified(false)`. On the host, the limit of ticket 16 §5 remains: batches applied during the closing write are missing from its file. On the guest, `destroy()` rewrites the local copy (ticket 07).

## 7. Limits

- The rewiring relies on classes that are public but not documented as plugin API (`HomePane`, `ResourceAction` decorators) and on the composition of the menus. The check of §3 detects a new or missing origin.
- A component that would have captured the original action before the plugin's `invokeLater`, for example another plugin, escapes the rewiring. Nothing of the kind in SH3D 7.5 and 7.6.1 (read).
- The Metal measurements reproduce the Swing wiring of Windows and Linux. They were not made on those systems.
