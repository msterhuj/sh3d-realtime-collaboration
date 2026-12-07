# Saving and auto-recovery in Sweet Home 3D

Research of 2026-12-05 for ticket `07-guest-local-copy`. Sources: official archive `SweetHome3D-7.6.1-src.zip` (SourceForge). Paths relative to `src/com/eteks/sweethome3d/`. "inferred" = deduced, not read as such.

## 1. Auto-recovery (`io/AutoRecoveryManager`)

- **Startup**: created at launch (`SweetHome3D.java:504`). Recovered homes are reopened without a dialog, through a plain `addHome` (`AutoRecoveryManager.java:210-229`).
- **What is written**: on each tick, all open homes are cloned in the EDT, then written in a minimum-priority thread (`:257-277`, `:85-91`). Only homes where `isModified()` is true are written. For the others, the existing `.recovered` is deleted (`:312`, `:338-340`). Unnamed homes are covered too (`:306-308`).
- **Interval**: preference `autoSaveDelayForRecovery`, 10 min by default (`io/DefaultUserPreferences.properties:90`). A value `<= 0` disables recovery (`:239-240`). In the Preferences, a checkbox and a setting from 1 to 60 min (`swing/UserPreferencesPanel.java:766-807`).
- **Folder**: `<application folder>/recovery` (`:64,365-370`). On macOS: `~/Library/Application Support/eTeks/Sweet Home 3D/recovery`.
- **File name**:
  - `<file name>.recovered`, or `<UUID>-<file name>.recovered` if that file already exists;
  - `<UUID>.recovered` for an unnamed home (`:299-309`);
  - the file is locked after writing (`:315-334`).
- **Deletion**: the file is deleted when the home is closed, including after "Don't save" (`:104-123`). After a save, it disappears at the next tick, since the home is no longer modified. A race remains possible: a `.recovered` can survive a clean exit (inferred, `:96-101`).
- **At the next launch**:
  - `name` takes back the original path, `recovered = true`, `modified = false`;
  - the title shows "[Recovered]" (`:137-170`, `HomeFramePane.java:477-478`);
  - if a home with the same name is already open, the recovered home is opened unnamed (`:215-218`).
- **Excluding a home**: no API allows it. A home whose `modified` stays false is simply not written.

## 2. Save, Save as, close (`viewcontroller/HomeController`)

- **Choice of path**: `save()` goes through `saveAs()` if `name == null` or if the home is `repaired`. Otherwise it writes directly to `name` (`:2519-2526`).
- **Possible dialogs**:
  - overwrite confirmation;
  - "newer home" warning, only if `version > CURRENT_VERSION` (`:2578-2580`);
  - errors, including a full disk (`:2585-2626`).
- **Writing**: clone in the EDT, then write in a task with a progress bar (`:2584,2593-2630`).
- **After success**: `setName(path)`, `setModified(false)`, `setRecovered(false)`, `setRepaired(false)`, update of the recent files (`:2638-2656`, `:2398-2410`).
- **Closing a window**:
  - if the home is `modified`, `recovered` or `repaired`, SH3D offers Save / Don't save / Cancel (`:2498-2503`);
  - no official hook for a plugin;
  - `Plugin.destroy()` is called on the home's `DELETE` event (`plugin/PluginManager.java:359-370`), so after the answer and any save.
- **Quit**: `exit()` only shows a confirmation, without offering to save, then closes all homes (`:2872-2887`).
- **Automatic close**: the first unnamed, unmodified home is closed as soon as a named home opens (`SweetHome3D.java:448-450,640-676`).

## 3. Writing a home without the UI

- **API**: `HomeApplication.getHomeRecorder()` then `HomeRecorder.writeHome(Home, String)` (`model/HomeRecorder.java:46`).
- **How**: clone in the EDT, then write the clone off the EDT, as SH3D does.
- **Effects on the home**:
  - `name`, `modified` and `recovered` do not change; `version` becomes `CURRENT_VERSION`;
  - the name saved in the file is `home.getName()`;
  - neither the recent files nor the title are updated.
- **Non-atomic write**: the home is first written to a temporary file, then disk space is checked. The temporary file is then copied over the target, without renaming (`io/HomeFileRecorder.java:183-287`). A crash during this copy leaves the target truncated (inferred).

## 4. Name, title and `MODIFIED`

- **Name**: a `setName(path)` done by the plugin is enough. Ctrl+S then writes to that path without a dialog (`HomeController.java:2520-2526`).
- **Title**: it follows `NAME`, `MODIFIED`, `RECOVERED` and `REPAIRED` (`HomeFramePane.java:244-252`).
- **What sets `MODIFIED` to true**:
  - the undoable edits listener (`HomeController.java:1111-1124`);
  - a few non-undoable properties: stored cameras, video settings, detached views (`:693-705`).

  A modification applied without an edit therefore does not mark the home as modified (inferred).
- **Pitfall**: `undo()` and `redo()` recompute `modified` from private fields (`:1471,1490`). A `setModified(true)` from the plugin can therefore be erased by an undo.

## 5. Folder offered by "Save"

- SH3D remembers the last folder in `java.util.prefs`, under `lastDirectory#<type>` and `lastDefaultDirectory` (`SweetHome3D.java:286,943-995`).
- `UserPreferences` has no default homes folder.
- Without a remembered folder, the OS or Java file chooser default applies (inferred).

## 6. Mac App Store version

- **Sandbox**: the application is sandboxed, plugins included. E. Puybaret, forum: "any Java plug-in is sandboxed too" ([post 22097](https://www.sweethome3d.com/support/forum/printpost_post,22097)). A plugin can only write in `~/Library/Containers/` or where a dialog allows it ([post 47769](https://www.sweethome3d.com/support/forum/printpost_post,47769), [post 53372](https://www.sweethome3d.com/support/forum/printpost_post,53372)).
- **`user.home`**: it points to the container `~/Library/Containers/com.eteks.sweethome3d.SweetHome3D/Data` (OpenJDK, `java_props_macosx.c`, `setUserHome`).
- **Access outside the container**: it requires a user selection, a bookmark or an entitlement ([Apple](https://developer.apple.com/documentation/security/accessing-files-from-the-macos-app-sandbox)).
- **Not verified**:
  - the actual entitlements of the MAS version (absent from the source archive);
  - in particular, whether there is a network listening entitlement, needed by the host.
