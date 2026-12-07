package sh3drealtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import com.eteks.sweethome3d.HomeFrameController;
import com.eteks.sweethome3d.io.DefaultUserPreferences;
import com.eteks.sweethome3d.io.HomeFileRecorder;
import com.eteks.sweethome3d.model.CollectionEvent;
import com.eteks.sweethome3d.model.Home;
import com.eteks.sweethome3d.model.HomeApplication;
import com.eteks.sweethome3d.model.HomePieceOfFurniture;
import com.eteks.sweethome3d.model.HomeRecorder;
import com.eteks.sweethome3d.model.RecorderException;
import com.eteks.sweethome3d.model.UserPreferences;
import com.eteks.sweethome3d.plugin.HomePluginController;
import com.eteks.sweethome3d.plugin.Plugin;
import com.eteks.sweethome3d.plugin.PluginManager;
import com.eteks.sweethome3d.swing.FileContentManager;
import com.eteks.sweethome3d.swing.SwingViewFactory;
import com.eteks.sweethome3d.viewcontroller.HomeView.ActionType;
import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.beans.PropertyChangeListener;
import java.io.File;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.URL;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.AbstractButton;
import javax.swing.Action;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JRootPane;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import sh3drealtime.session.WelcomingHost;

/** Sessions between real Sweet Home 3D windows of one application, with the built plug-in; needs a display. */
class SessionWindowsTest {
  private static final List<String> SESSION_ITEMS = Arrays.asList("Open to network…", "Join…", "Leave session");
  private static String userHome;

  private final UserPreferences preferences = new DefaultUserPreferences() {
    @Override
    public void write() {}
  };
  /** Released by a test to let a save finish. */
  private volatile CountDownLatch writeRelease = new CountDownLatch(0);
  private final HomeRecorder recorder = new HomeRecorder() {
    @Override
    public void writeHome(Home home, String name) throws RecorderException {
      try {
        writeRelease.await();
      } catch (InterruptedException e) {
        throw new RecorderException(e.toString());
      }
    }

    @Override
    public Home readHome(String name) {
      throw new UnsupportedOperationException();
    }

    @Override
    public boolean exists(String name) {
      return false;
    }
  };
  private final HomeApplication application = new HomeApplication() {
    @Override
    public HomeRecorder getHomeRecorder() {
      return recorder;
    }

    @Override
    public UserPreferences getUserPreferences() {
      return preferences;
    }
  };
  private final Map<Home, HomeFrameController> frames = new HashMap<>();

  @BeforeAll
  static void needsADisplayAndNoJava3D() throws Exception {
    assumeFalse(GraphicsEnvironment.isHeadless(), "needs a display");
    System.setProperty("com.eteks.sweethome3d.no3D", "true");
    // Guests write their local copies under it, except on Windows.
    userHome = System.getProperty("user.home");
    System.setProperty("user.home", Files.createTempDirectory("sh3drealtime-home").toString());
  }

  @AfterAll
  static void restoreUserHome() {
    if (userHome != null) {
      System.setProperty("user.home", userHome);
    }
  }

  @BeforeEach
  void openAWindowForEachHomeAdded() throws Exception {
    preferences.setLanguage("en");
    PluginManager plugins = new PluginManager(new URL[] {new File(System.getProperty("sh3drealtime.sh3p")).toURI().toURL()});
    application.addHomesListener(event -> {
      if (event.getType() == CollectionEvent.Type.ADD) {
        HomeFrameController frame = new HomeFrameController(event.getItem(), application, new SwingViewFactory(),
            new FileContentManager(preferences), plugins);
        frame.displayView();
        frames.put(event.getItem(), frame);
      }
    });
  }

  @AfterEach
  void closeEverything() throws Exception {
    onEdt(() -> {
      for (Home home : new ArrayList<>(application.getHomes())) {
        application.deleteHome(home);
      }
      for (Window window : Window.getWindows()) {
        window.dispose();
      }
      return null;
    });
  }

