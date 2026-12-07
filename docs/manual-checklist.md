# Manual UI checklist

English | [Français](checklist-manuelle.md)

Automated tests only launch the Sweet Home 3D interface for action rewiring, without 3D or keyboard. This checklist covers it, to go through before each release. Every ticket that touches the interface adds its checks here, in the relevant section.

## Passes

A release goes through all three. Each pass runs all the checks, plus its own.

### Two instances on one computer

`./gradlew runTwoInstances`: Sweet Home 3D 7.5 (jar), then `-Psh3d=<executable>` for an installed Sweet Home 3D 7.6.1. One opens to the network, the other joins `127.0.0.1`.

### Two real computers

On the same local network, then through Tailscale.

- [ ] If the host's firewall asks for permission when opening to the network, allowing it is enough for the guest to connect.
- [ ] The addresses dialog lists the local address and the Tailscale address (labelled); the guest joins through each.

### Windows with Java 8

Sweet Home 3D installed with the 32-bit Windows installer (bundled Java 8), as host then as guest facing another computer.

## Checks

### Installation

- [ ] The `.sh3p` downloaded from a release installs with a double-click.

### Action rewiring

- [ ] On startup, the Sweet Home 3D log does not contain "Rewired origins" (mismatch in the number of rewired origins).
- [ ] Undo and redo through the keyboard shortcut, the Edit menu, the toolbar and the plan and furniture context menus: each undoes or redoes once; the "Undo …" label and the disabled state follow.
- [ ] Save, Save as, Save and compress, Close through the menu and their shortcuts: behavior unchanged.

### "Session" menu

- [ ] The "Session" menu is right before Help, with "Open to network…", "Join…", "Leave session"; no session button in the toolbar.
- [ ] After opening, the action becomes "Close to network"; closing it brings back "Open to network…", and a guest can no longer join.
- [ ] In a guest window, "Open to network…" is disabled and "Leave session" enabled; leaving gives an ordinary window.
- [ ] With Sweet Home 3D in French, menu and dialogs are in French; in any language other than French, in English. Changing the language in the preferences renames the actions.

### Dialogs

- [ ] Open to network: name prefilled (the last one, otherwise the account name), port 7654 the first time, then the last opened port, including after a restart.
- [ ] Opening on a port already taken (for example the one of another window open to the network): message in the reopened dialog, values kept.
- [ ] The addresses dialog lists each non-local IPv4 as `IP:port`; "Copy" puts the address in the clipboard; a 100.64/10 address carries "Tailscale"; the firewall warning is visible.
- [ ] Join: the list offers the last 5 addresses, most recent first; `127.0.0.1` without a port joins port 7654; an invalid address reopens the dialog with a message.
- [ ] Join your own home on `127.0.0.1` from another window: the "Joining …" dialog shows in the original window, then a new window opens with a progress dialog and receives the furniture; a piece of furniture moved in one window moves in the other during the gesture, both ways.
- [ ] Same between the two instances of `runTwoInstances`.
- [ ] Join an address with no host (closed port): no window opens, the "Join" dialog reopens prefilled with the address and what to check. Towards an address that doesn't answer (for example `10.255.255.1`), or a port where another service listens, it gives up after 10 s.
- [ ] "Cancel" while connecting gives a message without opening a window; "Cancel" while receiving the home closes the new window with a message; the original window is intact.
- [ ] Open to network and Join have a masked "Password (optional)" field, empty each time the dialog opens, including after a restart; `sh3drealtime.properties` does not contain the password.
- [ ] Host with a password: the right password joins; a wrong or empty password reopens "Join" prefilled with "Wrong password" after about 1 s, without opening a window.
- [ ] Host without a password: joining without a password works; with a password, it is refused as wrong.
- [ ] Different version (change `version` in `ApplicationPlugin.properties` of one `runTwoInstances` instance): no window opens; the message gives both plug-in and file format versions and the releases address, as selectable and copyable text.
- [ ] The host closes to network while a guest is connected: the guest gets "The host closed the shared home".
- [ ] Cut the guest's network (Wi-Fi off) while moving furniture, keep editing on both sides, then restore it within 2 min: the session resumes on its own, both windows have the changes from both sides, and the local copy was written when the network was cut. "Leave session" stays available during the outage.
- [ ] Cut the guest's network for more than 2 min: the session ends, the local copy is written and the window stays an ordinary home.
- [ ] Cut the guest's network, close then reopen the host to the network on the same port, restore the network: the guest's session ends without touching their home.
- [ ] Close the host's window while a guest is connected: the guest keeps an ordinary window and a message warns them.

