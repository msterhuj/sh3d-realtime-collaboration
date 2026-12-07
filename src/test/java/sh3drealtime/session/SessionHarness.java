package sh3drealtime.session;

import com.eteks.sweethome3d.model.CatalogPieceOfFurniture;
import com.eteks.sweethome3d.model.CatalogTexture;
import com.eteks.sweethome3d.model.Content;
import com.eteks.sweethome3d.model.FurnitureCatalog;
import com.eteks.sweethome3d.model.FurnitureCategory;
import com.eteks.sweethome3d.model.Home;
import com.eteks.sweethome3d.model.HomeObject;
import com.eteks.sweethome3d.model.HomePieceOfFurniture;
import com.eteks.sweethome3d.model.LengthUnit;
import com.eteks.sweethome3d.model.Library;
import com.eteks.sweethome3d.model.PatternsCatalog;
import com.eteks.sweethome3d.model.TexturesCatalog;
import com.eteks.sweethome3d.model.UserPreferences;
import com.eteks.sweethome3d.tools.URLContent;
import com.eteks.sweethome3d.viewcontroller.FurnitureController;
import com.eteks.sweethome3d.viewcontroller.HomeFurnitureController;
import com.eteks.sweethome3d.viewcontroller.PlanController;
import com.eteks.sweethome3d.viewcontroller.ViewFactory;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.lang.reflect.Proxy;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import javax.swing.undo.UndoManager;
import javax.swing.undo.UndoableEditSupport;
import sh3drealtime.content.ContentCheck;
import sh3drealtime.sync.UndoOutcome;

/**
 * A host and N guests in one JVM, each on a real {@link Home} with its own single-thread executor standing in for
 * the EDT, linked by the real protocol over loopback TCP.
 */
final class SessionHarness implements AutoCloseable {
  static final String CHAIR = "test#chair";
  static final Version VERSION = new Version("test", Home.CURRENT_VERSION);
  static final String HOST_NAME = "Alice";
  private static final long CALM_TIMEOUT_MS = 10_000;
  /** Gives controllers views that do nothing, as in a session without interface. */
  private static final ViewFactory NO_VIEWS = (ViewFactory) nothing(ViewFactory.class);

  private final Path catalogFolder;
  private final String password;
  /** Null for every interface. */
  private final InetAddress bindAddress;
  private final Consumer<Participant> guestSetup;
  private final Participant host;
  private Host hostSession;
  private final List<Participant> guests = new ArrayList<>();
  private final List<Link> links = new ArrayList<>();

  private SessionHarness(Consumer<Participant> hostSetup, Consumer<Participant> guestSetup, String password,
      InetAddress bindAddress) throws Exception {
    this.password = password;
    this.bindAddress = bindAddress;
    this.guestSetup = guestSetup;
    catalogFolder = Files.createTempDirectory("sh3drealtime-catalog");
    Files.write(catalogFolder.resolve("chair.obj"), "v 0 0 0\nv 1 0 0\nv 0 1 0\nf 1 2 3\n".getBytes(StandardCharsets.US_ASCII));
    host = new Participant("host");
    host.edit(home -> hostSetup.accept(host));
    hostSession = openHost(0);
  }

  private Host openHost(int port) throws Exception {
    return host.call(home -> {
      try {
        return Host.open(home, host.preferences, host.executor, bindAddress, port, VERSION,
            HOST_NAME, password, host.checksOwnContents, new Host.Listener() {
              @Override
              public void remoteApplied() {
                host.remoteApplications++;
              }

              @Override
              public void arrived(int id, String name) {
                host.presence.add("arrived " + id + " " + name);
              }

              @Override
              public void departed(int id, String name, Bye reason) {
                host.presence.add("departed " + id + " " + name + " " + reason);
              }

              @Override
              public void contentsRefused(List<RefusedContent> refused) {
                host.withdrawn(refused);
              }

              @Override
              public boolean modalWindowShown() {
                return host.modal;
              }

              @Override
              public void editedUnderModalWindow(Object object, int author) {
                host.underModalWindow("edited", object, author);
              }

              @Override
              public void deletedUnderModalWindow(Object object, int author) {
                host.underModalWindow("deleted", object, author);
              }

              @Override
              public void operationsRefused(int guest, int count) {
                host.conflicts.add("refused " + guest + " " + count);
              }

              @Override
              public void contentRefused(int guest, ContentCheck.Refusal refusal) {
                host.conflicts.add("content refused " + guest + " " + refusal.reason);
              }
            });
      } catch (IOException e) {
        throw new UncheckedIOException(e);
      }
    });
  }

