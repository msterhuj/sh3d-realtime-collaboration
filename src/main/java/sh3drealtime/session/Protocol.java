package sh3drealtime.session;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;

/** Message tags and frame helpers. Each frame is one message: a tag byte, then its fields. */
final class Protocol {
  static final String ID = "sh3d-realtime";
  static final int FLUSH_MS = 30;

  /** Guest → host: protocol id, display name. */
  static final int HELLO = 1;
  /** Host → guest: participant id. */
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
}
