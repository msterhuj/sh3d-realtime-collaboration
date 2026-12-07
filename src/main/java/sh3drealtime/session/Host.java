package sh3drealtime.session;

import static sh3drealtime.session.Protocol.ANNOUNCE;
import static sh3drealtime.session.Protocol.BATCH;
import static sh3drealtime.session.Protocol.CHUNK;
import static sh3drealtime.session.Protocol.HELLO;
import static sh3drealtime.session.Protocol.HOST_ID;
import static sh3drealtime.session.Protocol.OPS;
import static sh3drealtime.session.Protocol.REFUSAL;
import static sh3drealtime.session.Protocol.REQUEST;
import static sh3drealtime.session.Protocol.STATE;
import static sh3drealtime.session.Protocol.WELCOME;

import com.eteks.sweethome3d.model.Home;
import com.eteks.sweethome3d.model.UserPreferences;
import java.io.DataInputStream;
import java.io.File;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.Executor;
import sh3drealtime.sync.Codec;
import sh3drealtime.sync.Op;
import sh3drealtime.sync.SyncedHome;

/**
 * The host's side of a session, without Swing: it orders every batch, its own and its guests', with a global
 * {@code seq} and broadcasts it to all guests, sender included, which acknowledges it (ADR 0002). What it cannot
 * apply goes back to the sender alone, before that acknowledgement, as a refusal carrying the authoritative state.
 * Operations using a content wait until the content is received, and so do the later ones of the same guest.
 * Apart from the accept thread and content chunks, everything runs on the executor standing in for the EDT.
 */
public final class Host {
  /** Called on the executor standing in for the EDT. */
  public interface Listener {
    /** Operations of a guest changed the home. */
    void remoteApplied();
  }

  private final Home home;
  private final SyncedHome synced;
  private final Contents contents;
  private final Executor edt;
  private final Listener listener;
  private final ServerSocket server;
  private final Ticker ticker;
  private final List<Participant> guests = new ArrayList<>();
  private final Inbox<Received> inbox;
  private long seq;
  private int lastParticipantId = HOST_ID;
  private boolean closed;

  private Host(Home home, UserPreferences preferences, Executor edt, ServerSocket server, Listener listener) {
    this.home = home;
    this.synced = new SyncedHome(home, preferences);
    this.contents = new Contents(preferences, edt, this::contentReceived);
    this.edt = edt;
    this.listener = listener;
    this.server = server;
    this.inbox = new Inbox<>(edt, this::receive);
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

  List<String> requests() {
    return contents.requests();
  }

  private void accept() {
    while (!server.isClosed()) {
      try {
        Socket socket = server.accept();
        Participant guest = new Participant(contents.new Peer(new Connection(socket, "sh3drealtime-guest")));
        guest.connection.start(new Connection.Handler() {
          @Override
          public void onFrame(byte[] frame) {
            if (frame.length > 0 && frame[0] == CHUNK) {
              receiveChunk(guest, frame);
            } else {
              inbox.add(new Received(guest, frame));
            }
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

  /** Handles every frame waiting, in arrival order; consecutive batches apply as one run. */
  private void receive(List<Received> frames) {
    if (closed) {
      return;
    }
    List<Received> run = new ArrayList<>();
    for (Received received : frames) {
      Participant guest = received.guest;
      try {
        DataInputStream in = Protocol.read(received.frame);
        int tag = in.readUnsignedByte();
        if (guest.id == HOST_ID) {
          if (tag != HELLO || !Protocol.ID.equals(in.readUTF())) {
            throw new IOException("Expected HELLO");
          }
          guest.name = in.readUTF();
          apply(run);
          welcome(guest);
        } else if (tag == OPS) {
          received.opId = in.readLong();
          received.ops = Codec.readOps(in);
          if (guest.waiting.isEmpty() && contents.resolve(guest.peer, received.ops)) {
            run.add(received);
          } else {
            guest.waiting.add(received);
          }
        } else if (tag == ANNOUNCE) {
          contents.receiveAnnounce(guest.peer, in);
        } else if (tag == REQUEST) {
          contents.receiveRequest(guest.peer, in);
        } else {
          throw new IOException("Unexpected message " + tag);
        }
      } catch (IOException | RuntimeException e) {
        guest.connection.close();
      }
    }
    apply(run);
  }

  private void receiveChunk(Participant guest, byte[] frame) {
    try {
      DataInputStream in = Protocol.read(frame);
      in.readUnsignedByte();
      contents.receiveChunk(guest.peer, in);
    } catch (IOException | RuntimeException e) {
      guest.connection.close();
    }
  }

  /** Applies, as one run, what each guest sent that waited only for the contents now held. */
  private void contentReceived() {
    if (closed) {
      return;
    }
    List<Received> run = new ArrayList<>();
    for (Participant guest : guests) {
      try {
        while (!guest.waiting.isEmpty() && contents.resolve(guest.peer, guest.waiting.peek().ops)) {
          run.add(guest.waiting.remove());
        }
      } catch (IOException e) {
        guest.connection.close();
      }
    }
    apply(run);
  }

  /** Gives each batch of the run its own seq, with its refusals sent to its sender first. */
  private void apply(List<Received> run) {
    if (run.isEmpty()) {
      return;
    }
    flush();
    List<List<Op>> batches = new ArrayList<>();
    for (Received received : run) {
      batches.add(received.ops);
    }
    List<List<Op>> refusals = new ArrayList<>();
    List<List<Op>> applied;
    try {
      applied = synced.apply(batches, refusals);
    } catch (RuntimeException e) {
      for (Received received : run) {
        received.guest.connection.close();
      }
      run.clear();
      return;
    }
    boolean changed = false;
    for (int i = 0; i < run.size(); i++) {
      Received received = run.get(i);
      List<Op> refused = refusals.get(i);
      if (!refused.isEmpty()) {
        contents.send(received.guest.peer, refused, Protocol.frame(REFUSAL, out -> {
          out.writeLong(received.opId);
          Codec.writeOps(out, refused);
        }));
      }
      broadcast(received.guest.id, received.opId, applied.get(i));
      changed |= !applied.get(i).isEmpty();
    }
    run.clear();
    if (changed) {
      listener.remoteApplied();
    }
  }

  /** Sends the full state between two batches, so that the batches of seq > S follow it on the same link. */
  private void welcome(Participant guest) {
    flush();
    guest.id = ++lastParticipantId;
    guest.connection.send(Protocol.frame(WELCOME, out -> out.writeInt(guest.id)));
    List<Op> state = synced.fullState();
    String fileName = home.getName() == null ? "" : new File(home.getName()).getName().replaceFirst("(?i)\\.sh3d$", "");
    contents.send(guest.peer, state, Protocol.frame(STATE, out -> {
      out.writeLong(seq);
      out.writeUTF(fileName);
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
      contents.send(guest.peer, ops, frame);
    }
  }

  private static final class Received {
    final Participant guest;
    final byte[] frame;
    long opId;
    List<Op> ops;

    Received(Participant guest, byte[] frame) {
      this.guest = guest;
      this.frame = frame;
    }
  }

  private static final class Participant {
    final Contents.Peer peer;
    final Connection connection;
    /** Operations received after one that waits for a content, in arrival order. */
    final Deque<Received> waiting = new ArrayDeque<>();
    int id = HOST_ID;
    String name;

    Participant(Contents.Peer peer) {
      this.peer = peer;
      this.connection = peer.connection;
    }
  }
}