  /** Opens the host's home, built by {@code hostSetup} on the host's executor, then joins {@code guestCount} guests. */
  static SessionHarness start(int guestCount, Consumer<Participant> hostSetup) throws Exception {
    return start(guestCount, hostSetup, guest -> {});
  }

  /** Like {@link #start(int, Consumer)}, every guest set up by {@code guestSetup} before it joins. */
  static SessionHarness start(int guestCount, Consumer<Participant> hostSetup, Consumer<Participant> guestSetup)
      throws Exception {
    SessionHarness harness = new SessionHarness(hostSetup, guestSetup, "", InetAddress.getLoopbackAddress());
    for (int i = 0; i < guestCount; i++) {
      harness.join();
    }
    harness.awaitCalm();
    return harness;
  }

  /** A content made of random bytes in a temporary file. */
  static Content randomContent(String prefix, int seed) {
    try {
      Path file = Files.createTempFile(prefix, ".png");
      byte[] bytes = new byte[500];
      new Random(seed).nextBytes(bytes);
      Files.write(file, bytes);
      return new URLContent(file.toUri().toURL());
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /** An instance of {@code type} whose methods do nothing and return views that do nothing, or default values. */
  private static Object nothing(Class<?> type) {
    if (type.isInterface()) {
      return Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type},
          (proxy, method, args) -> nothing(method.getReturnType()));
    } else if (type == boolean.class) {
      return false;
    } else if (type.isPrimitive() && type != void.class) {
      return java.lang.reflect.Array.get(java.lang.reflect.Array.newInstance(type, 1), 0);
    }
    return null;
  }

  /** Opens an empty home protected by {@code password}, without guests. */
  static SessionHarness withPassword(String password) throws Exception {
    return new SessionHarness(host -> {}, guest -> {}, password, InetAddress.getLoopbackAddress());
  }

  /** Opens an empty home on every interface, so that guests can come from IPv4 and IPv6 loopback addresses. */
  static SessionHarness onEveryInterface() throws Exception {
    return new SessionHarness(host -> {}, guest -> {}, "", null);
  }

  Participant join() throws Exception {
    return join(VERSION, password, port());
  }

  /** Joins as {@code name} without waiting for the arrival. */
  Participant join(String name) throws Exception {
    return join(VERSION, password, port(), name);
  }

  /** Joins without waiting for the arrival, which may be refused. */
  Participant join(Version version, String password) throws Exception {
    return join(version, password, port());
  }

  /** Joins through a {@link Link}, which can stop carrying, and waits for the arrival. */
  Participant joinThroughLink() throws Exception {
    Link link = new Link(port());
    links.add(link);
    Participant guest = join(VERSION, password, link.port());
    guest.link = link;
    guest.awaitEvents(1);
    return guest;
  }

  int port() throws Exception {
    return host.call(home -> hostSession.port());
  }

  private Participant join(Version version, String password, int port) throws Exception {
    return join(version, password, port, "guest" + (guests.size() + 1));
  }

