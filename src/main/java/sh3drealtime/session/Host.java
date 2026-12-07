package sh3drealtime.session;

import static sh3drealtime.session.Protocol.BATCH;
import static sh3drealtime.session.Protocol.HELLO;
import static sh3drealtime.session.Protocol.HOST_ID;
import static sh3drealtime.session.Protocol.OPS;
import static sh3drealtime.session.Protocol.REFUSAL;
import static sh3drealtime.session.Protocol.STATE;
import static sh3drealtime.session.Protocol.WELCOME;

import com.eteks.sweethome3d.model.Home;
import com.eteks.sweethome3d.model.UserPreferences;
import java.io.DataInputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import sh3drealtime.sync.Codec;
import sh3drealtime.sync.Op;
import sh3drealtime.sync.SyncedHome;

/**
 * The host's side of a session, without Swing: it orders every batch, its own and its guests', with a global
 * {@code seq} and broadcasts it to all guests, sender included, which acknowledges it (ADR 0002). What it cannot
 * apply goes back to the sender alone, before that acknowledgement, as a refusal carrying the authoritative state.
 * Apart from the accept thread, everything runs on the executor standing in for the EDT.
 */
public final class Host {
  /** Called on the executor standing in for the EDT. */
  public interface Listener {
    /** Operations of a guest changed the home. */
    void remoteApplied();
  }

  private final SyncedHome synced;
  private final Executor edt;
  private final Listener listener;
  private final ServerSocket server;
  private final Ticker ticker;
  private final List<Participant> guests = new ArrayList<>();
  private long seq;
  private int lastParticipantId = HOST_ID;
  private boolean closed;

  private Host(Home home, UserPreferences preferences, Executor edt, ServerSocket server, Listener listener) {
    this.synced = new SyncedHome(home, preferences);
    this.edt = edt;
    this.listener = listener;
    this.server = server;
    synced.trackHome();
    ticker = new Ticker(edt, Protocol.FLUSH_MS, this::flush);
    Thread acceptor = new Thread(this::accept, "sh3drealtime-accept");
    acceptor.setDaemon(true);
    acceptor.start();
  }

  /** Opens {@code home} to the network on {@code port} (0 for any free port). Call on the EDT. */
  public static Host open(Home home, UserPreferences preferences, Executor edt, InetAddress bindAddress, int port,
      Listener listener) throws IOException {
    return new Host(home, preferences, edt, new ServerSocket(port, 50, bindAddress), listener);
  }

  public int port() {
    return server.getLocalPort();
  }

  /** Call on the EDT. */
  public void close() {
    closed = true;
    ticker.stop();
    try {
      server.close();
    } catch (IOException ignored) {
      // Already closed.
    }
    for (Participant guest : new ArrayList<>(guests)) {
      guest.connection.close();
    }
    synced.close();
  }

  long seq() {
    return seq;
  }

  boolean isSettled() {
    return synced.isSettled();
  }

  String fingerprint() {
    return synced.fingerprint();
  }

  private void accept() {
    while (!server.isClosed()) {
      try {
        Socket socket = server.accept();
        Participant guest = new Participant(new Connection(socket, "sh3drealtime-guest"));
        guest.connection.start(new Connection.Handler() {
          @Override
          public void onFrame(byte[] frame) {
            edt.execute(() -> receive(guest, frame));
          }

          @Override
          public void onClosed() {
            edt.execute(() -> guests.remove(guest));
          }
        });
      } catch (IOException e) {
        // Closed, or a socket that failed before its handshake.
      }
    }
  }

  private void receive(Participant guest, byte[] frame) {
    if (closed) {
      return;
    }
    try {
      DataInputStream in = Protocol.read(frame);
      int tag = in.readUnsignedByte();
      if (guest.id == HOST_ID) {
        if (tag != HELLO || !Protocol.ID.equals(in.readUTF())) {
          throw new IOException("Expected HELLO");
        }
        guest.name = in.readUTF();
        welcome(guest);
      } else if (tag == OPS) {
        long opId = in.readLong();
        List<Op> ops = Codec.readOps(in);
        flush();
        List<Op> refusals = new ArrayList<>();
        List<Op> applied = synced.apply(ops, refusals);
        if (!refusals.isEmpty()) {
          guest.connection.send(Protocol.frame(REFUSAL, out -> {
            out.writeLong(opId);
            Codec.writeOps(out, refusals);
          }));
        }
        broadcast(guest.id, opId, applied);
        if (!applied.isEmpty()) {
          listener.remoteApplied();
        }
      } else {
        throw new IOException("Unexpected message " + tag);
      }
    } catch (IOException | RuntimeException e) {
      guest.connection.close();
    }
  }

  /** Sends the full state between two batches, so that the batches of seq > S follow it on the same link. */
  private void welcome(Participant guest) {
    flush();
    guest.id = ++lastParticipantId;
    guest.connection.send(Protocol.frame(WELCOME, out -> out.writeInt(guest.id)));
    List<Op> state = synced.fullState();
    guest.connection.send(Protocol.frame(STATE, out -> {
      out.writeLong(seq);
      Codec.writeOps(out, state);
    }));
    guests.add(guest);
  }

  private void flush() {
    if (closed) {
      return;
    }
    List<Op> ops = synced.collect();
    if (!ops.isEmpty()) {
      broadcast(HOST_ID, 0, ops);
    }
  }

  private void broadcast(int origin, long opId, List<Op> ops) {
    long batchSeq = ++seq;
    byte[] frame = Protocol.frame(BATCH, out -> {
      out.writeLong(batchSeq);
      out.writeInt(origin);
      out.writeLong(opId);
      Codec.writeOps(out, ops);
    });
    for (Participant guest : guests) {
      guest.connection.send(frame);
    }
  }

  private static final class Participant {
    final Connection connection;
    int id = HOST_ID;
    String name;

    Participant(Connection connection) {
      this.connection = connection;
    }
  }
}