  @Test
  void theSessionMenuComesJustBeforeHelpAndNothingIsInTheToolBar() throws Exception {
    Home home = open(new Home());

    List<String> menus = onEdt(() -> {
      List<String> names = new ArrayList<>();
      JMenuBar bar = frame(home).getJMenuBar();
      for (int i = 0; i < bar.getMenuCount(); i++) {
        names.add(bar.getMenu(i).getText());
      }
      return names;
    });
    assertEquals(menus.indexOf("Help") - 1, menus.indexOf("Session"), menus.toString());
    assertEquals(SESSION_ITEMS, onEdt(() -> itemNames(home)));
    assertFalse(onEdt(() -> sessionItem(home, 2).isEnabled()), "Leave session outside a session");
    assertEquals(0, onEdt(() -> sessionButtonsOutsideMenus(frame(home).getContentPane())));
  }

  @Test
  void aGuestJoinsInANewWindowAndFollowsTheHostsMoves() throws Exception {
    Home hostHome = new Home();
    HomePieceOfFurniture chair = new HomePieceOfFurniture(
        preferences.getFurnitureCatalog().getCategories().get(0).getFurniture().get(0));
    chair.setX(120);
    hostHome.addPieceOfFurniture(chair);
    open(hostHome);

    int port = onEdt(() -> plugin(hostHome).openToNetwork(0, "Alice", ""));
    join(hostHome, port, "Bob", "");
    await(() -> application.getHomes().size() == 2 && piece(application.getHomes().get(1)) != null);
    Home guestHome = onEdt(() -> application.getHomes().get(1));
    assertEquals(120, onEdt(() -> piece(guestHome).getX()).floatValue());

    onEdt(() -> {
      chair.setX(321);
      return null;
    });
    await(() -> piece(guestHome).getX() == 321);

    assertEquals("Close to network", onEdt(() -> sessionItem(hostHome, 0).getText()));
    assertFalse(onEdt(() -> sessionItem(guestHome, 0).isEnabled()), "Open to network in a guest window");
    assertTrue(onEdt(() -> sessionItem(guestHome, 2).isEnabled()), "Leave session in a guest window");
    assertTrue(onEdt(() -> sessionItem(hostHome, 1).isEnabled()), "Join in a host window");
  }

  /** Scenarios S1 and S3 of docs/research/modified-apres-annulation.md, at the host. */
  @Test
  void bothSessionLogsWarnThatReceivedModelsGoThroughAdditionalLoaders() throws Exception {
    String property = "com.eteks.sweethome3d.j3d.additionalLoaderClasses";
    System.setProperty(property, "com.example.UnknownLoader");
    try {
      Home[] homes = hostAndGuest();

      for (Home home : homes) {
        assertTrue(onEdt(() -> bar(home).window.log.text()).contains("com.example.UnknownLoader"));
      }
    } finally {
      System.clearProperty(property);
    }
  }

  @Test
  void aGuestWindowHasTheHostsWallHeightAndThePreferencesKeepTheirs() throws Exception {
    float preferred = onEdt(preferences::getNewWallHeight);
    Home hostHome = open(new Home(preferred + 71));
    int port = onEdt(() -> plugin(hostHome).openToNetwork(0, "Alice", ""));

    Home guestHome = join(hostHome, port, "Bob");

    assertEquals(preferred + 71, onEdt(guestHome::getWallHeight).floatValue());
    assertEquals(preferred, onEdt(preferences::getNewWallHeight).floatValue());
  }

  @Test
  void undoLeavesTheHostModifiedWhileAReceivedOperationIsUnsaved() throws Exception {
    Home[] homes = hostAndGuest();
    Home hostHome = homes[0];
    Home guestHome = homes[1];
    onEdt(() -> {
      hostHome.setModified(false);
      piece(guestHome).setX(200);
      return null;
    });
    await(() -> piece(hostHome).getX() == 200);
    assertTrue(onEdt(hostHome::isModified), "after a received operation");

    assertStaysModifiedThroughUndoAndRedo(hostHome);

    onEdt(() -> {
      hostHome.setModified(false);
      addPiece(hostHome);
      run(hostHome, ActionType.UNDO);
      return null;
    });
    assertFalse(onEdt(hostHome::isModified), "saved, then a local change undone");
  }

