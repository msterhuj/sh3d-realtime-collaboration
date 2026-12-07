package sh3drealtime.session;

/** Why a link ended: the reason its BYE carried, or {@link #LOST} when it broke without one. */
public enum Bye {
  /** Socket error, 15 s of silence or a malformed message. */
  LOST,
  /** The other side left the session. */
  LEFT,
  /** The guest could not keep up with what the host sends. */
  SLOW,
  WRONG_PASSWORD;

  static Bye of(int code) {
    return code >= 0 && code < values().length ? values()[code] : LOST;
  }
}
