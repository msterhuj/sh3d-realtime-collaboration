package sh3drealtime.session;

import java.util.List;
import java.util.Map;
import sh3drealtime.sync.SyncedHome;
import sh3drealtime.sync.UndoOutcome;

/** What the host and a guest have in common. Call on the EDT. */
public interface Session {
  /** Called on the executor standing in for the EDT. */
  interface Listener extends SyncedHome.ModalWindows {
    /** Operations of others, a refusal or a full state changed the home. */
    void remoteApplied();

    /** Another participant was welcomed as {@code name}, unique among the participants; at a guest, once joined. */
    void arrived(int id, String name);

    /** Another participant's link ended; at a guest, once joined. */
    void departed(int id, String name, Bye reason);

    /** Own changes whose content was refused were taken back, never sent. */
    void contentsRefused(List<RefusedContent> refused);
  }

  /** This participant's id: {@link Host#ID} for the host, 0 for a guest until welcomed. */
  int id();

  /** Display names by participant id, the host's {@link Host#ID} first. */
  Map<Integer, String> participants();

  /** Before an undo or redo: sends the local changes, so that {@link #undone} sees its effects alone. */
  void beforeUndo();

  /** After an undo or redo: keeps what this participant wrote last, sends it, and tells what was kept. */
  UndoOutcome undone();
}
