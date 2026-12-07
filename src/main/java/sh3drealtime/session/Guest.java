package sh3drealtime.session;

import static sh3drealtime.session.Protocol.ANNOUNCE;
import static sh3drealtime.session.Protocol.ARRIVED;
import static sh3drealtime.session.Protocol.AUTH;
import static sh3drealtime.session.Protocol.BATCH;
import static sh3drealtime.session.Protocol.BYE;
import static sh3drealtime.session.Protocol.CHALLENGE;
import static sh3drealtime.session.Protocol.CHUNK;
import static sh3drealtime.session.Protocol.CONTENT_REFUSED;
import static sh3drealtime.session.Protocol.DEPARTED;
import static sh3drealtime.session.Protocol.FINGERPRINT;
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
import java.io.InterruptedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;
import sh3drealtime.content.ContentCheck;
import sh3drealtime.content.SharedContent;
import sh3drealtime.sync.Codec;
import sh3drealtime.sync.Op;
import sh3drealtime.sync.SyncedHome;
import sh3drealtime.sync.UndoOutcome;

/**
 * A guest's side of a session, without Swing. Local changes apply at once and become pending writes: remote
 * values of a pending pair are ignored until the host acknowledges its last write, which is ordered later and wins.
 * The full state and each batch wait until the contents they use are received and checked, and so do the later
 * ones; a content refused here ends the session. Local changes using a new content wait for its check. A link
 * lost after the arrival, or a home found to diverge from the host's fingerprint, is replaced by a new one while the
 * home stays editable; its full state is merged with what was done meanwhile (ADR 0009). Everything but
 * {@link #join}, connecting and content chunks runs on the executor standing in for the EDT.
 */
public final class Guest {
  /** Bound of an arrival from connecting to the host's WELCOME, and of each reconnection attempt's connecting. */
  static final int JOIN_TIMEOUT_MS = 10_000;
  /** Delay before the second reconnection attempt, doubled for each next one up to {@link #MAX_RETRY_MS}. */
  static final long FIRST_RETRY_MS = 2_000;
  static final long MAX_RETRY_MS = 10_000;
  /** Reconnection gives up past this long. */
  static final long RECONNECT_WINDOW_MS = 120_000;
  private static final Logger LOGGER = Logger.getLogger(Guest.class.getName());

  /** The host refused this guest's arrival: a wrong password, or another version. */
  public static final class Refused extends IOException {
    /** The host's version, null if the password was wrong. */
    public final Version hostVersion;

    Refused(Version hostVersion) {
      super(hostVersion == null ? "Wrong password" : "The host runs " + hostVersion);
      this.hostVersion = hostVersion;
    }
  }

  /** Called on the executor standing in for the EDT. None is called after {@link Guest#close}. */
  public interface Listener extends SyncedHome.ModalWindows, SyncedHome.Conflicts {
    /**
     * The full state is applied: the session starts. {@code hostFileName}, received from the network, is the name of
     * the host's file without folder nor extension, empty if never saved.
     */
    void joined(String hostFileName);

    /**
     * The session ended, before or after {@link #joined}: the host left, or another reason of {@link Bye} that does
     * not reconnect; {@link Bye#GAVE_UP} after {@link #reconnecting}.
     */
    void closed(Bye reason);

    /** Operations of others, a refusal or the full state changed the home. */
    void remoteApplied();

    /** Another guest arrived after {@link #joined}. */
    void arrived(int id, String name);

    /** Another guest's link ended, after {@link #joined}. */
    void departed(int id, String name, Bye reason);
    /**
     * The link was lost after the arrival ({@link Bye#LOST}, {@link Bye#SLOW}) or the home diverged from the host's
     * ({@link Bye#DIVERGED}): reconnection attempts start now, for {@link #RECONNECT_WINDOW_MS} at most, while the home
     * stays editable. Then comes {@link #reconnected} or {@link #closed}.
     */
    void reconnecting(Bye cause);

    /**
     * The home is merged with a new full state and the session goes on; actions done before can no longer be
     * undone.
     */
    void reconnected();

    /** Own changes whose content this guest or the host refused were taken back. */
    void contentsRefused(List<RefusedContent> refused);
  }