  /**
   * Joins, then starts the arrival without waiting for it. A refused arrival is noted in the participant's events, as
   * {@code wrong password} or {@code refused <plugin>/<format>}.
   */
  private Participant join(Version version, String password, int port, String name) throws Exception {
    Participant guest = new Participant(name);
    guestSetup.accept(guest);
    Guest session;
    try {
      session = Guest.join(guest.preferences, guest.executor, InetAddress.getLoopbackAddress(), port, version,
          guest.name, password, guest.checksOwnContents, guest.reconnectWindowMs);
    } catch (Guest.Refused e) {
      guest.edit(home -> guest.events.add(e.hostVersion == null ? "wrong password" : "refused " + e.hostVersion));
      return guest;
    }
    guest.guestSession = session;
    guest.home = new Home(session.wallHeight());
    guest.edit(home -> session.start(home, new Guest.Listener() {
      @Override
      public void joined(String hostFileName) {
        guest.hostFileName = hostFileName;
        guest.events.add("joined");
      }

      @Override
      public void closed(Bye reason) {
        guest.events.add("closed " + reason);
      }

      @Override
      public void reconnecting(Bye cause) {
        guest.events.add("reconnecting " + cause);
      }

      @Override
      public void reconnected() {
        guest.events.add("reconnected");
      }

      @Override
      public void remoteApplied() {
        guest.remoteApplications++;
      }

      @Override
      public void arrived(int id, String name) {
        guest.presence.add("arrived " + id + " " + name);
      }

      @Override
      public void departed(int id, String name, Bye reason) {
        guest.presence.add("departed " + id + " " + name + " " + reason);
      }

      @Override
      public void contentsRefused(List<RefusedContent> refused) {
        guest.withdrawn(refused);
      }

      @Override
      public boolean modalWindowShown() {
        return guest.modal;
      }

      @Override
      public void editedUnderModalWindow(Object object, int author) {
        guest.underModalWindow("edited", object, author);
      }

      @Override
      public void deletedUnderModalWindow(Object object, int author) {
        guest.underModalWindow("deleted", object, author);
      }

      @Override
      public void conflictLost(Object object, int author) {
        guest.conflicts.add("lost " + ((HomeObject) object).getId() + " " + author);
      }

      @Override
      public void duplicateRefused(Object object) {
        guest.conflicts.add("duplicate " + ((HomeObject) object).getId());
      }
    }));
    guests.add(guest);
    return guest;
  }

  Participant host() {
    return host;
  }

  Participant guest(int index) {
    return guests.get(index - 1);
  }

  List<Participant> participants() {
    List<Participant> all = new ArrayList<>();
    all.add(host);
    all.addAll(guests);
    return all;
  }

  /** Number of guests the host sends its batches to. */
  int hostGuestCount() throws Exception {
    return host.call(home -> hostSession.guestCount());
  }

  Map<Integer, String> hostParticipants() throws Exception {
    return host.call(home -> hostSession.participants());
  }

  void exclude(int guestId) throws Exception {
    host.edit(home -> hostSession.exclude(guestId));
  }

  /** Lowers the budget of the shared home, as {@code participant} counts it. */
  void limitBudget(Participant participant, long maxBytes, int maxContents) throws Exception {
    participant.edit(home -> {
      Contents.Budget budget = participant == host ? hostSession.budget() : participant.guestSession.budget();
      budget.maxBytes = maxBytes;
      budget.maxContents = maxContents;
    });
  }

  /** Number of batches the host has ordered so far. */
  long hostSeq() throws Exception {
    return host.call(home -> hostSession.seq());
  }

  /** SHA-1s, in hex, of the contents peers requested from {@code participant} so far. */
  List<String> requests(Participant participant) throws Exception {
    return participant.call(home -> new ArrayList<>(
        participant == host ? hostSession.requests() : participant.guestSession.requests()));
  }

  /** Waits until no participant has anything to send or to receive. */
  void awaitCalm() throws Exception {
    long deadline = System.currentTimeMillis() + CALM_TIMEOUT_MS;
    int calmChecks = 0;
    while (calmChecks < 2) {
      if (System.currentTimeMillis() > deadline) {
        throw new AssertionError("session never became calm");
      }
      calmChecks = isCalm() ? calmChecks + 1 : 0;
      Thread.sleep(40);
    }
  }

  private boolean isCalm() throws Exception {
    long seq = host.call(home -> hostSession.isSettled() ? hostSession.seq() : -1);
    if (seq < 0) {
      return false;
    }
    for (Participant guest : guests) {
      if (!guest.call(home -> guest.guestSession.isSettled() && guest.guestSession.lastSeq() == seq)) {
        return false;
      }
    }
    return true;
  }

  List<String> fingerprints() throws Exception {
    List<String> fingerprints = new ArrayList<>();
    fingerprints.add(host.call(home -> hostSession.fingerprint()));
    for (Participant guest : guests) {
      fingerprints.add(guest.call(home -> guest.guestSession.fingerprint()));
    }
    return fingerprints;
  }

  /** Closes the host's home to the network, and returns how many of its links were still open once it returned. */
  int closeHost() throws Exception {
    return host.call(home -> {
      hostSession.close();
      return hostSession.openLinks();
    });
  }

