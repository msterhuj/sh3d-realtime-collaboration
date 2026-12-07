package sh3drealtime.session;

import static sh3drealtime.session.Protocol.ANNOUNCE;
import static sh3drealtime.session.Protocol.ARRIVED;
import static sh3drealtime.session.Protocol.AUTH;
import static sh3drealtime.session.Protocol.BATCH;
import static sh3drealtime.session.Protocol.CHALLENGE;
import static sh3drealtime.session.Protocol.CHUNK;
import static sh3drealtime.session.Protocol.DEPARTED;
import static sh3drealtime.session.Protocol.HELLO;
import static sh3drealtime.session.Protocol.OPS;
import static sh3drealtime.session.Protocol.REFUSAL;
import static sh3drealtime.session.Protocol.REQUEST;
import static sh3drealtime.session.Protocol.STATE;
import static sh3drealtime.session.Protocol.VERSION_REFUSED;
import static sh3drealtime.session.Protocol.WELCOME;

import com.eteks.sweethome3d.model.Home;
import com.eteks.sweethome3d.model.UserPreferences;
import java.io.DataInputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.Executor;
import sh3drealtime.sync.Codec;
import sh3drealtime.sync.Op;
import sh3drealtime.sync.SyncedHome;

/**
 * A guest's side of a session, without Swing. Local changes apply at once and become pending writes: remote
 * values of a pending pair are ignored until the host acknowledges its last write, which is ordered later and wins.
 * The full state and each batch wait until the contents they use are received, and so do the later ones. Everything
 * but {@link #join} and content chunks runs on the executor standing in for the EDT.
 */
public final class Guest {
  static final int CONNECT_TIMEOUT_MS = 10_000;

  /** Called on the executor standing in for the EDT. None is called after {@link Guest#close}. */
  public interface Listener {
    /**
     * The full state is applied: the session starts. {@code hostFileName}, received from the network, is the name of
     * the host's file without folder nor extension, empty if never saved.
     */
    void joined(String hostFileName);

    /** The link ended, before or after {@link #joined}. */
    void closed(Bye reason);

    /** The host runs another {@link Version}: the link is closed. */
    void refused(Version host);

    /** Operations of others, a refusal or the full state changed the home. */
    void remoteApplied();

    /** Another guest arrived after {@link #joined}. */
    void arrived(int id, String name);

    /** Another guest's link ended, after {@link #joined}. */
    void departed(int id, String name, Bye reason);
  }

  private final SyncedHome synced;
  private final Contents contents;
  private final Contents.Peer host;
  private final Listener listener;
  private final Connection connection;
  /** The full state, batches and refusals not handled yet, in seq order. */
  private final Deque<Received> waiting = new ArrayDeque<>();
  private final Ticker ticker;
  private final String password;
  /** Display names by participant id, as the host told them. */
  private final Map<Integer, String> participants = new TreeMap<>();
  private int participantId;
  private long lastOpId;
  private long lastSeq = -1;
  private boolean challenged;
  private boolean stateReceived;
  private String hostFileName;
  private boolean joined;
  private boolean closed;

  private Guest(Home home, UserPreferences preferences, Executor edt, Connection connection, String password,
      Listener listener) {
    this.password = password;
    this.synced = new SyncedHome(home, preferences);
    this.contents = new Contents(preferences, edt, this::contentReceived);
    this.host = contents.new Peer(connection);
    this.connection = connection;
    this.listener = listener;
    ticker = new Ticker(edt, Protocol.FLUSH_MS, this::flush);
    Inbox<byte[]> inbox = new Inbox<>(edt, this::receive);
    connection.start(new Connection.Handler() {
      @Override
      public void onFrame(byte[] frame) {
        if (frame.length > 0 && frame[0] == CHUNK) {
          receiveChunk(frame);
        } else {
          inbox.add(frame);
        }
      }

      @Override
      public void onClosed(Bye reason) {
        edt.execute(() -> {
          if (!closed) {
            close();
            listener.closed(reason);
          }
        });
      }
    });
  }

  /**
   * Connects to a host, giving up after {@value #CONNECT_TIMEOUT_MS} ms, and joins its shared home into
   * {@code home}, a new empty home, with {@code password}, empty for none. Call from any thread: it blocks until
   * connected.
   */
  public static Guest join(Home home, UserPreferences preferences, Executor edt, InetAddress host, int port,
      Version version, String displayName, String password, Listener listener) throws IOException {
    Socket socket = new Socket();
    Connection connection;
    try {
      socket.connect(new InetSocketAddress(host, port), CONNECT_TIMEOUT_MS);
      connection = new Connection(socket, "sh3drealtime-host", Connection.MAX_FRAME);
    } catch (IOException e) {
      socket.close();
      throw e;
    }
    Guest guest = new Guest(home, preferences, edt, connection, password, listener);
    guest.connection.send(Protocol.frame(HELLO, out -> {
      out.writeUTF(Protocol.ID);
      out.writeUTF(version.plugin);
      out.writeLong(version.fileFormat);
      out.writeUTF(displayName);
      out.writeInt(0);
    }));
    return guest;
  }

