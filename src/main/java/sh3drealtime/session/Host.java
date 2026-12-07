package sh3drealtime.session;

import static sh3drealtime.session.Protocol.ANNOUNCE;
import static sh3drealtime.session.Protocol.AUTH;
import static sh3drealtime.session.Protocol.BATCH;
import static sh3drealtime.session.Protocol.CHALLENGE;
import static sh3drealtime.session.Protocol.CHUNK;
import static sh3drealtime.session.Protocol.HELLO;
import static sh3drealtime.session.Protocol.HOST_ID;
import static sh3drealtime.session.Protocol.OPS;
import static sh3drealtime.session.Protocol.REFUSAL;
import static sh3drealtime.session.Protocol.REQUEST;
import static sh3drealtime.session.Protocol.STATE;
import static sh3drealtime.session.Protocol.VERSION_REFUSED;
import static sh3drealtime.session.Protocol.WELCOME;

import com.eteks.sweethome3d.model.Home;
import com.eteks.sweethome3d.model.UserPreferences;
import java.io.DataInputStream;
import java.io.File;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import sh3drealtime.sync.Codec;
import sh3drealtime.sync.Op;
import sh3drealtime.sync.SyncedHome;

/**
 * The host's side of a session, without Swing: it orders every batch, its own and its guests', with a global
 * {@code seq} and broadcasts it to all guests, sender included, which acknowledges it (ADR 0002). What it cannot
 * apply goes back to the sender alone, before that acknowledgement, as a refusal carrying the authoritative state.
 * Operations using a content wait until the content is received, and so do the later ones of the same guest.
 * The handshake runs on each connection's reader thread and touches nothing of the home; after it, apart from content
 * chunks, everything runs on the executor standing in for the EDT.
 */
public final class Host {
  /** Bound of the frames accepted before authentication: HELLO and AUTH. */
  static final int HANDSHAKE_FRAME = 4 << 10;
  /** Handshakes in progress beyond which new connections are closed at once. */
  private static final int MAX_HANDSHAKES = 8;
  private static final long WRONG_PASSWORD_DELAY_MS = 1_000;
  private static final SecureRandom RANDOM = new SecureRandom();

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
  private final Version version;
  private final String password;
  private final Ticker ticker;
  /** Welcomed guests, which batches go to. */
  private final List<Participant> guests = new ArrayList<>();
  /** Every open connection, welcomed or not. */
  private final Set<Participant> connected = ConcurrentHashMap.newKeySet();
  private final Set<Participant> handshaking = ConcurrentHashMap.newKeySet();
  private final Inbox<Received> inbox;
  private long seq;
  private int lastParticipantId = HOST_ID;
  private volatile boolean closed;

  private Host(Home home, UserPreferences preferences, Executor edt, ServerSocket server, Version version,
      String password, Listener listener) {
    this.version = version;
    this.password = password;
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

  /**
   * Opens {@code home} to the network on {@code port} (0 for any free port), for guests of the same {@code version}
   * who know {@code password}, empty for none. Call on the EDT.
   */
  public static Host open(Home home, UserPreferences preferences, Executor edt, InetAddress bindAddress, int port,
      Version version, String password, Listener listener) throws IOException {
    return new Host(home, preferences, edt, new ServerSocket(port, 50, bindAddress), version, password, listener);
  }

  public int port() {
    return server.getLocalPort();
  }

  /** Says BYE to every guest. Call on the EDT. */
  public void close() {
    closed = true;
    ticker.stop();
    try {
      server.close();
    } catch (IOException ignored) {
      // Already closed.
    }
    for (Participant guest : connected) {
      guest.connection.bye(Bye.LEFT);
    }
    synced.close();
  }

  long seq() {
    return seq;
  }

  /** Guests still sent batches: not those being cut. */
  int guestCount() {
    return (int) guests.stream().filter(guest -> !guest.connection.isEnding()).count();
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
        if (closed || handshaking.size() >= MAX_HANDSHAKES) {
          socket.close();
          continue;
        }
        Participant guest =
            new Participant(contents.new Peer(new Connection(socket, "sh3drealtime-guest", HANDSHAKE_FRAME)));
        connected.add(guest);
        handshaking.add(guest);
        guest.connection.start(new Connection.Handler() {
          @Override
          public void onFrame(byte[] frame) {
            if (!guest.authenticated) {
              handshake(guest, frame);
            } else if (frame[0] == CHUNK) {
              receiveChunk(guest, frame);
            } else {
              inbox.add(new Received(guest, frame));
            }
          }

          @Override
          public void onClosed(Bye reason) {
            connected.remove(guest);
            handshaking.remove(guest);
            edt.execute(() -> guests.remove(guest));
          }
        });
        Connection.TIMER.schedule(() -> {
          if (!guest.authenticated) {
            guest.connection.close();
          }
        }, Connection.SILENCE_MS, TimeUnit.MILLISECONDS);
      } catch (IOException e) {
        // Closed, or a socket that failed before its handshake.
      }
    }
  }

  /** On the guest's reader thread: HELLO, then AUTH, then the guest is welcomed on the EDT. */
  private void handshake(Participant guest, byte[] frame) {
    try {
      DataInputStream in = Protocol.read(frame);
      int tag = in.readUnsignedByte();
      if (guest.nonce == null && tag == HELLO && Protocol.ID.equals(in.readUTF())) {
        Version theirs = new Version(in.readUTF(), in.readLong());
        if (!theirs.equals(version)) {
          guest.connection.end(Protocol.frame(VERSION_REFUSED, out -> {
            out.writeUTF(version.plugin);
            out.writeLong(version.fileFormat);
          }), Bye.LOST);
          return;
        }
        guest.name = in.readUTF();
        in.readInt();
        guest.nonce = new byte[32];
        RANDOM.nextBytes(guest.nonce);
        guest.connection.send(Protocol.frame(CHALLENGE, out -> out.write(guest.nonce)));
      } else if (guest.nonce != null && tag == AUTH) {
        byte[] proof = new byte[frame.length - 1];
        in.readFully(proof);
        if (!MessageDigest.isEqual(proof, Protocol.proof(password, guest.nonce))) {
          Thread.sleep(WRONG_PASSWORD_DELAY_MS);
          guest.connection.bye(Bye.WRONG_PASSWORD);
          return;
        }
        guest.authenticated = true;
        handshaking.remove(guest);
        guest.connection.limit(Connection.MAX_FRAME);
        edt.execute(() -> welcome(guest));
      } else {
        throw new IOException("Unexpected message " + tag + " before AUTH");
      }
    } catch (IOException | RuntimeException | InterruptedException e) {
      guest.connection.close();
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
        if (tag == OPS) {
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

  /**
   * Sends the full state between two batches, so that the batches of seq > S follow it on the same link. Runs in an
   * EDT task of its own, hence between two drains of the inbox.
   */
  private void welcome(Participant guest) {
    if (!connected.contains(guest)) {
      return;
    }
    if (closed) {
      guest.connection.bye(Bye.LEFT);
      return;
    }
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
    /** Set on the reader thread before any frame goes to the inbox. */
    volatile boolean authenticated;
    byte[] nonce;
    int id = HOST_ID;
    String name;

    Participant(Contents.Peer peer) {
      this.peer = peer;
      this.connection = peer.connection;
    }
  }
}