  /** Closes the host's home to the network, then opens it again on the same port. */
  void reopenHost() throws Exception {
    int port = port();
    closeHost();
    hostSession = openHost(port);
  }

  @Override
  public void close() throws Exception {
    for (Link link : links) {
      link.close();
    }
    for (Participant guest : guests) {
      guest.call(home -> {
        guest.guestSession.close();
        return null;
      });
      guest.executor.shutdown();
    }
    host.call(home -> {
      hostSession.close();
      return null;
    });
    host.executor.shutdown();
  }

  final class Participant {
    final String name;
    /** A guest's is replaced by one with the host's wall height once welcomed. */
    Home home = new Home();
    /** False to send contents unchecked, like a modified plug-in; read when the session starts. */
    boolean checksOwnContents = true;
    /** Read when a guest joins. */
    long reconnectWindowMs = Guest.RECONNECT_WINDOW_MS;
    final UserPreferences preferences;
    final ExecutorService executor;
    /** Arrival, reconnection and end notifications of a guest, and own changes withdrawn, in order; on its executor. */
    final List<String> events = new ArrayList<>();
    /** Arrivals and departures of others told to this participant, in order; touched on its executor only. */
    final List<String> presence = new ArrayList<>();
    /** Remote changes applied to this participant's home; touched on its executor only. */
    int remoteApplications;
    /** As received by a guest at its arrival; touched on its executor only. */
    String hostFileName;
    /** The link a guest joined through, if any. */
    Link link;
    /** Whether a modal window is shown, as the plug-in senses it; touched on its executor only. */
    boolean modal;
    /**
     * What happened under a modal window, as {@code edited <id> <author>} or {@code deleted <id> <author>}; on its
     * executor only.
     */
    final List<String> windowEvents = new ArrayList<>();
    /**
     * Conflicts told: at a guest {@code lost <id> <author>} and {@code duplicate <id>}, at the host
     * {@code refused <guest> <count>} and {@code content refused <guest> <reason>}; on its executor only.
     */
    final List<String> conflicts = new ArrayList<>();
    /** Undoable edits of this participant's controllers; touched on its executor only. */
    final UndoableEditSupport undoSupport = new UndoableEditSupport();
    private final UndoManager undoManager = new UndoManager();
    private PlanController plan;
    private Guest guestSession;