  /** Says BYE to the host. Call on the EDT. */
  public void close() {
    closed = true;
    ticker.stop();
    connection.bye(Bye.LEFT);
    synced.close();
  }

  /** This guest's participant id, 0 until welcomed. */
  public int id() {
    return participantId;
  }

  /** Display names by participant id, the host's {@link Host#ID} first. */
  public Map<Integer, String> participants() {
    return new TreeMap<>(participants);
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

  /** Handles every frame waiting, in order: content messages at once, the others once their contents are held. */
  private void receive(List<byte[]> frames) {
    try {
      for (byte[] frame : frames) {
        if (closed) {
          return;
        }
        DataInputStream in = Protocol.read(frame);
        int tag = in.readUnsignedByte();
        if (tag == VERSION_REFUSED && !challenged) {
          Version hostVersion = new Version(in.readUTF(), in.readLong());
          close();
          listener.refused(hostVersion);
        } else if (tag == CHALLENGE && !challenged) {
          challenged = true;
          byte[] nonce = new byte[frame.length - 1];
          in.readFully(nonce);
          connection.send(Protocol.frame(AUTH, out -> out.write(Protocol.proof(password, nonce))));
        } else if (tag == WELCOME && challenged && participantId == 0) {
          participantId = in.readInt();
        } else if (tag == STATE && participantId != 0 && !stateReceived) {
          stateReceived = true;
          long seq = in.readLong();
          hostFileName = in.readUTF();
          waiting.add(new Received(tag, seq, 0, 0, Codec.readOps(in)));
        } else if (tag == BATCH && stateReceived) {
          long seq = in.readLong();
          int origin = in.readInt();
          long opId = in.readLong();
          waiting.add(new Received(tag, seq, origin, opId, Codec.readOps(in)));
        } else if (tag == REFUSAL && stateReceived) {
          long opId = in.readLong();
          waiting.add(new Received(tag, 0, 0, opId, Codec.readOps(in)));
        } else if (tag == ARRIVED && participantId != 0) {
          int id = in.readInt();
          String name = in.readUTF();
          participants.put(id, name);
          if (joined) {
            listener.arrived(id, name);
          }
        } else if (tag == DEPARTED && participantId != 0) {
          int id = in.readInt();
          Bye reason = Bye.of(in.readUnsignedByte());
          String name = participants.remove(id);
          if (name != null && joined) {
            listener.departed(id, name, reason);
          }
        } else if (tag == ANNOUNCE && participantId != 0) {
          contents.receiveAnnounce(host, in);
        } else if (tag == REQUEST && joined) {
          contents.receiveRequest(host, in);
        } else {
          throw new IOException("Unexpected message " + tag);
        }
      }
      handleWaiting();
    } catch (IOException | RuntimeException e) {
      connection.close();
    }
  }

  private void receiveChunk(byte[] frame) {
    try {
      DataInputStream in = Protocol.read(frame);
      in.readUnsignedByte();
      contents.receiveChunk(host, in);
    } catch (IOException | RuntimeException e) {
      connection.close();
    }
  }

  private void contentReceived() {
    try {
      handleWaiting();
    } catch (IOException | RuntimeException e) {
      connection.close();
    }
  }

  /**
   * Handles what waits, in order, as far as its contents are held. Consecutive batches of others apply as one run,
   * which ends at an acknowledgement of this guest's own write or at a refusal: remote values ordered after them
   * must win.
   */
  private void handleWaiting() throws IOException {
    List<List<Op>> run = new ArrayList<>();
    while (!closed && !waiting.isEmpty() && contents.resolve(host, waiting.peek().ops)) {
      Received received = waiting.remove();
      if (received.tag == STATE) {
        // The state always carries the home's settings: only a difference changes the home.
        String before = synced.fingerprint();
        synced.apply(Collections.singletonList(received.ops), new ArrayList<>());
        lastSeq = received.seq;
        joined = true;
        if (!synced.fingerprint().equals(before)) {
          listener.remoteApplied();
        }
        listener.joined(hostFileName);
      } else if (received.tag == BATCH) {
        lastSeq = received.seq;
        if (received.origin == participantId) {
          apply(run);
          synced.acknowledge(received.opId);
        } else if (!received.ops.isEmpty()) {
          run.add(received.ops);
        }
      } else {
        apply(run);
        flush();
        synced.align(received.ops, received.opId);
        listener.remoteApplied();
      }
    }
    apply(run);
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
      contents.send(host, ops, Protocol.frame(OPS, out -> {
        out.writeLong(opId);
        Codec.writeOps(out, ops);
      }));
    }
  }

  private static final class Received {
    final int tag;
    final long seq;
    final int origin;
    final long opId;
    final List<Op> ops;

    Received(int tag, long seq, int origin, long opId, List<Op> ops) {
      this.tag = tag;
      this.seq = seq;
      this.origin = origin;
      this.opId = opId;
      this.ops = ops;
    }
  }
}
