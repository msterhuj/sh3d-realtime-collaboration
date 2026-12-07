package sh3drealtime.session;

import static sh3drealtime.session.Protocol.ANNOUNCE;
import static sh3drealtime.session.Protocol.ARRIVED;
import static sh3drealtime.session.Protocol.AUTH;
import static sh3drealtime.session.Protocol.BATCH;
import static sh3drealtime.session.Protocol.CHALLENGE;
import static sh3drealtime.session.Protocol.CHUNK;
import static sh3drealtime.session.Protocol.CONTENT_REFUSED;
import static sh3drealtime.session.Protocol.DEPARTED;
import static sh3drealtime.session.Protocol.FINGERPRINT;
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
import java.util.Collection;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import sh3drealtime.content.ContentCheck;
import sh3drealtime.sync.Codec;
import sh3drealtime.sync.Op;
import sh3drealtime.sync.SyncedHome;
import sh3drealtime.sync.UndoOutcome;

/**
 * The host's side of a session, without Swing: it orders every batch, its own and its guests', with a global
 * {@code seq} and broadcasts it to all guests, sender included, which acknowledges it (ADR 0002). What it cannot
 * apply goes back to the sender alone, before that acknowledgement, as a refusal carrying the authoritative state.
 * Operations using a content wait until the content is received and checked, and so do the later ones of the same
 * guest; a refused content is refused to its sender, then each operation using it. The host's own changes using a
 * new content wait for its check; the others go meanwhile.
 * The handshake runs on each connection's reader thread and touches nothing of the home; after it, apart from content
 * chunks, everything runs on the executor standing in for the EDT.
 */
public final class Host {
  /** Bound of the frames accepted before authentication: HELLO and AUTH. */
  static final int HANDSHAKE_FRAME = 4 << 10;
  /** Handshakes in progress, from one address and in all, beyond which new connections are closed at once. */
  private static final int MAX_HANDSHAKES_PER_ADDRESS = 2;
  private static final int MAX_HANDSHAKES = 64;
  private static final long WRONG_PASSWORD_DELAY_MS = 1_000;
  /** How long closing waits for the BYE to every guest to be flushed: the JVM may exit right after. */
  private static final long BYE_FLUSH_MS = 2_000;
  private static final SecureRandom RANDOM = new SecureRandom();

  /** The host's participant id. */
  public static final int ID = HOST_ID;
  /** Display names longer are cut. */
  static final int MAX_NAME = 100;

  /** Called on the executor standing in for the EDT. */
  public interface Listener extends SyncedHome.ModalWindows {
    /** Operations of a guest changed the home. */
    void remoteApplied();

    /** A guest was welcomed as {@code name}, unique among the participants. */
    void arrived(int id, String name);

    /** A welcomed guest's link ended. */
    void departed(int id, String name, Bye reason);

    /** Own changes whose content was refused were taken back, never sent. */
    void contentsRefused(List<RefusedContent> refused);

    /** {@code count} operations of guest {@code guest} were refused, in one batch. */
    void operationsRefused(int guest, int count);

    /** A content guest {@code guest} sent was refused. */
    void contentRefused(int guest, ContentCheck.Refusal refusal);
  }

  private final Home home;
  private final String name;
  private final SyncedHome synced;
  private final Contents contents;
  private final Executor edt;
  private final Listener listener;
  private final ServerSocket server;
  private final Version version;
  private final String password;
  private final Ticker ticker;
  private final Ticker fingerprints;
  private final long sharedHomeId = RANDOM.nextLong();
  /** Welcomed guests, which batches go to. */
  private final List<GuestLink> guests = new ArrayList<>();
  /** Every open connection, welcomed or not. */
  private final Set<GuestLink> connected = ConcurrentHashMap.newKeySet();
  private final Set<GuestLink> handshaking = ConcurrentHashMap.newKeySet();
  private final Inbox<Received> inbox;
  private long seq;
  private int lastParticipantId = HOST_ID;
  private volatile boolean closed;

  private Host(Home home, UserPreferences preferences, Executor edt, ServerSocket server, Version version,
      String name, String password, boolean checksOwn, Listener listener) {
    this.name = cut(name);
    this.version = version;
    this.password = password;
    this.home = home;
    this.synced = new SyncedHome(home, preferences, listener);
    this.contents = new Contents(preferences, edt, checksOwn, new Contents.Events() {
      @Override
      public void settled() {
        contentSettled();
      }

      @Override
      public void refused(Contents.Peer peer, byte[] sha1, ContentCheck.Refusal refusal) {
        peer.connection.send(Protocol.frame(CONTENT_REFUSED, out -> Contents.writeRefusal(out, sha1, refusal)));
        for (GuestLink guest : guests) {
          if (guest.peer == peer) {
            listener.contentRefused(guest.id, refusal);
          }
        }
      }
    });
    this.edt = edt;
    this.listener = listener;
    this.server = server;
    this.inbox = new Inbox<>(edt, this::receive);
    synced.trackHome();
    contents.holdOpened(SyncedHome.contents(SyncedHome.objects(home)).keySet());
    ticker = new Ticker(edt, Protocol.FLUSH_MS, this::flush);
    fingerprints = new Ticker(edt, Protocol.FINGERPRINT_MS, this::sendFingerprint);
    Thread acceptor = new Thread(this::accept, "sh3drealtime-accept");
    acceptor.setDaemon(true);
    acceptor.start();
  }