  @Test
  void undoLeavesTheGuestModifiedWhileAReceivedOperationIsUnsaved() throws Exception {
    Home[] homes = hostAndGuest();
    Home hostHome = homes[0];
    Home guestHome = homes[1];
    onEdt(() -> {
      guestHome.setModified(false);
      piece(hostHome).setX(300);
      return null;
    });
    await(() -> piece(guestHome).getX() == 300);
    assertTrue(onEdt(guestHome::isModified), "after a received operation");

    assertStaysModifiedThroughUndoAndRedo(guestHome);
  }

  /** As an edit window: shown modal, then on OK hidden and writing back what it read at its opening (ADR 0008). */
  @Test
  void aModalWindowWritingBackItsOpeningValuesKeepsWhatAnotherChangedMeanwhile() throws Exception {
    Home[] homes = hostAndGuest();
    Home hostHome = homes[0];
    Home guestHome = homes[1];
    float opening = onEdt(() -> piece(guestHome).getX());
    JDialog window = onEdt(() -> {
      guestHome.setSelectedItems(Collections.singletonList(piece(guestHome)));
      JDialog dialog = new JDialog(frame(guestHome), true);
      SwingUtilities.invokeLater(() -> dialog.setVisible(true));
      return dialog;
    });
    await(window::isShowing);
    onEdt(() -> {
      piece(hostHome).setX(opening + 100);
      return null;
    });
    await(() -> piece(guestHome).getX() == opening + 100);
    onEdt(() -> {
      window.dispose();
      piece(guestHome).setX(opening);
      piece(guestHome).setName("Bob's chair");
      return null;
    });
    await(() -> "Bob's chair".equals(piece(hostHome).getName()));

    assertEquals(opening + 100, onEdt(() -> piece(hostHome).getX()));
    assertEquals(opening + 100, onEdt(() -> piece(guestHome).getX()));
    String signal = "Alice is also changing \"" + newPiece().getName()
        + "\"; their changes stay on the fields you don't touch";
    assertTrue(onEdt(() -> bar(guestHome).window.log.text()).contains(signal));
    assertEquals(signal, onEdt(() -> bar(guestHome).signal.getText()), "an info in the bar, behind the window");
  }

  @Test
  void aPieceDeletedUnderAnEditWindowClosedWithOkIsAWarning() throws Exception {
    Home guestHome = deleteUnderAnEditWindow(JOptionPane.OK_OPTION);

    String signal = "Your changes to \"" + newPiece().getName() + "\" are lost: Alice deleted it";
    await(() -> signal.equals(bar(guestHome).signal.getText()));
    assertEquals("Session (1)", onEdt(() -> bar(guestHome).button.getText()));
  }

  @Test
  void aPieceDeletedUnderAnEditWindowClosedWithCancelIsLoggedOnly() throws Exception {
    Home guestHome = deleteUnderAnEditWindow(JOptionPane.CANCEL_OPTION);

    String line = "Alice deleted \"" + newPiece().getName() + "\" while a window was open";
    await(() -> bar(guestHome).window.log.text().contains(line));
    assertEquals("", onEdt(() -> bar(guestHome).signal.getText()));
    assertEquals("Session", onEdt(() -> bar(guestHome).button.getText()));
  }

  /** The host deletes the guest's piece under an edit window, as SH3D's, which then closes with {@code option}. */
  private Home deleteUnderAnEditWindow(int option) throws Exception {
    Home[] homes = hostAndGuest();
    Home hostHome = homes[0];
    Home guestHome = homes[1];
    JOptionPane pane = onEdt(() -> new JOptionPane("Modify", JOptionPane.PLAIN_MESSAGE, JOptionPane.OK_CANCEL_OPTION));
    JDialog window = onEdt(() -> {
      guestHome.setSelectedItems(Collections.singletonList(piece(guestHome)));
      JDialog dialog = pane.createDialog(frame(guestHome), "Modify furniture");
      SwingUtilities.invokeLater(() -> dialog.setVisible(true));
      return dialog;
    });
    await(window::isShowing);
    onEdt(() -> {
      hostHome.deletePieceOfFurniture(piece(hostHome));
      return null;
    });
    await(() -> piece(guestHome) == null);
    onEdt(() -> {
      pane.setValue(option);
      return null;
    });
    await(() -> !window.isShowing());
    return guestHome;
  }

