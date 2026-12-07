package sh3drealtime.session;

import com.eteks.sweethome3d.model.CatalogPieceOfFurniture;
import com.eteks.sweethome3d.model.Content;
import com.eteks.sweethome3d.model.FurnitureCatalog;
import com.eteks.sweethome3d.model.FurnitureCategory;
import com.eteks.sweethome3d.model.Home;
import com.eteks.sweethome3d.model.HomePieceOfFurniture;
import com.eteks.sweethome3d.model.Library;
import com.eteks.sweethome3d.model.TexturesCatalog;
import com.eteks.sweethome3d.model.UserPreferences;
import com.eteks.sweethome3d.tools.URLContent;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * A host and N guests in one JVM, each on a real {@link Home} with its own single-thread executor standing in for
 * the EDT, linked by the real protocol over loopback TCP.
 */
final class SessionHarness implements AutoCloseable {
  static final String CHAIR = "test#chair";
  private static final long CALM_TIMEOUT_MS = 10_000;

  private final Path catalogFolder;
  private final Participant host;
  private final Host hostSession;
  private final List<Participant> guests = new ArrayList<>();

  private SessionHarness(Consumer<Participant> hostSetup) throws Exception {
    catalogFolder = Files.createTempDirectory("sh3drealtime-catalog");
    Files.write(catalogFolder.resolve("chair.obj"), "v 0 0 0\nv 1 0 0\nv 0 1 0\nf 1 2 3\n".getBytes(StandardCharsets.US_ASCII));
    host = new Participant("host");
    host.edit(home -> hostSetup.accept(host));
    hostSession = host.call(home -> {
      try {
        return Host.open(home, host.preferences, host.executor, InetAddress.getLoopbackAddress(), 0,
            () -> host.remoteApplications++);
      } catch (IOException e) {
        throw new UncheckedIOException(e);
      }
    });
  }

  /** Opens the host's home, built by {@code hostSetup} on the host's executor, then joins {@code guestCount} guests. */
  static SessionHarness start(int guestCount, Consumer<Participant> hostSetup) throws Exception {
    SessionHarness harness = new SessionHarness(hostSetup);
    for (int i = 0; i < guestCount; i++) {
      harness.join();
    }
    harness.awaitCalm();
    return harness;
  }

  Participant join() throws Exception {
    Participant guest = new Participant("guest" + (guests.size() + 1));
    guest.guestSession = guest.call(home -> {
      try {
        return Guest.join(home, guest.preferences, guest.executor, InetAddress.getLoopbackAddress(),
            hostSession.port(), guest.name, new Guest.Listener() {
              @Override
              public void joined(String hostFileName) {
                guest.hostFileName = hostFileName;
                guest.events.add("joined");
              }

              @Override
              public void closed() {
                guest.events.add("closed");
              }

              @Override
              public void remoteApplied() {
                guest.remoteApplications++;
              }
            });
      } catch (IOException e) {
        throw new UncheckedIOException(e);
      }
    });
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

  /** Number of batches the host has ordered so far. */
  long hostSeq() throws Exception {
    return host.call(home -> hostSession.seq());
  }

  /** SHA-1s, in hex, of the contents guests requested from the host so far. */
  List<String> hostRequests() throws Exception {
    return host.call(home -> new ArrayList<>(hostSession.requests()));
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

  void closeHost() throws Exception {
    host.call(home -> {
      hostSession.close();
      return null;
    });
  }

  @Override
  public void close() throws Exception {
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
    final Home home = new Home();
    final UserPreferences preferences;
    final ExecutorService executor;
    /** Arrival and loss notifications of a guest, in order; touched on its executor only. */
    final List<String> events = new ArrayList<>();
    /** Remote changes applied to this participant's home; touched on its executor only. */
    int remoteApplications;
    /** As received by a guest at its arrival; touched on its executor only. */
    String hostFileName;
    private Guest guestSession;

    private Participant(String name) {
      this.name = name;
      this.executor = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, name + "-edt");
        thread.setDaemon(true);
        return thread;
      });
      this.preferences = new TestPreferences(catalogFolder);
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
      return call(home -> home.getFurniture().stream().filter(p -> p.getId().equals(id)).findFirst().orElse(null));
    }
  }

  /** Each participant has its own catalog, made of the same contents, as with an installed default catalog. */
  private static final class TestPreferences extends UserPreferences {
    TestPreferences(Path catalogFolder) {
      FurnitureCatalog catalog = new FurnitureCatalog();
      try {
        catalog.add(new FurnitureCategory("Test"), new CatalogPieceOfFurniture(CHAIR, "Chair", null, null,
            new URLContent(catalogFolder.resolve("chair.obj").toUri().toURL()), 40, 45, 90, 0, true, null, null, true,
            null, null));
      } catch (IOException e) {
        throw new UncheckedIOException(e);
      }
      setFurnitureCatalog(catalog);
      setTexturesCatalog(new TexturesCatalog());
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