  private final UserPreferences preferences;
  private final long reconnectWindowMs;
  private final Contents contents;
  private final Executor edt;
  private final Ticker ticker;
  /** Counted down at the first WELCOME, or once the arrival failed with {@link #joinFailure}. */
  private final CountDownLatch welcome = new CountDownLatch(1);
  private IOException joinFailure;
  /** Set by {@link #start}. */
  private Home home;
  private SyncedHome synced;
  private Listener listener;
  /** Why the session ended before {@link #start}, told then. */
  private Bye endedBeforeStart;
  private final InetAddress address;
  private final int port;
  private final Version version;
  private final String displayName;
  private final String password;
  /** Display names by participant id, as the host told them. */
  private final Map<Integer, String> participants = new TreeMap<>();
  /** The current link, null between its loss and the next attempt. */
  private Connection connection;
  private Contents.Peer host;
  /** The full state, batches and refusals received on the current link and not handled yet, in seq order. */
  private final Deque<Received> waiting = new ArrayDeque<>();
  private boolean challenged;
  /** Given by the last WELCOME, kept until the next one to be sent in each HELLO. */
  private int participantId;
  /** The current link's WELCOME is received. */
  private boolean welcomed;
  private boolean stateReceived;
  private long sharedHomeId;
  /** The host's, fixed at the creation of a home. */
  private float wallHeight;
  private long lastOpId;
  private long lastSeq = -1;
  private String hostFileName;
  /** The session started: the first full state is applied. */
  private boolean joined;
  /** The current link's full state is applied: local changes are sent. */
  private boolean live;
  private boolean reconnecting;
  private long reconnectStart;
  private int attempts;
  /** Fingerprint comparisons that failed since the last that matched. */
  private int divergences;
  private boolean closed;

  private Guest(UserPreferences preferences, Executor edt, InetAddress address, int port, Version version,
      String displayName, String password, boolean checksOwn, long reconnectWindowMs) {
    this.preferences = preferences;
    this.reconnectWindowMs = reconnectWindowMs;
    this.contents = new Contents(preferences, edt, checksOwn, new Contents.Events() {
      @Override
      public void settled() {
        contentReceived();
      }

      @Override
      public void refused(Contents.Peer peer, byte[] sha1, ContentCheck.Refusal refusal) {
        leave(sha1, refusal);
      }
    });
    this.edt = edt;
    this.address = address;
    this.port = port;
    this.version = version;
    this.displayName = displayName;
    this.password = password;
    ticker = new Ticker(edt, Protocol.FLUSH_MS, this::flush);
  }

  /**
   * Connects to a host and goes through its handshake with {@code password}, empty for none, kept to reconnect; then
   * {@link #start} receives its shared home. Call off the executor standing in for the EDT: it blocks until welcomed,
   * {@value #JOIN_TIMEOUT_MS} ms at most.
   *
   * @throws Refused if the host refused the password or runs another version
   * @throws IOException if the host could not be reached, or did not welcome this guest in time
   */
  public static Guest join(UserPreferences preferences, Executor edt, InetAddress host, int port, Version version,
      String displayName, String password) throws IOException {
    return join(preferences, edt, host, port, version, displayName, password, true, RECONNECT_WINDOW_MS);
  }

  static Guest join(UserPreferences preferences, Executor edt, InetAddress host, int port, Version version,
      String displayName, String password, boolean checksOwn, long reconnectWindowMs) throws IOException {
    long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(JOIN_TIMEOUT_MS);
    Socket socket = connect(host, port);
    Connection connection;
    try {
      connection = new Connection(socket, "sh3drealtime-host", Connection.MAX_FRAME);
    } catch (IOException e) {
      socket.close();
      throw e;
    }
    Guest guest = new Guest(preferences, edt, host, port, version, displayName, password, checksOwn,
        reconnectWindowMs);
    guest.handshake(connection);
    try {
      if (!guest.welcome.await(deadline - System.nanoTime(), TimeUnit.NANOSECONDS)) {
        edt.execute(guest::close);
        throw new SocketTimeoutException("no answer within " + JOIN_TIMEOUT_MS / 1000 + " s");
      }
    } catch (InterruptedException e) {
      edt.execute(guest::close);
      Thread.currentThread().interrupt();
      throw new InterruptedIOException();
    }
    if (guest.joinFailure != null) {
      throw guest.joinFailure;
    }
    return guest;
  }

  /**
   * Receives the shared home into {@code home}, a new empty home, then keeps it in session. Call on the EDT once,
   * after {@link #join}.
   */
  public void start(Home home, Listener listener) {
    this.home = home;
    this.listener = listener;
    synced = new SyncedHome(home, preferences, listener);
    if (endedBeforeStart != null) {
      synced.close();
      listener.closed(endedBeforeStart);
      return;
    }
    contentReceived();
  }