### Refused contents

Faulty content to import: an `.obj` file starting with `<!DOCTYPE x>` (refused `DOCTYPE`).

- [ ] Open to network a home containing this piece of furniture: a progress shows, then opening is refused with a table (object, level, reason, measured values); "Copy" puts the table in the clipboard (pastable into a spreadsheet); the port is not opened. Delete the furniture, then opening succeeds.
- [ ] A home with only furniture from the default catalog opens without refusal; with a large imported model (several tens of MiB), the progress moves during the check and the window keeps repainting.
- [ ] In session, import the faulty furniture, at the host then at a guest: the furniture disappears at once, a "Content refused" dialog names the furniture and the reason; the other participant sees nothing. "Undo" afterwards does nothing unusual. The session log has one warning per removed object.
- [ ] Import two faulty pieces of furniture at once (copy-paste): a single dialog lists them.
- [ ] Text of the `SIZE` refusal (a model over 64 MiB): the measured size and the limit in MiB; with Sweet Home 3D in French, in French.
- [ ] The dialog of a `BUDGET` refusal explains how to get room back (can't be triggered without 1 GiB of contents: check the text in `Messages*.properties`).

### Guest's local copy

- [ ] On arrival, the guest window's title is `<host's file name> <YYYY-MM-DD HHhMM>` ("Shared home" if the host never saved), the file exists in `Documents/Sweet Home 3D Realtime` (on Windows, the user's Documents folder) and is first in the recent homes; two arrivals in the same minute give ` (2)`.
- [ ] Ctrl+S at the guest saves the local copy without a dialog; "Save as" moves it: the next copy goes to the new path.
- [ ] Leave the session, then close the window without saving: the local copy contains the latest changes; reopened, it is an ordinary home.
- [ ] Close the guest's window (or quit Sweet Home 3D) answering "Do not save": the local copy still contains the latest changes.
- [ ] Make the folder non-writable during the session: the home stays marked modified and writing resumes 5 min after it becomes writable again.
- [ ] After Sweet Home 3D is killed during a session, automatic recovery reopens the guest's home under its local copy's name, "[Recovered]", outside any session.

### Session bar

- [ ] Outside a session, no strip at the bottom of the window; when opening to the network, a strip appears below the plan and the 3D view (not a movable toolbar), with "Host · 1 participant" on the left and the "Session" button on the right; it disappears when closing to network.
- [ ] A guest arrives: at the host "Host · 2 participants" and "Bob joined" in the middle, which clears after 10 s; they leave: "Bob left".
- [ ] At the guest: "Guest of Alice · connected" on the left, path of the local copy in the middle; clicking it opens its folder in the file manager.
- [ ] Make the copy's folder non-writable, change the home and wait 5 min: the path turns red (tooltip with the reason) and the button becomes "Session (1)"; make it writable and wait 5 more min: the path goes back to normal; opening the "Session" window resets the button to "Session".
- [ ] "Close to network" with a guest connected asks for confirmation ("1 guest is connected…"); "No" leaves the session open; without a guest, no confirmation.
- [ ] "Leave session" asks for confirmation naming the local copy's path; "Yes": the strip disappears, the window stays open as an ordinary home.
- [ ] Close the host's window (or quit Sweet Home 3D) with a guest connected: no session confirmation; at the guest, a "The host closed the shared home" dialog gives the local copy's path, then the strip disappears.
- [ ] Cut the guest's network: the end dialog names the lost connection and the local copy's path.
- [ ] Interface in French then in English: strip texts translated.

### "Session" window

- [ ] The "Session" button opens a non-modal window (the plan stays editable behind it); a second click brings back the same window, never a second one; each window in session has its own.
- [ ] Participants: the host first, marked "(host)"; your own line carries "(you)"; two guests named "Bob" appear as "Bob" and "Bob (2)" for all participants.
- [ ] Below the participants, the session log: opening to the network or arrival at the host, arrivals, departures, local copy writes, one timestamped line each; warnings in orange, errors in red.
- [ ] "Copy" puts the whole log in the clipboard; "Open folder" opens `Documents/Sweet Home 3D Realtime/Journaux`, which contains `<home name> <YYYY-MM-DD HHhMM>.log` (at the guest, the same name as their local copy) with the same lines, and which remains after the session.
- [ ] At the host, "Exclude" is disabled as long as no guest is selected, absent at the guest. Excluding Bob asks for confirmation; "Yes": at Bob, a dialog says the host excluded him and gives his local copy's path, his window stays open as an ordinary home, without reconnecting; at the host and the other guests, "Bob was excluded" in the log.
- [ ] Bob can "Join" again after being excluded.

### Modification dialogs

For each dialog (furniture, wall, room, polyline, dimension, text, level, compass, 3D view): open it at one participant, change at the other a field the dialog shows (position, color, height…), then change another field in the dialog and confirm.

- [ ] Both changes stay, at both participants; while the dialog is open, the bar of the one who opened it shows behind it "Alice is also changing …" (except for the 3D view, which is not about the selection).
- [ ] A door bound to a wall, moved along the wall by the other while its dialog is open: after OK, it stays at the new position and bound to the wall.
- [ ] Delete at the other the object whose dialog is open, then confirm: nothing reappears, no other object changes, and the bar warns "Your changes to … are lost: Alice deleted it". With "Cancel" instead of OK: a line in the log only. For the level dialog (double-click on the tab), delete that level: the neighboring tab does not take the entered values.
- [ ] Cancel a modification dialog during which the other changed the object: nothing is sent.

### Filtered undo

- [ ] Bob moves a piece of furniture, Alice moves it elsewhere; Ctrl+Z at Bob: the furniture stays for everyone where Alice put it; Bob's bar warns "Nothing to undo", naming the furniture and Alice.
- [ ] Bob deletes a wall joined to another; Ctrl+Z at Bob: the wall comes back for everyone with the same id, joined; the Edit menu, the toolbar button and the plan's context menu do the same.
- [ ] Bob adds a level, Alice draws a wall on it; Ctrl+Z at Bob: the level and the wall stay for everyone.
- [ ] Bob renames a piece of furniture through its modification dialog, Alice changes its width; Ctrl+Z at Bob: the name comes back, Alice's width stays; the bar says "Undone in part" (info, no counter). A complete undo says nothing.

### Notices

- [ ] Each notice in the bar carries the icon of its level (info, warning, error); an info clears after 10 s; a warning stays until the next notice or until the "Session" window opens.
- [ ] The "Session (n)" button counts warnings and errors that arrived while the window was closed, never infos (arrivals, departures, exclusions); opening the window resets it to "Session".
- [ ] Clicking the notice opens the "Session" window on its log line.
- [ ] Bob drags a piece of furniture for a long time while Alice deletes it: a single warning at Bob, "Your change to … is lost: it conflicted with a deletion by Alice"; at Alice (host), a single line "… of Bob refused" in the log, nothing in the bar.
- [ ] Alice leaves, then Bob gets a notice about what she did (undo without effect): it still names her "Alice" (or "Alice (2)" if that was her disambiguated name).
- [ ] Guest cut then reconnected: info "Reconnected. Your earlier actions can no longer be undone."; after a diverging fingerprint, warning "Gap with the host: home resynchronized…".
- [ ] At the host, a guest too slow is cut: info "Bob cut: too slow, reconnecting".
- [ ] No dialog while editing, except for a refused content (your own addition undone) and the end of the session.
