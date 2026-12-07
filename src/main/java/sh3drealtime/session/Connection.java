package sh3drealtime.session;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.Closeable;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.Socket;
import java.util.Queue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * One TCP link: frames prefixed by their 4-byte length, a reader thread and a writer thread. The writer sends the
 * chunks of uploads, one upload after the other, only when no frame is queued.
 */
final class Connection {
  static final int MAX_FRAME = 64 << 20;
  private static final byte[] WAKE = new byte[0];

  interface Handler {
    /** Called on the reader thread, in arrival order. */
    void onFrame(byte[] frame);

    /** Called once, from any thread, when the link is closed for whatever reason. */
    void onClosed();
  }

  interface Upload extends Closeable {
    /** The next frame, or null once done. Called on the writer thread. */
    byte[] next() throws IOException;
  }

  private final Socket socket;
  private final DataInputStream in;
  private final DataOutputStream out;
  private final Thread reader;
  private final Thread writer;
  // ponytail: unbounded queue; bound it and cut a slow guest once BYE exists.
  private final BlockingQueue<byte[]> outgoing = new LinkedBlockingQueue<>();
  private final Queue<Upload> uploads = new ConcurrentLinkedQueue<>();
  private final AtomicBoolean closed = new AtomicBoolean();
  private Handler handler;

  Connection(Socket socket, String name) throws IOException {
    this.socket = socket;
    socket.setTcpNoDelay(true);
    in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
    out = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
    reader = new Thread(this::read, name + "-reader");
    writer = new Thread(this::write, name + "-writer");
    reader.setDaemon(true);
    writer.setDaemon(true);
  }

  void start(Handler handler) {
    this.handler = handler;
    reader.start();
    writer.start();
  }

  void send(byte[] frame) {
    outgoing.add(frame);
  }

  void upload(Upload upload) {
    uploads.add(upload);
    outgoing.add(WAKE);
  }

  void close() {
    if (closed.compareAndSet(false, true)) {
      try {
        socket.close();
      } catch (IOException ignored) {
        // Already unusable.
      }
      writer.interrupt();
      handler.onClosed();
    }
  }

  private void read() {
    try {
      while (true) {
        int length = in.readInt();
        if (length < 0 || length > MAX_FRAME) {
          throw new IOException("Frame of " + length + " bytes");
        }
        byte[] frame = new byte[length];
        in.readFully(frame);
        handler.onFrame(frame);
      }
    } catch (IOException e) {
      close();
    }
  }

  private void write() {
    try {
      while (true) {
        byte[] frame = outgoing.poll();
        if (frame == null) {
          frame = nextChunk();
        }
        if (frame == null) {
          frame = outgoing.take();
        }
        if (frame == WAKE) {
          continue;
        }
        out.writeInt(frame.length);
        out.write(frame);
        if (outgoing.isEmpty()) {
          out.flush();
        }
      }
    } catch (IOException | InterruptedException e) {
      close();
    } finally {
      for (Upload upload; (upload = uploads.poll()) != null; ) {
        closeQuietly(upload);
      }
    }
  }

  private byte[] nextChunk() throws IOException {
    for (Upload upload; (upload = uploads.peek()) != null; ) {
      byte[] chunk = upload.next();
      if (chunk != null) {
        return chunk;
      }
      uploads.remove();
      closeQuietly(upload);
    }
    return null;
  }

  private static void closeQuietly(Closeable closeable) {
    try {
      closeable.close();
    } catch (IOException ignored) {
      // Nothing left to read from it.
    }
  }
}