  /** Says BYE to the host, or stops reconnecting. Call on the EDT. */
  public void close() {
    closed = true;
    ticker.stop();
    if (connection != null) {
      connection.bye(Bye.LEFT);
    }
    if (synced != null) {
      synced.close();
    }
  }

  /** This guest's participant id, 0 until welcomed. */
  public int id() {
    return participantId;
  }

  /** The wall height of the host's home, which the home given to {@link #start} must have. */
  public float wallHeight() {
    return wallHeight;
  }

  /** Display names by participant id, the host's {@link Host#ID} first. */
  public Map<Integer, String> participants() {
    return new TreeMap<>(participants);
  }

  /**
   * Before an undo or redo: sends the local changes, so that {@link #undone} sees its effects alone. While
   * reconnecting, they are only taken as unacknowledged: the reconnection merges them.
   */
  public void beforeUndo() {
    if (live) {
      flush();
    } else if (joined && !closed) {
      List<Op> ops = synced.collect(contents::ready);
      if (!ops.isEmpty()) {
        synced.pend(ops, ++lastOpId);
      }
    }
  }

  /** After an undo or redo: keeps what this participant wrote last, sends it, and tells what was kept. */
  public UndoOutcome undone() {
    UndoOutcome outcome = synced.undone();
    flush();
    return outcome;
  }

  long lastSeq() {
    return lastSeq;
  }

  Contents.Budget budget() {
    return contents.budget;
  }

  List<String> requests() {
    return contents.requests();
  }

  boolean isSettled() {
    return live && synced.isSettled();
  }

  String fingerprint() {
    return synced.fingerprint();
  }

  private static Socket connect(InetAddress host, int port) throws IOException {
    Socket socket = new Socket();
    try {
      socket.connect(new InetSocketAddress(host, port), JOIN_TIMEOUT_MS);
      return socket;
    } catch (IOException e) {
      socket.close();
      throw e;
    }
  }

  /** Starts the handshake on a new link; what the previous one left is dropped. */
  private void handshake(Connection link) {
    connection = link;
    Contents.Peer peer = contents.new Peer(link);
    host = peer;
    challenged = false;
    welcomed = false;
    stateReceived = false;
    participants.clear();
    Inbox<byte[]> inbox = new Inbox<>(edt, frames -> {
      if (link == connection) {
        receive(frames);
      }
    });
    link.start(new Connection.Handler() {
      @Override
      public void onFrame(byte[] frame) {
        if (frame.length > 0 && frame[0] == CHUNK) {
          receiveChunk(link, peer, frame);
        } else {
          inbox.add(frame);
        }
      }

      @Override
      public void onClosed(Bye reason) {
        edt.execute(() -> {
          if (link == connection && !closed) {
            lost(reason);
          }
        });
      }
    });
    link.send(Protocol.frame(HELLO, out -> {
      out.writeUTF(Protocol.ID);
      out.writeUTF(version.plugin);
      out.writeLong(version.fileFormat);
      out.writeUTF(displayName);
      out.writeInt(participantId);
    }));
  }

  /** The current link ended: the session goes on through a new one if the reason allows it, else it ends. */
  private void lost(Bye reason) {
    connection.close();
    connection = null;
    live = false;
    waiting.clear();
    if (!joined || !reason.reconnects()) {
      end(reason);
      return;
    }
    if (!reconnecting) {
      reconnecting = true;
      reconnectStart = System.nanoTime();
      attempts = 0;
      listener.reconnecting(reason);
    }
    if (!closed) {
      attempt();
    }
  }

