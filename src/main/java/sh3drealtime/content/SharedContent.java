package sh3drealtime.content;

import com.eteks.sweethome3d.model.Content;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Arrays;

/**
 * A content as operations designate it: by its SH3D SHA-1, with the local content once known. Equal by SHA-1 only.
 */
public final class SharedContent {
  public final byte[] sha1;
  /** The catalog item the content may come from, known to the participant that read it from its home only. */
  public final String catalogId;
  /** Null in a received operation until the session resolves it. */
  private Content content;

  private SharedContent(byte[] sha1, String catalogId, Content content) {
    this.sha1 = sha1;
    this.catalogId = catalogId;
    this.content = content;
  }

  /** Null for a null {@code content}. */
  public static SharedContent of(Content content, String catalogId) {
    if (content == null) {
      return null;
    }
    try {
      return new SharedContent(ContentUnit.of(content).sha1, catalogId, content);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  public static SharedContent received(byte[] sha1) {
    return new SharedContent(sha1, null, null);
  }

  /** The content of a resolved value, or null for a null value. */
  public static Content content(Object value) {
    return value == null ? null : ((SharedContent) value).content;
  }

  public Content content() {
    return content;
  }

  public void resolve(Content content) {
    this.content = content;
  }

  public String hex() {
    StringBuilder hex = new StringBuilder();
    for (byte b : sha1) {
      hex.append(String.format("%02x", b));
    }
    return hex.toString();
  }

  @Override
  public boolean equals(Object other) {
    return other instanceof SharedContent && Arrays.equals(sha1, ((SharedContent) other).sha1);
  }

  @Override
  public int hashCode() {
    return Arrays.hashCode(sha1);
  }
}