  @Test
  void aCompleteUndoSaysNothing() throws Exception {
    Home[] homes = hostAndGuest();
    Home hostHome = homes[0];
    Home guestHome = homes[1];
    float x = onEdt(() -> piece(guestHome).getX());
    onEdt(() -> {
      guestHome.setSelectedItems(guestHome.getFurniture());
      frames.get(guestHome).getHomeController().getPlanController().moveSelection(50, 0);
      return null;
    });
    await(() -> piece(hostHome).getX() == x + 50);
    int lines = onEdt(() -> bar(guestHome).window.log.getSize());

    onEdt(() -> {
      run(guestHome, ActionType.UNDO);
      return null;
    });

    await(() -> piece(hostHome).getX() == x);
    assertEquals(lines, onEdt(() -> bar(guestHome).window.log.getSize()));
    assertEquals("", onEdt(() -> bar(guestHome).signal.getText()));
  }

  @Test
  void undoingTheMoveOfAPieceAnotherDeletedWarnsThatNothingWasUndoneAndWhoDeletedIt() throws Exception {
    Home[] homes = hostAndGuest();
    Home hostHome = homes[0];
    Home guestHome = homes[1];
    onEdt(() -> {
      guestHome.setSelectedItems(guestHome.getFurniture());
      frames.get(guestHome).getHomeController().getPlanController().moveSelection(50, 0);
      return null;
    });
    float moved = onEdt(() -> piece(guestHome).getX());
    await(() -> piece(hostHome).getX() == moved);
    onEdt(() -> {
      hostHome.deletePieceOfFurniture(piece(hostHome));
      return null;
    });
    await(() -> piece(guestHome) == null);

    onEdt(() -> {
      run(guestHome, ActionType.UNDO);
      return null;
    });

    String signal = "Nothing to undo; written or deleted since by others: " + newPiece().getName() + " (Alice)";
    assertTrue(onEdt(() -> bar(guestHome).window.log.text()).contains(signal));
    assertEquals(signal, onEdt(() -> bar(guestHome).signal.getText()));
    assertEquals("Session (1)", onEdt(() -> bar(guestHome).button.getText()));
  }

  @Test
  void anOperationReceivedDuringASaveLeavesTheHomeModified() throws Exception {
    Home[] homes = hostAndGuest();
    Home hostHome = homes[0];
    Home guestHome = homes[1];
    onEdt(() -> {
      hostHome.setName(new File(System.getProperty("java.io.tmpdir"), "sh3drealtime-saved.sh3d").getPath());
      return null;
    });

    assertFalse(save(hostHome, () -> null), "saved with nothing received meanwhile");
    assertTrue(save(hostHome, () -> {
      onEdt(() -> {
        piece(guestHome).setX(400);
        return null;
      });
      await(() -> piece(hostHome).getX() == 400);
      return null;
    }), "saved while an operation was received");
  }

  @Test
  void aGuestWindowIsNamedAfterItsLocalCopyWrittenAtArrival() throws Exception {
    Home[] homes = hostAndGuest();
    Home guestHome = homes[1];

    File copy = new File(onEdt(guestHome::getName));
    assertEquals(new File(System.getProperty("user.home"), "Sweet Home 3D Realtime"), copy.getParentFile());
    assertTrue(copy.getName().matches("Villa \\d{4}-\\d\\d-\\d\\d \\d\\dh\\d\\d( \\(\\d+\\))?\\.sh3d"), copy.getName());
    assertEquals(copy.getPath(), onEdt(() -> preferences.getRecentHomes().get(0)));
    await(() -> copy.length() > 0);
    assertEquals(1, read(copy.getPath()).getFurniture().size());
  }

  @Test
  void leavingTheSessionWritesTheLocalCopyAndLeavesAnOrdinaryHome() throws Exception {
    Home[] homes = hostAndGuest();
    Home guestHome = homes[1];
    String name = onEdt(guestHome::getName);

    onEdt(() -> {
      piece(guestHome).setX(555);
      return null;
    });
    SwingUtilities.invokeLater(() -> sessionItem(guestHome, 2).doClick());
    assertTrue(answer(JOptionPane.YES_OPTION).contains(name), "names the local copy");

    await(() -> savedX(name) == 555);
    assertEquals(name, onEdt(guestHome::getName));
    assertFalse(onEdt(() -> sessionItem(guestHome, 2).isEnabled()), "Leave session after the session");
    assertNull(onEdt(() -> plugin(guestHome).localCopy));
    assertNull(onEdt(() -> bar(guestHome)), "bar after the session");
  }