  /** Connects again, at once the first time, then after a delay growing up to its bound, within the window. */
  private void attempt() {
    long delay = attempts == 0 ? 0 : Math.min(FIRST_RETRY_MS << Math.min(attempts - 1, 8), MAX_RETRY_MS);
    long elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - reconnectStart);
    if (elapsed + delay > reconnectWindowMs) {
      end(Bye.GAVE_UP);
      return;
    }
    attempts++;
    Thread thread = new Thread(() -> {
      try {
        Thread.sleep(delay);
        Socket socket = connect(address, port);
        edt.execute(() -> {
          if (closed) {
            closeQuietly(socket);
            return;
          }
          try {
            handshake(new Connection(socket, "sh3drealtime-host", Connection.MAX_FRAME));
          } catch (IOException e) {
            closeQuietly(socket);
            attempt();
          }
        });
      } catch (IOException e) {
        edt.execute(() -> {
          if (!closed) {
            attempt();
          }
        });
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      }
    }, "sh3drealtime-reconnect");
    thread.setDaemon(true);
    thread.start();
  }

  private void end(Bye reason) {
    close();
    tell(reason);
  }

  /** Tells the end of the session: as a failure of {@link #join} before the first WELCOME, else to the listener. */
  private void tell(Bye reason) {
    if (welcome.getCount() > 0) {
      joinFailure = reason == Bye.WRONG_PASSWORD ? new Refused(null)
          : new IOException("the connection ended before joining (" + reason + ")");
      welcome.countDown();
    } else if (listener == null) {
      endedBeforeStart = reason;
    } else {
      listener.closed(reason);
    }
  }

  /** Handles every frame waiting, in order: content messages at once, the others once their contents are held. */
  private void receive(List<byte[]> frames) {
    Connection link = connection;
    List<RefusedContent> refused = new ArrayList<>();
    try {
      for (byte[] frame : frames) {
        if (closed || connection != link) {
          return;
        }
        DataInputStream in = Protocol.read(frame);
        int tag = in.readUnsignedByte();
        if (tag == VERSION_REFUSED && !challenged) {
          Version hostVersion = new Version(in.readUTF(), in.readLong());
          if (welcome.getCount() > 0) {
            close();
            joinFailure = new Refused(hostVersion);
            welcome.countDown();
          } else {
            end(Bye.LOST);
          }
          return;
        } else if (tag == CHALLENGE && !challenged) {
          challenged = true;
          byte[] nonce = new byte[frame.length - 1];
          in.readFully(nonce);
          link.send(Protocol.frame(AUTH, out -> out.write(Protocol.proof(password, nonce))));
        } else if (tag == WELCOME && challenged && !welcomed) {
          welcomed = true;
          participantId = in.readInt();
          long homeId = in.readLong();
          if (joined && homeId != sharedHomeId) {
            end(Bye.OTHER_HOME);
            return;
          }
          sharedHomeId = homeId;
          wallHeight = in.readFloat();
          welcome.countDown();
        } else if (tag == STATE && welcomed && !stateReceived) {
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
        } else if (tag == ARRIVED && welcomed) {
          int id = in.readInt();
          String name = in.readUTF();
          participants.put(id, name);
          // Those before STATE tell who is there, at the arrival as at each reconnection.
          if (joined && stateReceived) {
            listener.arrived(id, name);
          }
        } else if (tag == DEPARTED && welcomed) {
          int id = in.readInt();
          Bye reason = Bye.of(in.readUnsignedByte());
          String name = participants.remove(id);
          if (name != null && joined) {
            listener.departed(id, name, reason);
          }
        } else if (tag == FINGERPRINT && stateReceived) {
          checkFingerprint(in.readLong(), in.readUTF());
        } else if (tag == ANNOUNCE && welcomed) {
          contents.receiveAnnounce(host, in);
        } else if (tag == REQUEST && live) {
          contents.receiveRequest(host, in);
        } else if (tag == CONTENT_REFUSED && live) {
          byte[] sha1 = new byte[20];
          in.readFully(sha1);
          ContentCheck.Refusal refusal = Contents.readRefusal(in);
          List<Object> objects = SyncedHome.contents(SyncedHome.objects(home))
              .getOrDefault(SharedContent.received(sha1), Collections.singletonList(null));
          for (Object object : objects) {
            refused.add(new RefusedContent(object, refusal));
          }
        } else {
          throw new IOException("Unexpected message " + tag);
        }
      }
      if (!refused.isEmpty()) {
        listener.contentsRefused(refused);
      }
      handleWaiting();
    } catch (IOException | RuntimeException e) {
      link.close();
    }
  }

  /**
   * Compares with the host's fingerprint, when this home is at its seq with nothing of its own on the way. A
   * divergence reconnects once; one still there afterwards, as a wall pattern missing here, no reconnection repairs:
   * it is only logged, until the fingerprints match again.
   */
  private void checkFingerprint(long seq, String hostFingerprint) throws IOException {
    handleWaiting();
    if (!live || !waiting.isEmpty() || seq != lastSeq || !synced.isSettled()) {
      return;
    }
    String fingerprint = synced.fingerprint();
    if (fingerprint.equals(hostFingerprint)) {
      divergences = 0;
    } else if (divergences++ == 0) {
      LOGGER.warning("Shared home diverged at seq " + seq + ": " + fingerprint + " here, " + hostFingerprint
          + " at the host; reconnecting");
      lost(Bye.DIVERGED);
    } else if (divergences == 2) {
      LOGGER.warning("Shared home still diverges after reconnecting, at seq " + seq + ": not reconnecting again");
    }
  }

  private void receiveChunk(Connection link, Contents.Peer peer, byte[] frame) {
    try {
      DataInputStream in = Protocol.read(frame);
      in.readUnsignedByte();
      contents.receiveChunk(peer, in);
    } catch (IOException | RuntimeException e) {
      link.close();
    }
  }

  private void contentReceived() {
    try {
      flush();
      handleWaiting();
    } catch (IOException | RuntimeException e) {
      if (connection != null) {
        connection.close();
      }
    }
  }

  /**
   * Handles what waits, in order, as far as its contents are held. Consecutive batches of others apply as one run,
   * which ends at an acknowledgement of this guest's own write or at a refusal: remote values ordered after them
   * must win.
   */
  private void handleWaiting() throws IOException {
    if (synced == null) {
      return;
    }
    List<List<Op>> run = new ArrayList<>();
    List<Integer> authors = new ArrayList<>();
    while (!closed && !waiting.isEmpty() && contents.resolve(host, waiting.peek().ops)) {
      Received received = waiting.remove();
      if (received.tag == STATE) {
        lastSeq = received.seq;
        live = true;
        if (joined) {
          reconnecting = false;
          lastOpId = 0;
          send(synced.merge(received.ops, contents::ready));
          synced.disown();
          listener.remoteApplied();
          listener.reconnected();
        } else {
          joined = true;
          // The state always carries the home's settings: only a difference changes the home.
          String before = synced.fingerprint();
          synced.apply(Collections.singletonList(received.ops), Collections.singletonList(UndoOutcome.UNKNOWN_AUTHOR),
              new ArrayList<>());
          synced.disown();
          if (!synced.fingerprint().equals(before)) {
            listener.remoteApplied();
          }
          listener.joined(hostFileName);
        }
      } else if (received.tag == BATCH) {
        lastSeq = received.seq;
        if (received.origin == participantId) {
          apply(run, authors);
          synced.acknowledge(received.opId);
        } else if (!received.ops.isEmpty()) {
          run.add(received.ops);
          authors.add(received.origin);
        }
      } else {
        apply(run, authors);
        flush();
        synced.align(received.ops, received.opId, listener);
        listener.remoteApplied();
      }
    }
    apply(run, authors);
  }

  private void apply(List<List<Op>> run, List<Integer> authors) {
    if (!run.isEmpty()) {
      flush();
      synced.apply(run, authors, new ArrayList<>());
      run.clear();
      authors.clear();
      listener.remoteApplied();
    }
  }

  /**
   * Sends the local changes that may go, and takes back those using a refused content: the others wait for the
   * check of their contents.
   */
  private void flush() {
    if (live && !closed) {
      List<Op> ops = synced.collect(contents::ready);
      List<RefusedContent> refused = new ArrayList<>();
      synced.withdraw(op -> contents.refusal(op) != null,
          (object, op) -> refused.add(new RefusedContent(object, contents.refusal(op))));
      send(ops);
      if (!refused.isEmpty()) {
        listener.contentsRefused(refused);
      }
    }
  }

  private void send(List<Op> ops) {
    if (!ops.isEmpty()) {
      long opId = ++lastOpId;
      synced.pend(ops, opId);
      contents.send(host, ops, Protocol.frame(OPS, out -> {
        out.writeLong(opId);
        Codec.writeOps(out, ops);
      }));
    }
  }

  /** Ends the session on a content the host sent that this guest refuses. */
  private void leave(byte[] sha1, ContentCheck.Refusal refusal) {
    if (closed) {
      return;
    }
    closed = true;
    ticker.stop();
    if (synced != null) {
      synced.close();
    }
    if (connection != null) {
      connection.end(Protocol.frame(BYE, out -> {
        out.writeByte(Bye.CONTENT_REFUSED.ordinal());
        Contents.writeRefusal(out, sha1, refusal);
      }), Bye.CONTENT_REFUSED);
    }
    tell(Bye.CONTENT_REFUSED);

  }

  private static void closeQuietly(Socket socket) {
    try {
      socket.close();
    } catch (IOException ignored) {
      // Already closed.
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
