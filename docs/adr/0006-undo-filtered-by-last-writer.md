# An undo only writes where the participant is the last writer

Sweet Home 3D's undo and redo run as is. Right after, the plugin compares the touched objects with their last known copy ([ADR 0005](0005-detection-by-comparison.md)). For each changed property group, and for the object's existence, it keeps the new value only if the last writer is this participant. Otherwise, it restores the known value without sending anything. The rest is broadcast like any local change.

Why: SH3D's undos know nothing about the other participants.
- Undoing an edit window rewrites in absolute values all the window's fields, including those the user had not touched.
- Undoing a deletion restores the same instances, as well as the junctions of neighboring walls, without checking that they are still in the home.
- Undoing a level addition deletes everything on that level.

Without a filter, Ctrl+Z undoes other people's work. The filter applies the framing: you only undo your own actions.

## Considered Options

- Undo as is, last write wins (Figma style): rejected. It erases others' renames, resurrects objects deleted elsewhere and empties a level filled by others.
- Refusing the whole undo at the slightest conflict: rejected. Either the stack stays stuck on that step, or it skips it silently.

## Consequences

- The plugin keeps a "me / someone else" marker per (object, group) pair and per object existence, next to the known copy.
- A container (level, furniture group) one of whose contained elements has another participant as last writer counts itself as written by someone else: undo does not delete it.
- An undo may apply only partially (a wall junction on one side only, for example). This is accepted.
- After a full state (arrival, reconnection, divergent fingerprint), everything is marked "someone else": earlier undos no longer do anything.
- The filter wraps the `UNDO` and `REDO` actions. Menus, the toolbar and context menus keep the action they received at construction. The plugin therefore rewires them after the window is built: it replaces the action in the `ActionMap`, then reassigns each button that carried the original ([docs/research/action-interception.md](../research/action-interception.md)). "Before" sends the pending local batch, so that "after" only compares the effects of the undo. The number of rewired origins is checked with each targeted SH3D version.