  @Test
  void theSessionBarShowsTheRoleAndTheLocalCopyOnlyDuringTheSession() throws Exception {
    Home hostHome = open(new Home());
    assertNull(onEdt(() -> bar(hostHome)), "bar outside a session");

    int port = onEdt(() -> plugin(hostHome).openToNetwork(0, "Alice", ""));
    assertEquals("Host · 1 participant", onEdt(() -> bar(hostHome).role.getText()));
    assertSame(onEdt(() -> ((JRootPane) frames.get(hostHome).getHomeController().getView()).getContentPane()),
        onEdt(() -> bar(hostHome).getParent()), "in the content pane of the HomePane");

    Home guestHome = join(hostHome, port, "Bob");
    await(() -> bar(hostHome).role.getText().equals("Host · 2 participants"));
    assertEquals("Bob joined", onEdt(() -> bar(hostHome).signal.getText()));
    await(() -> bar(guestHome) != null);
    assertEquals("Guest of Alice · connected", onEdt(() -> bar(guestHome).role.getText()));
    assertEquals(onEdt(guestHome::getName), onEdt(() -> bar(guestHome).localCopy.getText()));
    assertTrue(onEdt(() -> bar(hostHome).localCopy.getText().isEmpty()), "no local copy at the host");

    SwingUtilities.invokeLater(() -> sessionItem(hostHome, 0).doClick());
    assertTrue(answer(JOptionPane.NO_OPTION).contains("1 guest"), "asks before closing with a guest");
    assertEquals("Close to network", onEdt(() -> sessionItem(hostHome, 0).getText()));
    SwingUtilities.invokeLater(() -> sessionItem(hostHome, 0).doClick());
    answer(JOptionPane.YES_OPTION);

    assertNull(onEdt(() -> bar(hostHome)), "host bar after closing");
    String ended = answer(JOptionPane.OK_OPTION);
    assertTrue(ended.contains("The host closed the shared home") && ended.contains(onEdt(guestHome::getName)), ended);
    assertNull(onEdt(() -> bar(guestHome)), "guest bar after the session");
  }

  @Test
  void theSessionWindowListsTheParticipantsThenTheLog() throws Exception {
    Home hostHome = open(new Home());
    int port = onEdt(() -> plugin(hostHome).openToNetwork(0, "Alice", ""));
    join(hostHome, port, "Bob");
    Home secondBob = join(hostHome, port, "Bob");
    await(() -> bar(secondBob) != null);

    onEdt(() -> {
      bar(secondBob).button.doClick();
      return null;
    });

    SessionWindow window = onEdt(() -> bar(secondBob).window);
    assertTrue(onEdt(window::isShowing));
    assertFalse(onEdt(window::isModal));
    assertEquals(Arrays.asList("Alice (host)", "Bob", "Bob (2) (you)"), onEdt(window::participantLabels));
    assertFalse(onEdt(() -> window.exclude.isVisible()), "Exclude at a guest");
    String joined = "Joined Alice at 127.0.0.1:" + port;
    assertTrue(onEdt(() -> window.log.text()).contains(joined), onEdt(() -> window.log.text()));
    File logFile = onEdt(() -> window.log.file());
    assertEquals(new File(new File(System.getProperty("user.home"), "Sweet Home 3D Realtime"), "Journaux"),
        logFile.getParentFile());
    assertEquals(new File(onEdt(secondBob::getName)).getName().replace(".sh3d", ".log"), logFile.getName());
    assertTrue(new String(Files.readAllBytes(logFile.toPath()), "UTF-8").contains(joined));

    onEdt(() -> {
      bar(secondBob).button.doClick();
      return null;
    });
    assertSame(window, onEdt(() -> bar(secondBob).window));
  }

