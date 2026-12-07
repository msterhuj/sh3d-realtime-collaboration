# Detect changes by comparison with the last known state

The plugin does not translate Sweet Home 3D events into operations. An event only marks the object as touched. When a batch is sent, each touched object is compared, property group by property group, with its last known copy, by means of the property table. The `Home` properties are compared on every send.

Why: SH3D events do not faithfully reflect the model.
- Some setters modify without emitting anything (`boundToWall`, polyline elevation, `print`). `setModelTransformations` emits the wrong event.
- `Home` properties are only observable if you know their name.
- Gestures go through inconsistent intermediate states (`Wall.move`).
- Grouping furniture shows up as a deletion followed by an addition.

Comparison covers all these cases with a single mechanism, without one detector per case.

## Considered Options

- One event → one operation, with detectors for each silent mutation: rejected. A list to maintain with every SH3D version, and an omission diverges silently.
- Listening to `UndoableEdit`s: rejected. Changes without undo (stored cameras, video path, settings) and gestures in progress (drawing, dragging), which must be broadcast continuously, do not produce any.

## Consequences

- A copy of each object's synchronized values is kept in memory. It is computed with the same table as the fingerprint.
- When a remote batch is applied, pending local changes are sent first. Then the known copy of the objects touched during application is updated without sending anything. This is how SH3D's local cascades are absorbed.
