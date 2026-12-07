# Conflicts: the host orders, last write wins per property group

The host applies all operations in the order it receives them; this order is the truth. Two concurrent changes to the same property group (e.g. a wall end with its junction, or a piece of furniture's position and angle): the last one applied by the host wins, as a block, to avoid half-and-half geometries. A deletion wins over a concurrent change.

## Considered Options

- OT or CRDT: rejected. They serve to merge edits made offline or without a central authority; here there is no long offline editing and the host provides a total order for free.

## Consequences

- A guest applies their own changes immediately, without waiting for the host; the protocol must guarantee that they converge when the host has decided otherwise.
