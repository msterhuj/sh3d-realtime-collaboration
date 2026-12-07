package sh3drealtime.session;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Message tags and frame helpers. Each frame is one message: a tag byte, then its fields; an empty frame is a ping.
 * HELLO and VERSION_REFUSED keep their tag and their leading fields forever, so that any two versions of the plug-in
 * understand each other's; nothing else is shared across versions.
 */
final class Protocol {
  static final String ID = "sh3d-realtime";
  static final int FLUSH_MS = 30;
  static final long FINGERPRINT_MS = 10_000;

  /**
   * Guest → host: protocol id, plug-in version, file format, display name, participant id it had before
   * reconnecting or 0.
   */
  static final int HELLO = 1;
  /** Host → guest, then closes: its plug-in version, its file format. */
  static final int VERSION_REFUSED = 0;
  /** Host → guest, even without password: nonce. */
  static final int CHALLENGE = 10;
  /** Guest → host: HMAC-SHA256(password, nonce). */
  static final int AUTH = 11;
  /**
   * Either way, then closes: {@link Bye} ordinal; for {@link Bye#CONTENT_REFUSED}, followed by the fields of
   * CONTENT_REFUSED.
   */
  static final int BYE = 12;
  /** Host → guest: participant id, shared home id (drawn at each opening to the network). */
  static final int WELCOME = 2;
  /**
   * Host → guest: seq, host's file name (without folder nor extension, empty if unsaved), operations creating the
   * whole shared home.
   */
  static final int STATE = 3;
  /** Guest → host: opId, operations. */
  static final int OPS = 4;
  /** Host → all: seq, origin participant, opId, operations. */
  static final int BATCH = 5;
  /** Host → sender, before the batch acknowledging the same opId: opId, authoritative state of what was refused. */
  static final int REFUSAL = 6;
  /**
   * Either way, before the first operation using a content the peer was not told about: SHA-1, catalog id or
   * absent, primary entry, entry count, then each entry name and size.
   */
  static final int ANNOUNCE = 7;
  /** Either way, for an announced content the receiver misses: SHA-1. */
  static final int REQUEST = 8;
  /** Either way, answering a request, interleaved with the other messages: SHA-1, the next bytes of its entries. */
  static final int CHUNK = 9;
  /** Host → guests: participant id, display name. A newcomer gets one per participant, itself included, before STATE. */
  static final int ARRIVED = 13;
  /** Host → guests: participant id, {@link Bye} ordinal. */
  static final int DEPARTED = 14;
  /** Host → all, every {@value #FINGERPRINT_MS} ms when nothing waits: seq, hash of the shared home at that seq. */
  static final int FINGERPRINT = 15;
  /**
   * Host → sender of an announced content it refuses, before refusing each operation using it: SHA-1, then the
   * refusal: reason name, entry or absent, measured value, limit, reference or absent.
   */
  static final int CONTENT_REFUSED = 16;

  static final int HOST_ID = 0;

  private Protocol() {}

  interface Body {
    void write(DataOutputStream out) throws IOException;
  }

  static byte[] frame(int tag, Body body) {
    try {
      ByteArrayOutputStream bytes = new ByteArrayOutputStream();
      DataOutputStream out = new DataOutputStream(bytes);
      out.writeByte(tag);
      body.write(out);
      out.flush();
      return bytes.toByteArray();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  static DataInputStream read(byte[] frame) {
    return new DataInputStream(new ByteArrayInputStream(frame));
  }

  /** HMAC-SHA256(password, nonce); the empty password is a valid one. */
  static byte[] proof(String password, byte[] nonce) {
    byte[] key = password.getBytes(StandardCharsets.UTF_8);
    try {
      Mac mac = Mac.getInstance("HmacSHA256");
      // HMAC pads keys with zeros: {0} is the empty key, which SecretKeySpec rejects.
      mac.init(new SecretKeySpec(key.length == 0 ? new byte[1] : key, "HmacSHA256"));
      return mac.doFinal(nonce);
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException(e);
    }
  }
}
