# An edit window does not rewrite values changed by others while it was open

The plugin does not touch Sweet Home 3D's edit windows. It detects them by a single sign: a modal window is shown. It runs the test on each batch and before applying a remote value. While this mode lasts, the first remote value that touches an (object, property group) pair makes the plugin store that pair's known value, before being applied. At the first comparison after closing ([ADR 0005](0005-detection-by-comparison.md)), a group changed locally and equal to its stored value is stale: the window reset it to its opening value. The plugin then restores the known value, without sending anything or changing the last writer. The other groups go out like any local change.

Why: on OK, a window rewrites in absolute values all the fields it read when it opened, including those the user did not touch. What another participant had changed in the meantime is then erased. Eight windows out of nine do so: furniture, wall, room, polyline, dimension line, level, compass and 3D view. The text window does not. The rule applies to all modal windows, SH3D's as well as other plugins', without window-specific code.

It relies on two facts verified on SH3D 7.6.1:
- Remote operations are applied while the window is open (EDT modal loop).
- The window writes to the model right after closing, in the same EDT event, hence before the next batch. No modal window writes to the model before OK. The photo and video windows write live, but they are not modal and their writes are ordinary local changes.

## Considered Options

- Keeping the window up to date live, by pushing remote values into its controller through reflection: rejected. It would have to cover nine controllers of 300 to 2,200 lines, reached through private fields of the panels, with a controller/model mapping per type. The whole thing would break with every SH3D version.
- Locking the object while its window is open: rejected. Object locking is outside the v1 scope.

## Consequences

- While it is open, the window shows stale values. The result after OK, however, is correct.
- If the user deliberately re-enters the opening value of a field someone else changed, their input is lost: nothing distinguishes it from an untouched field.
- A few windows replace `null` with the preferences' default value (wall pattern, text or dimension line style). This replacement counts as a user write and wins over a concurrent remote change.
- Within the same group, the user's change wins entirely over the remote change of another property of the group: this is last write wins ([ADR 0002](0002-host-orders-last-write-wins.md)).
- Redoing a change made through a window rewrites the opening values. The last-writer filter ([ADR 0006](0006-undo-filtered-by-last-writer.md)) discards them, since their last writer remained the other participant.
- The extra memory is limited to the pairs touched remotely during the window. It is cleared on closing.