  /**
   * Opens {@code home}, checked by an {@link Opening}, to the network on {@code port} (0 for any free port), for
   * guests of the same {@code version} who know {@code password}, empty for none. The host takes part as
   * {@code name}, on every interface. Call on the EDT.
   */
  public static Host open(Home home, UserPreferences preferences, Executor edt, int port, Version version, String name,
      String password, Listener listener) throws IOException {
    return open(home, preferences, edt, null, port, version, name, password, true, listener);
  }

  /** {@code bindAddress}: null for every interface. */
  static Host open(Home home, UserPreferences preferences, Executor edt, InetAddress bindAddress, int port,
      Version version, String name, String password, boolean checksOwn, Listener listener) throws IOException {
    return new Host(home, preferences, edt, new ServerSocket(port, 50, bindAddress), version, name, password,
        checksOwn, listener);
  }

  public int port() {
    return server.getLocalPort();
  }

  /** Display names by participant id, the host's {@link #ID} first. */
  public Map<Integer, String> participants() {
    Map<Integer, String> participants = new TreeMap<>();
    participants.put(ID, name);
    for (GuestLink guest : guests) {
      participants.put(guest.id, guest.name);
    }
    return participants;
  }

  /** Ends the link of guest {@code id} with BYE EXCLUDED. */
  public void exclude(int id) {
    for (GuestLink guest : guests) {
      if (guest.id == id) {
        guest.connection.bye(Bye.EXCLUDED);
      }
    }
  }

