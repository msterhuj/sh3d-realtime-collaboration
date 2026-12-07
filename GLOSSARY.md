# RealTimeCollaboration

Simultaneous editing of the same Sweet Home 3D plan by several people, each from their own Sweet Home 3D.

## Language

**Shared home**:
The plan a host has opened to the network so that others can edit it at the same time as them.
_Avoid_: room, project, lobby

**Host**:
The participant who owns the `.sh3d` file and has opened it to the network; their version of the shared home is authoritative.
_Avoid_: server, owner, admin

**Guest**:
A participant who has joined a host's shared home and does not own its file.
_Avoid_: client, peer

**Participant**:
A person editing the shared home, host or guest.
_Avoid_: user, collaborator

**Session**:
The participation of a Sweet Home 3D window in a shared home, from the participant's arrival to their departure; it survives reconnections.
_Avoid_: connection, game

**Full state**:
The whole shared home as the host holds it at a point in its order, sent to a guest who arrives or reconnects.
_Avoid_: snapshot, initial state

**Reconnection**:
A guest's automatic return to their session after a disconnection: they receive a new full state.
_Avoid_: resume, resync

**Operation**:
An atomic change to the shared home emitted by a participant.
_Avoid_: patch, delta, event

**Content**:
A file that the shared home references and that travels with it: 3D model, texture, icon, background image.
_Avoid_: asset, resource

**Room**:
A room of the plan in the Sweet Home 3D sense (Room), never a collaboration space.

**Local copy**:
The `.sh3d` of a guest's window: written during the session, it then remains to them as an ordinary home. It is never authoritative.
_Avoid_: save, backup

**Property group**:
The properties of an object that a single user intention changes together and that only apply as a block (e.g. the position of a piece of furniture, a wall end, the color or texture of a floor); it is the unit of last write wins.
_Avoid_: field, attribute

**Acknowledgement**:
The host's rebroadcast of an operation to its own sender, which confirms its place in the host's order.
_Avoid_: ack, confirmation

**Pending write**:
A change a guest has applied locally and that the host has not yet acknowledged; while it is pending, remote values for the same property group of the object are ignored.
_Avoid_: pending, local change

**Refusal**:
The acknowledgement of an operation the host did not apply; it carries the authoritative state so that the sender can align with it.
_Avoid_: rejection, nack, error

**Edit window**:
The Sweet Home 3D modal dialog that modifies the selected objects (piece of furniture, wall, room, level…). On OK, it rewrites all the fields it read when it opened.
_Avoid_: dialog, popup, form

**Undo**:
A participant's Ctrl+Z. It only undoes their own changes that nobody has rewritten since.
_Avoid_: revert, rollback

**Exclusion**:
The end, decided by the host, of a guest's session; the guest keeps their window and local copy, and can "Join" again.
_Avoid_: ban, kick, expulsion

**Session bar**:
The strip at the bottom of a window in session that shows the participant's role, the connection state and the local copy.
_Avoid_: status bar

**Session log**:
The timestamped sequence of a session's events (arrivals, departures, disconnections, refusals, local copy writes), shown to the participant and kept after the session.
_Avoid_: log, console, history

**Signal**:
A session event shown to the participant while they edit, in the session bar or in a dialog, in addition to the session log.
_Avoid_: notification, alert, toast
