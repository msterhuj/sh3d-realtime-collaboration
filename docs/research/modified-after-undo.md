# "Modified" flag after an undo

Research of 2026-12-06 for ticket `16-modified-after-undo`. Question: which paths write `Home.modified`, and can the plugin, without reflection, keep the home modified as long as a remote operation is not saved?

Sources:
- official archive `SweetHome3D-7.6.1-src.zip` (SourceForge, SHA-256 `b82de760…beee6`). Paths relative to `src/com/eteks/sweethome3d/`, line numbers from 7.6.1;
- 7.5 archive (`SweetHome3D-7.5-src`): `HomeController`, `Home`, `HomeEnvironment`, `HomeFramePane`, `MacOSXConfiguration`, `AutoRecoveryManager`, `ThreadedTaskPanel` identical to 7.6.1 except for the copyright header (diff). `SweetHome3D.java` differs (SourceForge welcome): its line numbers only hold for 7.6.1.

Complements `sh3d-saving-and-recovery.md` (§1 recovery, §2 closing, §4 "Pitfall"), without repeating it.

Labels: **measured** = executed here; **read** = read in the cited source; **inferred** = conclusion drawn from reading, not executed. Measurement environment: macOS arm64, Corretto 17.0.9, `HomeController` and `Home` from 7.6.1 **compiled from source**, `DefaultUserPreferences`, views replaced by empty proxies. A local modification is an `AbstractUndoableEdit` posted on the controller's undo support. A remote operation is a wall setter followed by `setModified(true)`.

## Summary

1. **`modified` is derived from two private fields of `HomeController`** (read). `saveUndoLevel` counts the edits since the last "clean" state. `notUndoableModifications` records a modification outside the undo stack. `undo()` and `redo()` write `modified = saveUndoLevel != 0 || notUndoableModifications`. Every change of `modified` to false resets both fields, through a listener of `HomeController` itself.
2. **The defect is real** (measured). Saved home, remote operation (`setModified(true)`), local modification, Ctrl+Z: `modified` is false. Same thing when redoing up to the saved level after an undo below that level. A `setModified(true)` touches neither field: the next undo erases it.
3. **Recommended mechanism: make the remote operation pass for a non-undoable modification** (measured). SH3D itself sets `notUndoableModifications = true` on a change of certain properties; `HomeEnvironment.VIDEO_QUALITY` is the least visible one. Toggling this value and then restoring it is enough. Afterwards, undo and redo leave `modified` at true, and saving sets it back to false through SH3D's normal path. No action interception, no reflection. Same code on the host and on the guest.
4. **A `MODIFIED` listener that sets true back must be ruled out** (measured). It also blocks saving: after `setModified(false)`, the home stays modified, and "Save?" comes back on every close. It is reentrant: a listener registered after it receives `false→true` then `true→false`, while the home is true. Telling saving from undoing would require intercepting `UNDO`/`REDO`, which §3 avoids.
5. **Setting true back right after the undo (action wrapper) works too** (measured), but depends on intercepting the `UNDO` and `REDO` actions, and on a plugin flag cleared at the right time. §3 lets SH3D keep its own books.
6. **A save race remains** (read, inferred). SH3D clones the home at the start, writes off the EDT, then does `setModified(false)` in a later EDT event. A remote operation applied in between is not in the file, yet the home becomes "unmodified" again. No event signals the start of a save. The window of this race lasts as long as the write.
7. **Effects** (inferred from reading the paths). As long as a remote operation is not saved, closing offers "Save?", "Quit" asks for confirmation, the title carries `*` (or the macOS dot), and auto-recovery writes the home on every tick. After a successful save or the writing of the local copy, everything is clean again, and the `.recovered` disappears at the next tick.

**Recommendation**: for each batch of remote operations applied, if no toggle has happened since `modified` last went to false, toggle `VIDEO_QUALITY` back and forth under the "remote application" flag, then `setModified(true)` for safety. A boolean is enough, no counter. After a failed write of the local copy, redo the toggle and not just `setModified(true)`. Race of §6: limit to document. It closes if the action interception of ticket 08 also covers `SAVE*`, by recording the number of the last remote operation at the start of the save.

---

## 1. Who writes `modified`, and from what (read)

`Home.modified` is `transient` (`model/Home.java:99`). `setModified` only notifies on change (`Home.java:1448-1454`). `clone()` copies the value (`Home.java:1988`).

