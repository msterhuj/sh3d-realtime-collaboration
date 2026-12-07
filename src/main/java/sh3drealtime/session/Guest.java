package sh3drealtime.session;

import static sh3drealtime.session.Protocol.BATCH;
import static sh3drealtime.session.Protocol.HELLO;
import static sh3drealtime.session.Protocol.OPS;
import static sh3drealtime.session.Protocol.REFUSAL;
import static sh3drealtime.session.Protocol.STATE;
import static sh3drealtime.session.Protocol.WELCOME;

import com.eteks.sweethome3d.model.Home;
import com.eteks.sweethome3d.model.UserPreferences;
import java.io.DataInputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Executor;
import sh3drealtime.sync.Codec;
import sh3drealtime.sync.Op;
import sh3drealtime.sync.SyncedHome;

/**
 * A guest's side of a session, without Swing. Local changes apply at once and become pending writes: remote
 * values of a pending pair are ignored until the host acknowledges its last write, which is ordered later and wins.
 * Everything but {@link #join} runs on the executor standing in for the EDT.
 */
public final class Guest {
  static final int CONNECT_TIMEOUT_MS = 10_000;

  /** Called on the executor standing in for the EDT. */
  public interface Listener {
    /** The full state is applied: the session starts. */
    void joined();

    /** The link is lost, before or after {@link #joined}. Not called after {@link Guest#close}. */
    void closed();

    /** Operations of others, a refusal or the full state changed the home. */
    void remoteApplied();
  }

  private final SyncedHome synced;
  private final Listener listener;
  private final Connection connection;
  private final Ticker ticker;
  private int participantId;
  private long lastOpId;
  private long lastSeq = -1;
  private boolean joined;
  private boolean closed;

  private Guest(Home home, UserPreferences preferences, Executor edt, Connection connection, Listener listener) {
    this.synced = new SyncedHome(home, preferences);
    this.connection = connection;
    this.listener = listener;
    ticker = new Ticker(edt, Protocol.FLUSH_MS, this::flush);
    Inbox<byte[]> inbox = new Inbox<>(edt, this::receive);
    connection.start(new Connection.Handler() {
      @Override
      public void onFrame(byte[] frame) {
        inbox.add(frame);
      }

      @Override
      public void onClosed() {
        edt.execute(() -> {
          if (!closed) {
            close();
            listener.closed();
          }
        });
      }
    });
  }

  /**
   * Connects to a host, giving up after {@value #CONNECT_TIMEOUT_MS} ms, and joins its shared home into
   * {@code home}, a new empty home. Call from any thread: it blocks until connected.
   */
  public static Guest join(Home home, UserPreferences preferences, Executor edt, InetAddress host, int port,
      String displayName, Listener listener) throws IOException {
    Socket socket = new Socket();
    Connection connection;
    try {
      socket.connect(new InetSocketAddress(host, port), CONNECT_TIMEOUT_MS);
      connection = new Connection(socket, "sh3drealtime-host");
    } catch (IOException e) {
      socket.close();
      throw e;
    }
    Guest guest = new Guest(home, preferences, edt, connection, listener);
    guest.connection.send(Protocol.frame(HELLO, out -> {
      out.writeUTF(Protocol.ID);
      out.writeUTF(displayName);
    }));
    return guest;
  }

  /** Call on the EDT. */
  public void close() {
    closed = true;
    ticker.stop();
    connection.close();
    synced.close();
  }

  long lastSeq() {
    return lastSeq;
  }

  boolean isSettled() {
    return joined && synced.isSettled();
  }

  String fingerprint() {
    return synced.fingerprint();
  }

  /**
   * Handles every frame waiting, in order. Consecutive batches of others apply as one run, which ends at an
   * acknowledgement of this guest's own write or at a refusal: remote values ordered after them must win.
   */
  private void receive(List<byte[]> frames) {
    List<List<Op>> run = new ArrayList<>();
    try {
      for (byte[] frame : frames) {
        if (closed) {
          return;
        }
        DataInputStream in = Protocol.read(frame);
        int tag = in.readUnsignedByte();
        if (tag == WELCOME && participantId == 0) {
          participantId = in.readInt();
        } else if (tag == STATE && participantId != 0 && !joined) {
          long seq = in.readLong();
          List<Op> state = Codec.readOps(in);
          synced.apply(Collections.singletonList(state), new ArrayList<>());
          lastSeq = seq;
          joined = true;
          if (!state.isEmpty()) {
            listener.remoteApplied();
          }
          listener.joined();
        } else if (tag == BATCH && joined) {
          long seq = in.readLong();
          int origin = in.readInt();
          long opId = in.readLong();
          List<Op> ops = Codec.readOps(in);
          lastSeq = seq;
          if (origin == participantId) {
            apply(run);
            synced.acknowledge(opId);
          } else if (!ops.isEmpty()) {
            run.add(ops);
          }
        } else if (tag == REFUSAL && joined) {
          long opId = in.readLong();
          List<Op> refusals = Codec.readOps(in);
          apply(run);
          flush();
          synced.align(refusals, opId);
          listener.remoteApplied();
        } else {
          throw new IOException("Unexpected message " + tag);
        }
      }
      apply(run);
    } catch (IOException | RuntimeException e) {
      connection.close();
    }
  }

  private void apply(List<List<Op>> run) {
    if (!run.isEmpty()) {
      flush();
      synced.apply(run, new ArrayList<>());
      run.clear();
      listener.remoteApplied();
    }
  }

  private void flush() {
    if (!joined || closed) {
      return;
    }
    List<Op> ops = synced.collect();
    if (!ops.isEmpty()) {
      long opId = ++lastOpId;
      synced.pend(ops, opId);
      connection.send(Protocol.frame(OPS, out -> {
        out.writeLong(opId);
        Codec.writeOps(out, ops);
      }));
    }
  }
}
