package sh3drealtime.sync;

import java.util.Collections;
import java.util.Map;

/** What an undo or redo did once filtered by last writer (ADR 0006). */
public final class UndoOutcome {
  public enum Effect {
    /** Everything it did stays. */
    COMPLETE,
    /** Part of it stays; the rest others wrote since. */
    PARTIAL,
    /** Nothing it did stays. */
    NONE
  }

  /** The author of a write known from a full state or a refusal only. */
  public static final int UNKNOWN_AUTHOR = -2;

  public final Effect effect;
  /**
   * The objects it left as they were, or could not reach as they are gone, each with the participant id of who wrote
   * them last or deleted them, or {@link #UNKNOWN_AUTHOR}.
   */
  public final Map<Object, Integer> keptByOthers;

  public UndoOutcome(Effect effect, Map<Object, Integer> keptByOthers) {
    this.effect = effect;
    this.keptByOthers = Collections.unmodifiableMap(keptByOthers);
  }
}
