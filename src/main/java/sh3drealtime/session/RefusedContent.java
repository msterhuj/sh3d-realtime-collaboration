package sh3drealtime.session;

import sh3drealtime.content.ContentCheck;

/** An object whose content was refused, as it was when the refusal was decided. */
public final class RefusedContent {
  /** A {@code HomeObject}, or the {@code Home} itself; null when no synchronized object used the content any more. */
  public final Object object;
  public final ContentCheck.Refusal refusal;

  RefusedContent(Object object, ContentCheck.Refusal refusal) {
    this.object = object;
    this.refusal = refusal;
  }
}
