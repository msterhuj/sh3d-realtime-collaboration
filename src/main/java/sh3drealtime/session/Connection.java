package sh3drealtime.session;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.Closeable;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.Socket;
import java.util.Queue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * One TCP link: frames prefixed by their 4-byte length, a reader thread and a writer thread with a bounded queue.
 * The writer sends the chunks of uploads, one upload after the other, only when no frame is queued; they don't
 * count against the bound. It pings when it has sent nothing for {@value #PING_MS} ms, and is dead after
 * {@value #SILENCE_MS} ms without receiving a byte. BYE frames are handled here: they end the link.
 */
final class Connection {
  static final int MAX_FRAME = 64 << 20;
  static final long PING_MS = 5_000;
  static final long SILENCE_MS = 15_000;
  /** Bytes of frames waiting to be written beyond which the peer is too slow: it is cut with BYE SLOW. */
  static final long QUEUE_LIMIT = 8 << 20;
  static final ScheduledExecutorService TIMER = Executors.newSingleThreadScheduledExecutor(task -> {
    Thread thread = new Thread(task, "sh3drealtime-timer");
    thread.setDaemon(true);
    return thread;
  });
  private static final long HEALTH_CHECK_MS = 500;
  private static final byte[] PING = new byte[0];
  private static final byte[] WAKE = new byte[0];

  interface Handler {
    /** Called on the reader thread, in arrival order, until the link starts ending. */
    void onFrame(byte[] frame);

    /** Called once, from any thread, when the link is closed for whatever reason. */
    void onClosed(Bye reason);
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
  private final BlockingQueue<byte[]> outgoing = new LinkedBlockingQueue<>();
  private final Queue<Upload> uploads = new ConcurrentLinkedQueue<>();
  /** Bytes queued and not yet taken by the writer. */
  private final AtomicLong queued = new AtomicLong();
  private final AtomicBoolean closed = new AtomicBoolean();
  private final CountDownLatch closedLatch = new CountDownLatch(1);
  private volatile int maxFrame;
  private volatile long lastSent;
  private volatile long lastReceived;
  /** The frame after which the writer closes the link; nothing is sent or delivered once set. */
  private volatile byte[] last;
  private volatile Bye endReason;
  private ScheduledFuture<?> health;
  private Handler handler;

  /** {@code maxFrame}: frames longer cut the link. */
  Connection(Socket socket, String name, int maxFrame) throws IOException {
    this.socket = socket;
    this.maxFrame = maxFrame;
    socket.setTcpNoDelay(true);
    in = new DataInputStream(new BufferedInputStream(new FilterInputStream(socket.getInputStream()) {
      @Override
      public int read() throws IOException {
        return received(super.read());
      }

      @Override
      public int read(byte[] bytes, int offset, int length) throws IOException {
        return received(super.read(bytes, offset, length));
      }
    }));
    out = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
    reader = new Thread(this::read, name + "-reader");
    writer = new Thread(this::write, name + "-writer");
    reader.setDaemon(true);
    writer.setDaemon(true);
  }

  InetAddress address() {
    return socket.getInetAddress();
  }

  void start(Handler handler) {
    this.handler = handler;
    lastSent = lastReceived = System.nanoTime();
    health = TIMER.scheduleWithFixedDelay(this::checkHealth, HEALTH_CHECK_MS, HEALTH_CHECK_MS, TimeUnit.MILLISECONDS);
    reader.start();
    writer.start();
  }

  /** Raises the bound of the frames received from now on. */
  void limit(int maxFrame) {
    this.maxFrame = maxFrame;
  }

  /** Queues {@code frame}, or ends the link with BYE SLOW if too much is already waiting. */
  synchronized void send(byte[] frame) {
    if (last != null) {
      return;
    }
    if (queued.get() > QUEUE_LIMIT) {
      bye(Bye.SLOW);
      return;
    }
    queued.addAndGet(frame.length);
    outgoing.add(frame);
  }

  void upload(Upload upload) {
    uploads.add(upload);
    outgoing.add(WAKE);
  }

  /** Ends the link with a BYE carrying {@code reason}. */
  void bye(Bye reason) {
    end(Protocol.frame(Protocol.BYE, out -> out.writeByte(reason.ordinal())), reason);
  }

  /**
   * Drops what is waiting, sends {@code lastFrame} and closes, at the latest after {@value #SILENCE_MS} ms; reports
   * {@code reason}.
   */
  synchronized void end(byte[] lastFrame, Bye reason) {
    if (last != null || closed.get()) {
      return;
    }
    endReason = reason;
    last = lastFrame;
    outgoing.clear();
    outgoing.add(lastFrame);
    TIMER.schedule(() -> close(reason), SILENCE_MS, TimeUnit.MILLISECONDS);
  }

  boolean isEnding() {
    return last != null || closed.get();
  }

  /** Waits until the link is closed, a BYE being flushed first, for {@code nanos} at most; false if still open. */
  boolean awaitClosed(long nanos) throws InterruptedException {
    return closedLatch.await(nanos, TimeUnit.NANOSECONDS);
  }

  /** Closes at once, without BYE. */
  void close() {
    close(Bye.LOST);
  }

  private void close(Bye reason) {
    if (closed.compareAndSet(false, true)) {
      try {
        socket.close();
      } catch (IOException ignored) {
        // Already unusable.
      }
      writer.interrupt();
      health.cancel(false);
      handler.onClosed(endReason != null ? endReason : reason);
      closedLatch.countDown();
    }
  }

  private int received(int result) {
    lastReceived = System.nanoTime();
    return result;
  }

  private void checkHealth() {
    long now = System.nanoTime();
    if (now - lastReceived > TimeUnit.MILLISECONDS.toNanos(SILENCE_MS)) {
      close();
    } else if (now - lastSent > TimeUnit.MILLISECONDS.toNanos(PING_MS) && outgoing.isEmpty() && last == null) {
      outgoing.add(PING);
    }
  }

  private void read() {
    try {
      while (true) {
        int length = in.readInt();
        if (length < 0 || length > maxFrame) {
          throw new IOException("Frame of " + length + " bytes");
        }
        if (length == 0) {
          continue;
        }
        byte[] frame = new byte[length];
        in.readFully(frame);
        if ((frame[0] & 0xFF) == Protocol.BYE) {
          close(Bye.of(length > 1 ? frame[1] : -1));
          return;
        }
        if (last == null) {
          handler.onFrame(frame);
        }
      }
    } catch (IOException e) {
      close();
    }
  }

  private void write() {
    try {
      while (true) {
        byte[] frame = outgoing.poll();
        if (frame == null && last == null) {
          frame = nextChunk();
          if (frame != null) {
            writeFrame(frame);
            continue;
          }
        }
        if (frame == null) {
          frame = outgoing.take();
        }
        if (frame == WAKE) {
          continue;
        }
        queued.addAndGet(-frame.length);
        writeFrame(frame);
        if (frame == last) {
          out.flush();
          close(endReason);
          return;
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

  private void writeFrame(byte[] frame) throws IOException {
    out.writeInt(frame.length);
    out.write(frame);
    lastSent = System.nanoTime();
    if (outgoing.isEmpty()) {
      out.flush();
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