| Path | Effect | Source |
|---|---|---|
| Construction of the `HomeController` | `notUndoableModifications = home.isModified()` | `viewcontroller/HomeController.java:211` |
| Edit posted on the undo support | `saveUndoLevel++`, `setModified(true)` | `HomeController.java:1111-1122` |
| Non-undoable properties: `Home.STORED_CAMERAS`; `HomeEnvironment` `OBSERVER_CAMERA_ELEVATION_ADJUSTED`, `VIDEO_WIDTH`, `VIDEO_ASPECT_RATIO`, `VIDEO_FRAME_RATE`, `VIDEO_QUALITY`, `VIDEO_CAMERA_PATH`, `CEILING_LIGHT_COLOR`, `PHOTO_QUALITY`, `PHOTO_ASPECT_RATIO`, `PHOTO_WIDTH`/`HEIGHT` (outside the 3D view format); `TIME` and `LENS` of the observer and aerial cameras | `notUndoableModifications = true`, `setModified(true)` | `HomeController.java:693-731` |
| View detached or reattached | same | `HomeController.java:3133-3151` |
| `undo()` | `saveUndoLevel--`, then `setModified(saveUndoLevel != 0 \|\| notUndoableModifications)` | `HomeController.java:1458-1472` |
| `redo()` | `saveUndoLevel++`, then same formula | `HomeController.java:1477-1491` |
| Every change to false (`MODIFIED` listener of `HomeController`) | `saveUndoLevel = 0`, `notUndoableModifications = false` | `HomeController.java:1124-1131` |
| End of save (`updateSavedHome`, in an `invokeLater`) | `setName`, `setModified(false)`, `setRecovered(false)`, `setRepaired(false)` | `HomeController.java:2636-2656` |
| Applet | `setModified(true)` | `applet/HomeAppletController.java:305` (out of scope) |

Only the `UNDO` and `REDO` actions of `HomePane` call `undo()`/`redo()` (`swing/HomePane.java:336-337`). The other `undo()` in the sources are edits' `super.undo()`. `AutoRecoveryManager`, `HomeRecorder` and `exitAfter3DError` read `modified` without writing it.

Readers: closing (`HomeController.java:2498`), `exit()` (`:2874`), macOS "Quit", which closes the only modified home with "Save?" (`MacOSXConfiguration.java:354-377`), 3D error (`SweetHome3D.java:709-721`), title (`HomeFramePane.java:244-252, 486, 515`), automatic close of the first blank home (`SweetHome3D.java:671-676`), recovery (`io/AutoRecoveryManager.java:312`, on the clone).

Consequence (inferred): the `undo()`/`redo()` formula ignores the current value of `modified`. A `setModified(true)` that goes neither through an edit nor through a non-undoable listener is lost as soon as `saveUndoLevel` returns to 0.

## 2. Measured scenarios

| # | Sequence (after `setModified(false)` = saved home) | `modified` |
|---|---|---|
| S1 | remote, local edit, undo | **false** |
| S1 | … then redo | true |
| S2 | local edit, save, remote, undo (below the saved level) | true (`saveUndoLevel = -1`) |
| S2 | … then redo (back to the saved level) | **false** |
| S3 | remote + `VIDEO_QUALITY` toggle, local edit, undo | true |
| S3 | … redo, undo | true |
| S3 | … `setModified(false)`, local edit, undo | false (normal reset) |
| S4 | remote, local edit, undo + `setModified(true)` | true |
| S4 | … redo, undo + `setModified(true)` | true |
| S4 | … `setModified(false)`, local edit, undo | false |
| S5 | `MODIFIED` listener "if false and remote unsaved, set true back"; undo | true; a listener registered after it sees `[false→true, true→false]` with `isModified() == true` |
| S5 | … `setModified(false)` (like a save) | **true**: saving no longer cleans |

## 3. Recommended mechanism: toggling a non-undoable property

Code (inferred, on the EDT, under the "remote application" flag of ticket 01):

```java
HomeEnvironment env = home.getEnvironment();
int q = env.getVideoQuality();
env.setVideoQuality(q == 0 ? 1 : q - 1);
env.setVideoQuality(q);
home.setModified(true);
```

