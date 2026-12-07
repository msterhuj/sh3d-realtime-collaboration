package sh3drealtime.session;

/**
 * Why a link or a session ended: the reason a BYE carried, or one of the reasons a guest finds itself, which never
 * go on the network ({@link #LOST}, {@link #DIVERGED}, {@link #GAVE_UP}, {@link #OTHER_HOME}).
 */
public enum Bye {
  /** Socket error, 15 s of silence or a malformed message. */
  LOST,
  /** The other side left the session. */
  LEFT,
  /** The guest could not keep up with what the host sends. */
  SLOW,
  WRONG_PASSWORD,
  /** The host excluded the guest, who doesn't come back on its own. */
  EXCLUDED,
  /** The guest refused a content the host sent: the host doesn't check contents the same way. */
  CONTENT_REFUSED,
  /** The guest's home no longer matches the host's fingerprint. */
  DIVERGED,
  /** Reconnection attempts failed for {@link Guest#RECONNECT_WINDOW_MS}. */
  GAVE_UP,
  /** The host reconnected to is another opening to the network: the shared home the guest knew is gone. */
  OTHER_HOME;

  static Bye of(int code) {
    return code >= 0 && code < values().length ? values()[code] : LOST;
  }

  /** Whether a guest's session survives this end of its link by reconnecting. */
  boolean reconnects() {
    return this == LOST || this == SLOW || this == DIVERGED;
  }
}