  @Test
  void theHostExcludesAGuestAfterConfirmationAndTheGuestKeepsItsWindow() throws Exception {
    Home[] homes = hostAndGuest();
    Home hostHome = homes[0];
    Home guestHome = homes[1];
    await(() -> bar(guestHome) != null);
    String copy = onEdt(guestHome::getName);
    SessionWindow window = onEdt(() -> {
      bar(hostHome).button.doClick();
      return bar(hostHome).window;
    });
    assertEquals(Arrays.asList("Alice (host, you)", "Bob"), onEdt(window::participantLabels));

    SwingUtilities.invokeLater(() -> {
      window.participants.setSelectedIndex(1);
      window.exclude.doClick();
    });
    assertTrue(answer(JOptionPane.YES_OPTION).contains("Bob"), "names who is excluded");

    String ended = answer(JOptionPane.OK_OPTION);
    assertTrue(ended.contains("excluded you") && ended.contains(copy), ended);
    assertEquals(2, onEdt(() -> application.getHomes().size()));
    assertFalse(onEdt(() -> sessionItem(guestHome, 2).isEnabled()), "Leave session after an exclusion");
    await(() -> window.log.text().contains("Bob was excluded"));
    assertEquals(Arrays.asList("Alice (host, you)"), onEdt(window::participantLabels));
  }

  @Test
  void closingAGuestWindowWritesTheLocalCopyBeforeItCloses() throws Exception {
    Home[] homes = hostAndGuest();
    Home guestHome = homes[1];
    String name = onEdt(guestHome::getName);

    onEdt(() -> {
      piece(guestHome).setX(777);
      application.deleteHome(guestHome);
      return null;
    });

    assertEquals(777f, savedX(name));
  }

  @Test
  void aHostThatNeverWelcomesEndsTheArrivalAfterTenSecondsWithoutAWindowAndReopensTheJoinDialog() throws Exception {
    Home home = open(new Home());
    try (ServerSocket silentHost = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
      long start = System.nanoTime();
      join(home, silentHost.getLocalPort(), "Bob", "");

      String message = awaitMessage(15_000);
      long elapsedMs = (System.nanoTime() - start) / 1_000_000;
      assertTrue(message.startsWith("Can't reach 127.0.0.1:" + silentHost.getLocalPort()), message);
      assertTrue(elapsedMs >= 9_500 && elapsedMs < 12_000, elapsedMs + " ms");
      assertEquals(1, onEdt(() -> application.getHomes().size()), "no window opened");
    }
  }

  @Test
  void anArrivalCutBeforeTheStateClosesTheNewWindowWithAMessage() throws Exception {
    Home home = open(new Home());
    try (WelcomingHost host = new WelcomingHost()) {
      join(home, host.port(), "Bob", "");

      String message = awaitMessage(10_000);
      assertTrue(message.contains("lost"), message);
    }
    assertEquals(2, frames.size(), "a window opened once welcomed");
    assertEquals(1, onEdt(() -> application.getHomes().size()));
  }

  @Test
  void aWrongPasswordReopensTheJoinDialogWithAMessageWithoutAWindow() throws Exception {
    Home hostHome = open(new Home());
    int port = onEdt(() -> plugin(hostHome).openToNetwork(0, "Alice", "s3cret"));

    join(hostHome, port, "Bob", "secret");

    assertEquals("Wrong password for 127.0.0.1:" + port + ".", awaitMessage(10_000));
    assertEquals(1, onEdt(() -> application.getHomes().size()));
  }

  /** Asks the plug-in of {@code home}'s window to join, as its Join dialog does: the connection runs behind a dialog. */
  private void join(Home home, int port, String name, String password) {
    SwingUtilities.invokeLater(
        () -> plugin(home).join(InetSocketAddress.createUnresolved("127.0.0.1", port), name, password));
  }

  /** Waits up to {@code timeoutMs} for a dialog showing a message, closes it and returns its message. */
  private String awaitMessage(long timeoutMs) throws Exception {
    AtomicReference<String> message = new AtomicReference<>();
    await(() -> message.compareAndSet(null, message()) && message.get() != null, timeoutMs);
    return message.get();
  }