- **Why `VIDEO_QUALITY`** (read): the only listener of this property in SH3D is the one of `HomeController` (`HomeController.java:706`, search over all of `src`). `VideoController` reads the value on opening without listening to it. The setter notifies any different value, without validation (`model/HomeEnvironment.java:579-585`). The final value is identical: the plugin's comparison (ADR 0005) sees nothing to broadcast (inferred).
- **When to toggle**: on the first remote batch applied after each change of `modified` to false (save, writing of the local copy, or new home). A `toggle done` boolean, reset to false by a plugin `MODIFIED` listener, is enough. Toggling on every batch is correct too: two more events per batch.
- **Undo/redo**: `notUndoableModifications` stays true until the next change to false. The formula therefore gives true (S3). Valid whatever the path of the undo, without intercepting `UNDO`/`REDO`.
- **Saving**: `updateSavedHome` sets false, SH3D's listener resets both fields, the plugin's resets `toggle done` to false. A later Ctrl+Z below the saved level gives true again, SH3D's normal behaviour (S2).
- **Guest local copy** (ticket 07): clone then `setModified(false)` in the same EDT event. No race, the copy contains everything. On failure, `setModified(true)` alone does not restore `notUndoableModifications`: the toggle must be redone.
- **Reentrancy**: none. The toggle happens in the application flow, not in a `MODIFIED` listener.
- **Version**: fields, listeners and formula identical in 7.5 and 7.6.1 (diff). `VIDEO_QUALITY` exists since 2.3 (`@since`). It is an implementation detail of `HomeController`: an integration test (S1 and S3) must watch it for each targeted SH3D version. The final `setModified(true)` keeps at least the current behaviour if this wiring disappears.

## 4. Rejected mechanisms

- **`MODIFIED` listener that sets true back while a counter is non-zero** (S5). The listener only sees the event, not its cause. Undo and save both go through `setModified(false)`. The counter therefore never drops back to zero, unless `UNDO`/`REDO` are intercepted to mark "inside an undo". The nested call reverses the order of events for the following listeners (`PropertyChangeSupport`). SH3D's listeners re-read `home.isModified()` and get by; a listener relying on `getNewValue()` would end up wrong (inferred).
- **`setModified(true)` in a wrapper of the `UNDO`/`REDO` actions** (S4). Correct, but it needs the interception (ticket 08) and a "remote unsaved" flag to clear on the right `false`. Note for ticket 08: menus and toolbars capture the action instance when they are built (`HomePane.java:1405-1413`, `ResourceAction.AbstractDecoratedAction`, `swing/ResourceAction.java:243-249`). Replacing the `ActionMap` entry afterwards therefore does not reach menus already built (inferred).
- **Posting an `UndoableEdit` per remote operation**: it would enter the local stack. Excluded by ticket 01.

## 5. Save race (§6 of the summary)

- `save(String, …)` clones the home in the EDT (`HomeController.java:2584`). The write happens in a task (`:2593-2600`). `updateSavedHome` goes through `invokeLater` (`:2636-2656`) (read).
- Meanwhile, the EDT runs. The progress dialog is modal and only appears after 200 ms (`swing/ThreadedTaskPanel.java:132-168`). Remote operations therefore keep being applied (inferred).
- An operation applied after the clone is not in the file. The final `setModified(false)` still erases it from the flag, whatever the mechanism (inferred).
- No model event marks the start of the save. The clone has no listener (`Home.java:444`) (read). The plugin can only detect it by intercepting `SAVE`, `SAVE_AS`, `SAVE_AND_COMPRESS` and `SAVE_AS_AND_COMPRESS`, with the same technique as `UNDO` in ticket 08. It would record the number of the last remote operation applied, then toggle again on the final `false` if that number has moved.
- Closing with "Save" goes through `close()` (`:2498-2502`), also called by `windowClosing` (`HomeFramePane.java:207-209`), and not through the `SAVE` action. After the save, the window closes: on the guest, `destroy()` rewrites the local copy (ticket 07); on the host, the operations of this time window are missing from the file (inferred).

## 6. Effects on closing and recovery (inferred from the readings of §1)

- **Closing a window**: "Save?" as long as a remote operation is not saved, even after Ctrl+Z of all local modifications.
- **Quit**: `exit()` asks for confirmation as soon as a home is modified. On macOS, if a single home is modified, it goes through `close()` and "Save?".
- **Title**: `*` (or the dot in the close box on macOS) as long as `modified` is true.
- **Auto-recovery**: the modified home is cloned and written on every tick (`AutoRecoveryManager.java:312`). The `.recovered` therefore covers remote operations until the save, then disappears at the next tick. The guest's local copy, written every 5 min, sets `modified` back to false. Between two remote operations, a recovery tick can therefore delete the `.recovered`: the local copy is then up to date.
- **Automatic close of the first blank home** (`SweetHome3D.java:448-450, 671-676`): its listener unregisters on the first `MODIFIED` event. A home receiving remote operations is therefore no longer closed automatically.