    private Participant(String name) {
      this.name = name;
      this.executor = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, name + "-edt");
        thread.setDaemon(true);
        return thread;
      });
      this.preferences = new TestPreferences(catalogFolder);
      undoSupport.addUndoableEditListener(event -> undoManager.addEdit(event.getEdit()));
    }

    /** SH3D's plan controller of this home, whose edits {@link #undo} undoes; on this participant's executor. */
    PlanController plan() {
      if (plan == null) {
        plan = new PlanController(home, preferences, NO_VIEWS, null, undoSupport);
      }
      return plan;
    }

    /** SH3D's furniture controller of this home, whose edits {@link #undo} undoes; on this participant's executor. */
    FurnitureController furniture() {
      return new FurnitureController(home, preferences, NO_VIEWS, null, undoSupport);
    }

    /** SH3D's edit window controller of the selected furniture, whose edits {@link #undo} undoes. */
    HomeFurnitureController furnitureWindow() {
      return new HomeFurnitureController(home, preferences, NO_VIEWS, null, undoSupport);
    }

    /** As the rewired undo action: before, SH3D's undo, after. */
    UndoOutcome undo() throws Exception {
      return undoOrRedo(undoManager::undo);
    }

    UndoOutcome redo() throws Exception {
      return undoOrRedo(undoManager::redo);
    }

    private UndoOutcome undoOrRedo(Runnable action) throws Exception {
      return call(home -> {
        if (this == host) {
          hostSession.beforeUndo();
          action.run();
          return hostSession.undone();
        }
        guestSession.beforeUndo();
        action.run();
        return guestSession.undone();
      });
    }

    /** Notes own additions taken back, as {@code withdrawn <reason> <name>}. */
    private void withdrawn(List<RefusedContent> refused) {
      for (RefusedContent refusal : refused) {
        events.add("withdrawn " + refusal.refusal.reason + " "
            + (refusal.object instanceof HomePieceOfFurniture ? ((HomePieceOfFurniture) refusal.object).getName()
                : refusal.object.getClass().getSimpleName()));
      }
    }

    private void underModalWindow(String what, Object object, int author) {
      windowEvents.add(what + " " + (object instanceof HomeObject ? ((HomeObject) object).getId()
          : object.getClass().getSimpleName()) + " " + author);
    }

    /** Waits until this guest has had {@code count} notifications, and returns them all. */
    List<String> awaitEvents(int count) throws Exception {
      return await(events, count);
    }

    /** Waits until this participant was told of {@code count} arrivals and departures, and returns them all. */
    List<String> awaitPresence(int count) throws Exception {
      return await(presence, count);
    }

    /** This guest's participant id. */
    int id() throws Exception {
      return call(home -> guestSession.id());
    }

    /** The seq of the last batch this guest handled. */
    long lastSeq() throws Exception {
      return call(home -> guestSession.lastSeq());
    }

    /** Participant ids and names as this guest knows them. */
    Map<Integer, String> participants() throws Exception {
      return call(home -> guestSession.participants());
    }

    void leave() throws Exception {
      edit(home -> guestSession.close());
    }

    private List<String> await(List<String> list, int count) throws Exception {
      long deadline = System.currentTimeMillis() + 30_000;
      List<String> received;
      while ((received = call(home -> new ArrayList<>(list))).size() < count) {
        if (System.currentTimeMillis() > deadline) {
          throw new AssertionError(name + " had only " + received);
        }
        Thread.sleep(20);
      }
      return received;
    }

    /** Runs {@code task} on this participant's executor and returns its result. */
    <T> T call(Function<Home, T> task) throws Exception {
      try {
        return executor.submit(() -> task.apply(home)).get();
      } catch (ExecutionException e) {
        if (e.getCause() instanceof Error) {
          throw (Error) e.getCause();
        }
        throw (Exception) e.getCause();
      }
    }

    void edit(Consumer<Home> edit) throws Exception {
      call(home -> {
        edit.accept(home);
        return null;
      });
    }

    /**
     * Holds this participant's executor, after {@code edit}, until the returned latch is released: what it
     * receives meanwhile, and what it sends, queues up.
     */
    CountDownLatch hold(Consumer<Home> edit) {
      CountDownLatch release = new CountDownLatch(1);
      executor.execute(() -> {
        edit.accept(home);
        try {
          release.await();
        } catch (InterruptedException e) {
          Thread.currentThread().interrupt();
        }
      });
      return release;
    }

    /** A new piece of the default catalog, not yet added to the home. */
    HomePieceOfFurniture newPiece(String catalogId) {
      return new HomePieceOfFurniture(preferences.getFurnitureCatalog().getPieceOfFurnitureWithId(catalogId));
    }

    /** A new piece imported with {@code model} and {@code icon}, outside any catalog, not yet added to the home. */
    HomePieceOfFurniture importedPiece(Content model, Content icon) {
      return new HomePieceOfFurniture(new CatalogPieceOfFurniture(null, "Imported", null, icon, model, 50, 60, 70, 0,
          true, null, null, true, null, null));
    }

    HomePieceOfFurniture piece(String id) throws Exception {
      return call(home -> piece(home, id));
    }

    /** The piece of this id at any depth, or null; on this participant's executor. */
    HomePieceOfFurniture piece(Home home, String id) {
      return (HomePieceOfFurniture) home.getHomeObjects().stream()
          .filter(object -> object instanceof HomePieceOfFurniture && object.getId().equals(id)).findFirst().orElse(null);
    }
  }

  /**
   * A TCP relay between a guest and the host, like a network: it can stall what it carries, go down and come back
   * up, or drop the guest's side alone. Each connection the guest makes goes through it.
   */
  static final class Link implements AutoCloseable {
    private final ServerSocket server = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
    private final List<Pair> pairs = Collections.synchronizedList(new ArrayList<>());
    private volatile boolean down;

    private Link(int hostPort) throws IOException {
      Thread accept = new Thread(() -> {
        while (true) {
          try {
            Socket guestSide = server.accept();
            if (down) {
              guestSide.close();
              continue;
            }
            Pair pair = new Pair(guestSide, new Socket(InetAddress.getLoopbackAddress(), hostPort));
            pairs.add(pair);
            pair.pump(guestSide, pair.hostSide, () -> pair.upStopped);
            pair.pump(pair.hostSide, guestSide, () -> pair.downStopped);
          } catch (IOException e) {
            if (server.isClosed()) {
              return;
            }
          }
        }
      }, "link-accept");
      accept.setDaemon(true);
      accept.start();
    }

    int port() {
      return server.getLocalPort();
    }

    /**
     * Stops or resumes carrying bytes guest → host ({@code up}) and host → guest ({@code down}) on the current
     * connections; later ones carry.
     */
    void carry(boolean up, boolean down) {
      for (Pair pair : snapshot()) {
        pair.upStopped = !up;
        pair.downStopped = !down;
      }
    }

    /** Breaks every connection, losing what they held, and refuses new ones until {@link #up}. */
    void down() {
      refuse();
      for (Pair pair : snapshot()) {
        pair.close();
      }
    }

    /** Accepts new connections and closes them at once, until {@link #up}; the current ones go on. */
    void refuse() {
      down = true;
    }

    void up() {
      down = false;
    }

    /** Breaks the guest's side of every connection; the host's side stays open and silent. */
    void dropGuestSide() {
      for (Pair pair : snapshot()) {
        pair.dropped = true;
        Pair.closeQuietly(pair.guestSide);
      }
    }

    private List<Pair> snapshot() {
      synchronized (pairs) {
        return new ArrayList<>(pairs);
      }
    }

    @Override
    public void close() {
      down();
      Pair.closeQuietly(server);
    }

    private static final class Pair {
      final Socket guestSide;
      final Socket hostSide;
      volatile boolean upStopped;
      volatile boolean downStopped;
      volatile boolean dropped;

      Pair(Socket guestSide, Socket hostSide) {
        this.guestSide = guestSide;
        this.hostSide = hostSide;
      }

      void pump(Socket from, Socket to, BooleanSupplier stopped) {
        Thread thread = new Thread(() -> {
          byte[] buffer = new byte[8192];
          try {
            InputStream in = from.getInputStream();
            OutputStream out = to.getOutputStream();
            while (true) {
              int read = in.read(buffer);
              if (read < 0) {
                break;
              }
              // Holds what was read while stopped, so that nothing passes once stopped.
              while (stopped.getAsBoolean()) {
                Thread.sleep(10);
              }
              out.write(buffer, 0, read);
            }
          } catch (IOException | InterruptedException e) {
            // Closed.
          }
          if (!dropped) {
            close();
          }
        }, "link-pump");
        thread.setDaemon(true);
        thread.start();
      }

      void close() {
        closeQuietly(guestSide);
        closeQuietly(hostSide);
      }

      static void closeQuietly(Closeable closeable) {
        try {
          closeable.close();
        } catch (IOException ignored) {
          // Already closed.
        }
      }
    }
  }

  /** Each participant has its own catalog, made of the same contents, as with an installed default catalog. */
  private static final class TestPreferences extends UserPreferences {
    TestPreferences(Path catalogFolder) {
      FurnitureCatalog catalog = new FurnitureCatalog();
      try {
        URLContent model = new URLContent(catalogFolder.resolve("chair.obj").toUri().toURL());
        catalog.add(new FurnitureCategory("Test"), new CatalogPieceOfFurniture(CHAIR, "Chair", null, null, model, 40,
            45, 90, 0, true, null, null, true, null, null));
        setPatternsCatalog(new PatternsCatalog(Arrays.asList(new CatalogTexture("hatchUp", model, 10, 10),
            new CatalogTexture("crossHatch", model, 10, 10))));
      } catch (IOException e) {
        throw new UncheckedIOException(e);
      }
      setFurnitureCatalog(catalog);
      setTexturesCatalog(new TexturesCatalog());
      setUnit(LengthUnit.CENTIMETER);
    }

    @Override
    public void write() {}

    @Override
    public void addLanguageLibrary(String location) {}

    @Override
    public boolean languageLibraryExists(String location) {
      return false;
    }

    @Override
    public void addFurnitureLibrary(String location) {}

    @Override
    public boolean furnitureLibraryExists(String location) {
      return false;
    }

    @Override
    public void addTexturesLibrary(String location) {}

    @Override
    public boolean texturesLibraryExists(String location) {
      return false;
    }

    @Override
    public List<Library> getLibraries() {
      return Collections.emptyList();
    }
  }
}