  /** Joins the home of {@code hostHome} as {@code name} and returns the new window's home, once it received it. */
  private Home join(Home hostHome, int port, String name) throws Exception {
    int windows = onEdt(() -> application.getHomes().size());
    join(hostHome, port, name, "");
    await(() -> application.getHomes().size() == windows + 1);
    Home home = onEdt(() -> application.getHomes().get(windows));
    await(() -> plugin(home).localCopy != null);
    return home;
  }

  private SessionBar bar(Home home) {
    return find(frame(home).getContentPane(), SessionBar.class);
  }

  /**
   * Waits for a dialog showing a message, answers it with {@code value} and returns its message, or the text it
   * shows above its fields.
   */
  private String answer(Object value) throws Exception {
    AtomicReference<String> message = new AtomicReference<>();
    await(() -> {
      for (Window window : Window.getWindows()) {
        JOptionPane pane = window instanceof JDialog && window.isShowing() ? find(window, JOptionPane.class) : null;
        if (pane != null) {
          message.set(pane.getMessage() instanceof String ? (String) pane.getMessage()
              : find(window, JTextArea.class).getText());
          pane.setValue(value);
          return true;
        }
      }
      return false;
    });
    return message.get();
  }

  /** A host window of Villa.sh3d with one piece, open to the network, and a guest window that received it. */
  private Home[] hostAndGuest() throws Exception {
    Home hostHome = new Home();
    hostHome.addPieceOfFurniture(newPiece());
    hostHome.setName(new File(System.getProperty("java.io.tmpdir"), "Villa.sh3d").getPath());
    open(hostHome);
    int port = onEdt(() -> plugin(hostHome).openToNetwork(0, "Alice", ""));
    join(hostHome, port, "Bob", "");
    await(() -> application.getHomes().size() == 2 && piece(application.getHomes().get(1)) != null);
    return new Home[] {hostHome, onEdt(() -> application.getHomes().get(1))};
  }

  private void assertStaysModifiedThroughUndoAndRedo(Home home) throws Exception {
    onEdt(() -> {
      addPiece(home);
      run(home, ActionType.UNDO);
      return null;
    });
    assertTrue(onEdt(home::isModified), "after a local change undone");
    onEdt(() -> {
      run(home, ActionType.REDO);
      run(home, ActionType.UNDO);
      return null;
    });
    assertTrue(onEdt(home::isModified), "after redo and undo");
  }

  /**
   * Changes {@code home} locally, saves it through its window's action, runs {@code whileWriting} during the write,
   * then returns modified.
   */
  private boolean save(Home home, Callable<Void> whileWriting) throws Exception {
    CountDownLatch release = new CountDownLatch(1);
    writeRelease = release;
    List<Boolean> changes = new ArrayList<>();
    PropertyChangeListener listener = event -> changes.add((Boolean) event.getNewValue());
    onEdt(() -> {
      addPiece(home);
      home.addPropertyChangeListener(Home.Property.MODIFIED, listener);
      run(home, ActionType.SAVE);
      return null;
    });
    try {
      whileWriting.call();
      release.countDown();
      await(() -> changes.contains(false));
      // Lets a mark posted when modified went false run.
      onEdt(() -> null);
      onEdt(() -> null);
      return onEdt(home::isModified);
    } finally {
      onEdt(() -> {
        home.removePropertyChangeListener(Home.Property.MODIFIED, listener);
        return null;
      });
    }
  }

  /** A local change, undoable like any user action. */
  private void addPiece(Home home) {
    frames.get(home).getHomeController().getFurnitureController().addFurniture(Collections.singletonList(newPiece()));
  }

  /** Runs an action of the window as its menu item would. */
  private void run(Home home, ActionType type) {
    JComponent pane = (JComponent) frames.get(home).getHomeController().getView();
    pane.getActionMap().get(type).actionPerformed(new ActionEvent(pane, ActionEvent.ACTION_PERFORMED, null));
  }

  private HomePieceOfFurniture newPiece() {
    return new HomePieceOfFurniture(preferences.getFurnitureCatalog().getCategories().get(0).getFurniture().get(0));
  }

  private Home open(Home home) throws Exception {
    onEdt(() -> {
      application.addHome(home);
      return null;
    });
    onEdt(() -> null);
    return home;
  }

  private JFrame frame(Home home) {
    return (JFrame) SwingUtilities.getWindowAncestor((Component) frames.get(home).getHomeController().getView());
  }

