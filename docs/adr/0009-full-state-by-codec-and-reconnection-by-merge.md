# The full state goes through the operation codec; a reconnection merges instead of resuming

A guest who arrives or reconnects receives a full state. It is not a `.sh3d`: it is a sequence of creations, one per object, plus the `Home` property groups, written with the operation codec. It carries the host's `seq` and the contents' SHA-1s, and the guest only requests those it does not have. The host keeps no per-guest log. A reconnection receives a new full state, onto which the guest reapplies what the host had not received from it, through the pending write mechanism.

Why: there is only one codec, one content path (validation and budget from [ADR 0007](0007-content-filtering-at-sender-and-host.md)) and one way to apply a group. Reconnection requires no memory of the guest at the host, and a short disconnection loses nothing.

## Considered Options

- `.sh3d` via `DefaultHomeOutputStream`/`DefaultHomeInputStream`: rejected.
  - These classes are in the `io` package, which is not guaranteed.
  - The `Home` entry is read by Java deserialization, and `Home.xml` would have to be hardened.
  - Contents would have to be extracted to be validated.
  - The file embeds the host's view state.
  - It would duplicate the property table.
- Log-based resumption (the host keeps recent batches and the guest re-requests those it missed): rejected. It would require bounded per-guest memory at the host and a full state as fallback anyway, i.e. two paths instead of one.
- Reconnection that overwrites the guest's window: rejected. A disconnection of a few seconds would lose the gesture in progress and everything done during the disconnection.

## Consequences

- Merge on reconnection:
  - an (object, property group) pair is re-emitted if its local value differs from both the old known copy and the new state;
  - an object absent from the old known copy but present in the state takes the state's values: its creation has already arrived;
  - local deletions are re-emitted, and received deletions win.
- Editing remains possible during the attempts, which last at most 2 min. Beyond that, the session ends without merging.
- A reconnection's `HELLO` carries the old participant identifier. The host then closes the old connection and discards what it has not read from it, so that no stale operation passes after the state.
- Each opening to the network draws a shared home identifier. A reconnection to another shared home ends the session.
- An omission in the property table makes the full state diverge just as it would make operations diverge. The fingerprint detects it.