  /** Says BYE to every guest, and waits up to {@value #BYE_FLUSH_MS} ms for it to leave. Call on the EDT. */
  public void close() {
    closed = true;
    ticker.stop();
    fingerprints.stop();
    try {
      server.close();
    } catch (IOException ignored) {
      // Already closed.
    }
    List<GuestLink> links = new ArrayList<>(connected);
    for (GuestLink guest : links) {
      guest.connection.bye(Bye.LEFT);
    }
    long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(BYE_FLUSH_MS);
    try {
      for (GuestLink guest : links) {
        guest.connection.awaitClosed(deadline - System.nanoTime());
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
    synced.close();
  }

  /** Before an undo or redo: sends the local changes, so that {@link #undone} sees its effects alone. */
  public void beforeUndo() {
    flush();
  }

  /** After an undo or redo: keeps what this participant wrote last, sends it, and tells what was kept. */
  public UndoOutcome undone() {
    UndoOutcome outcome = synced.undone();
    flush();
    return outcome;
  }

  long seq() {
    return seq;
  }

  int openLinks() {
    return connected.size();
  }

  /** Guests still sent batches: not those being cut. */
  int guestCount() {
    return (int) guests.stream().filter(guest -> !guest.connection.isEnding()).count();
  }

  boolean isSettled() {
    return synced.isSettled();
  }

  Contents.Budget budget() {
    return contents.budget;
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
        InetAddress from = socket.getInetAddress();
        if (closed || handshaking.size() >= MAX_HANDSHAKES || handshaking.stream()
            .filter(guest -> guest.connection.address().equals(from)).count() >= MAX_HANDSHAKES_PER_ADDRESS) {
          socket.close();
          continue;
        }
        GuestLink guest =
            new GuestLink(contents.new Peer(new Connection(socket, "sh3drealtime-guest", HANDSHAKE_FRAME)));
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
            edt.execute(() -> departed(guest, reason));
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
  private void handshake(GuestLink guest, byte[] frame) {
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
        guest.name = cut(in.readUTF());
        guest.previousId = in.readInt();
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
      GuestLink guest = received.guest;
      if (guest.dropped) {
        continue;
      }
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

  private void receiveChunk(GuestLink guest, byte[] frame) {
    try {
      DataInputStream in = Protocol.read(frame);
      in.readUnsignedByte();
      contents.receiveChunk(guest.peer, in);
    } catch (IOException | RuntimeException e) {
      guest.connection.close();
    }
  }

  /** Sends the local changes that waited for their contents, then applies what each guest sent that waited. */
  private void contentSettled() {
    if (closed) {
      return;
    }
    flush();
    List<Received> run = new ArrayList<>();
    for (GuestLink guest : guests) {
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
    List<Integer> authors = new ArrayList<>();
    for (Received received : run) {
      received.refused = contents.refusedOps(received.ops);
      received.ops.removeAll(received.refused);
      batches.add(received.ops);
      authors.add(received.guest.id);
    }
    List<List<Op>> refusals = new ArrayList<>();
    List<List<Op>> applied;
    try {
      applied = synced.apply(batches, authors, refusals);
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
      refused.addAll(synced.refusalsOf(received.refused));
      if (!refused.isEmpty()) {
        contents.send(received.guest.peer, refused, Protocol.frame(REFUSAL, out -> {
          out.writeLong(received.opId);
          Codec.writeOps(out, refused);
        }));
        listener.operationsRefused(received.guest.id, refused.size());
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
   * EDT task of its own, hence between two drains of the inbox. A guest reconnecting has its previous connection
   * closed first, and what it had sent there and was not applied yet dropped: it sends it again after the state.
   */
  private void welcome(GuestLink guest) {
    if (!connected.contains(guest)) {
      return;
    }
    if (closed) {
      guest.connection.bye(Bye.LEFT);
      return;
    }
    if (guest.previousId != HOST_ID) {
      for (GuestLink previous : guests) {
        if (previous.id == guest.previousId) {
          previous.dropped = true;
          previous.waiting.clear();
          previous.connection.close();
          departed(previous, Bye.LOST);
          break;
        }
      }
    }
    flush();
    guest.id = ++lastParticipantId;
    Collection<String> taken = participants().values();
    String name = guest.name;
    for (int i = 2; taken.contains(name); i++) {
      name = guest.name + " (" + i + ")";
    }
    guest.name = name;
    byte[] arrived = arrived(guest.id, guest.name);
    for (GuestLink other : guests) {
      other.connection.send(arrived);
    }
    guest.connection.send(Protocol.frame(WELCOME, out -> {
      out.writeInt(guest.id);
      out.writeLong(sharedHomeId);
      out.writeFloat(home.getWallHeight());
    }));
    for (Map.Entry<Integer, String> participant : participants().entrySet()) {
      guest.connection.send(arrived(participant.getKey(), participant.getValue()));
    }
    guest.connection.send(arrived);
    List<Op> state = synced.fullState();
    String fileName = home.getName() == null ? "" : new File(home.getName()).getName().replaceFirst("(?i)\\.sh3d$", "");
    contents.send(guest.peer, state, Protocol.frame(STATE, out -> {
      out.writeLong(seq);
      out.writeUTF(fileName);
      Codec.writeOps(out, state);
    }));
    guests.add(guest);
    listener.arrived(guest.id, guest.name);
  }

  /** Tells the other guests that a welcomed guest left. */
  private void departed(GuestLink guest, Bye reason) {
    contents.closed(guest.peer);
    if (guests.remove(guest) && !closed) {
      byte[] frame = Protocol.frame(DEPARTED, out -> {
        out.writeInt(guest.id);
        out.writeByte(reason.ordinal());
      });
      for (GuestLink other : guests) {
        other.connection.send(frame);
      }
      listener.departed(guest.id, guest.name, reason);
    }
  }

  private static byte[] arrived(int id, String name) {
    return Protocol.frame(ARRIVED, out -> {
      out.writeInt(id);
      out.writeUTF(name);
    });
  }

  private static String cut(String name) {
    return name.length() > MAX_NAME ? name.substring(0, MAX_NAME) : name;
  }

  /**
   * Sends the local changes that may go, and takes back those using a refused content: the others wait for the
   * check of their contents.
   */
  private void flush() {
    if (closed) {
      return;
    }
    List<Op> ops = synced.collect(contents::ready);
    List<RefusedContent> refused = new ArrayList<>();
    synced.withdraw(op -> contents.refusal(op) != null,
        (object, op) -> refused.add(new RefusedContent(object, contents.refusal(op))));
    if (!ops.isEmpty()) {
      broadcast(HOST_ID, 0, ops);
    }
    if (!refused.isEmpty()) {
      listener.contentsRefused(refused);
    }
  }

  /** Sends the fingerprint of the shared home at the current seq, unless an operation waits for its contents. */
  private void sendFingerprint() {
    if (closed || guests.isEmpty()) {
      return;
    }
    flush();
    for (GuestLink guest : guests) {
      if (!guest.waiting.isEmpty()) {
        return;
      }
    }
    String fingerprint = synced.fingerprint();
    byte[] frame = Protocol.frame(FINGERPRINT, out -> {
      out.writeLong(seq);
      out.writeUTF(fingerprint);
    });
    for (GuestLink guest : guests) {
      guest.connection.send(frame);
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
    for (GuestLink guest : guests) {
      contents.send(guest.peer, ops, frame);
    }
  }

  private static final class Received {
    final GuestLink guest;
    final byte[] frame;
    long opId;
    List<Op> ops;
    /** Operations of the batch using a refused content. */
    List<Op> refused;

    Received(GuestLink guest, byte[] frame) {
      this.guest = guest;
      this.frame = frame;
    }
  }

  private static final class GuestLink {
    final Contents.Peer peer;
    final Connection connection;
    /** Operations received after one that waits for a content, in arrival order. */
    final Deque<Received> waiting = new ArrayDeque<>();
    /** Set on the reader thread before any frame goes to the inbox. */
    volatile boolean authenticated;
    byte[] nonce;
    int id = HOST_ID;
    /** The id this guest had before reconnecting, or {@link Protocol#HOST_ID}. */
    int previousId;
    /** Replaced by a reconnection of the same guest: what it sent and was not applied yet is dropped. */
    boolean dropped;
    String name;

    GuestLink(Contents.Peer peer) {
      this.peer = peer;
      this.connection = peer.connection;
    }
  }
}