  private RealtimePlugin plugin(Home home) {
    for (Plugin plugin : ((HomePluginController) frames.get(home).getHomeController()).getPlugins()) {
      if (plugin instanceof RealtimePlugin) {
        return (RealtimePlugin) plugin;
      }
    }
    throw new AssertionError("plug-in not loaded");
  }

  private JMenu sessionMenu(Home home) {
    JMenuBar bar = frame(home).getJMenuBar();
    for (int i = 0; i < bar.getMenuCount(); i++) {
      if ("Session".equals(bar.getMenu(i).getText())) {
        return bar.getMenu(i);
      }
    }
    throw new AssertionError("no Session menu");
  }

  private List<String> itemNames(Home home) {
    List<String> names = new ArrayList<>();
    for (Component item : sessionMenu(home).getMenuComponents()) {
      if (item instanceof JMenuItem) {
        names.add(((JMenuItem) item).getText());
      }
    }
    return names;
  }

  private JMenuItem sessionItem(Home home, int index) {
    List<JMenuItem> items = new ArrayList<>();
    for (Component item : sessionMenu(home).getMenuComponents()) {
      if (item instanceof JMenuItem) {
        items.add((JMenuItem) item);
      }
    }
    return items.get(index);
  }

  private static int sessionButtonsOutsideMenus(Component component) {
    int count = 0;
    if (component instanceof AbstractButton && ((AbstractButton) component).getAction() != null
        && SESSION_ITEMS.contains(((AbstractButton) component).getAction().getValue(Action.NAME))) {
      count++;
    }
    if (component instanceof Container) {
      for (Component child : ((Container) component).getComponents()) {
        count += sessionButtonsOutsideMenus(child);
      }
    }
    return count;
  }

  /** X of the first piece of the home saved in {@code name}, NaN if not readable yet. */
  private float savedX(String name) {
    try {
      return read(name).getFurniture().get(0).getX();
    } catch (RecorderException e) {
      return Float.NaN;
    }
  }

  private Home read(String name) throws RecorderException {
    return new HomeFileRecorder(0, false, preferences, false, true, true).readHome(name);
  }

  private static HomePieceOfFurniture piece(Home home) {
    return home.getFurniture().isEmpty() ? null : home.getFurniture().get(0);
  }

  /**
   * The message of a showing dialog but the progress of an arrival, or the text it shows above its fields, closed
   * once read; null if none.
   */
  private String message() {
    for (Window window : Window.getWindows()) {
      if (window instanceof JDialog && window.isShowing()) {
        JOptionPane pane = find(window, JOptionPane.class);
        if (pane != null && String.valueOf(pane.getMessage()).startsWith("Joining ")) {
          continue;
        }
        if (pane != null && pane.getMessage() instanceof String) {
          window.dispose();
          return (String) pane.getMessage();
        }
        JTextArea text = pane == null ? null : find(window, JTextArea.class);
        if (text != null) {
          window.dispose();
          return text.getText();
        }
      }
    }
    return null;
  }

  private static <T> T find(Component component, Class<T> type) {
    if (type.isInstance(component)) {
      return type.cast(component);
    }
    if (component instanceof Container) {
      for (Component child : ((Container) component).getComponents()) {
        T found = find(child, type);
        if (found != null) {
          return found;
        }
      }
    }
    return null;
  }

  private static void await(Callable<Boolean> condition) throws Exception {
    await(condition, 10_000);
  }

  private static void await(Callable<Boolean> condition, long timeoutMs) throws Exception {
    long deadline = System.currentTimeMillis() + timeoutMs;

    while (!onEdt(condition)) {
      if (System.currentTimeMillis() > deadline) {
        throw new AssertionError("condition never met");
      }
      Thread.sleep(20);
    }
  }

  private static <T> T onEdt(Callable<T> task) throws Exception {
    AtomicReference<T> result = new AtomicReference<>();
    AtomicReference<Exception> failure = new AtomicReference<>();
    SwingUtilities.invokeAndWait(() -> {
      try {
        result.set(task.call());
      } catch (Exception e) {
        failure.set(e);
      }
    });
    if (failure.get() != null) {
      throw failure.get();
    }
    return result.get();
  }
}
