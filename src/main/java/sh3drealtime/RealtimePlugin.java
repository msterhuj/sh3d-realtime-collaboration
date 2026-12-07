package sh3drealtime;

import com.eteks.sweethome3d.io.FileUserPreferences;
import com.eteks.sweethome3d.io.HomeFileRecorder;
import com.eteks.sweethome3d.model.Home;
import com.eteks.sweethome3d.model.UserPreferences;
import com.eteks.sweethome3d.plugin.Plugin;
import com.eteks.sweethome3d.plugin.PluginAction;
import com.eteks.sweethome3d.viewcontroller.HomeView.ActionType;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dialog;
import java.awt.EventQueue;
import java.awt.Window;
import java.beans.PropertyChangeListener;
import java.io.File;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.function.IntConsumer;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JOptionPane;
import javax.swing.JProgressBar;
import javax.swing.JRootPane;
import javax.swing.SwingUtilities;
import sh3drealtime.content.ContentCheck;
import sh3drealtime.session.Bye;
import sh3drealtime.session.Guest;
import sh3drealtime.session.Host;
import sh3drealtime.session.Opening;
import sh3drealtime.session.RefusedContent;
import sh3drealtime.session.Version;
import sh3drealtime.sync.UndoOutcome;

/**
 * One instance per window. A window holds at most one session: it hosts its home, or it joined a shared home at its
 * creation. Everything runs on the EDT.
 */
public class RealtimePlugin extends Plugin {
  private static final Executor EDT = EventQueue::invokeLater;

  /** Handed from the window that asked to join to the new window, whose plug-in is created during newHome(). */
  private static Arrival pendingArrival;

  private Dialogs dialogs;
  private PluginAction openOrClose;
  private PluginAction join;
  private PluginAction leave;
  private PropertyChangeListener languageListener;
  private ModifiedFlag modifiedFlag;
  private Host host;
  private Guest guest;
  private boolean joined;
  /** In a guest window, from its arrival to the end of its session. */
  LocalCopy localCopy;
  /** Shown from the creation of a guest window until its arrival is applied or abandoned. */
  private JDialog progress;
  /** At the bottom of the window during its session, with its "Session" window and session log. */
  private SessionBar bar;
  /** Every participant of the session by id, departed ones included: an author keeps the name it had. */
  private final Map<Integer, String> names = new HashMap<>();
  /** The modal window shown when remote changes were last applied under one. */
  private Dialog modalWindow;
  private Bye reconnectCause;
  /** The last refusal the host pronounced: the batches of a drag repeat it. */
  private String lastRefusal;
  private boolean destroyed;

  public RealtimePlugin() {
    // Blocks XXE in received models: SH3D creates a fresh SAX parser per load, which reads this property.
    System.setProperty("javax.xml.accessExternalDTD", "");
  }

  @Override
  public void init() {
    dialogs = new Dialogs(getUserPreferences());
    openOrClose = action(() -> {
      if (host == null) {
        askOpen();
      } else {
        closeToNetwork();
      }
    });
    join = action(() -> askJoin(null, null));
    leave = action(() -> {
      if (dialogs.confirm(window(), dialogs.text("leaveConfirm", localCopy.path())) && joined) {
        endGuestSession();
      }
    });
    updateActions();
    languageListener = event -> updateActions();
    getUserPreferences().addPropertyChangeListener(UserPreferences.Property.LANGUAGE, languageListener);
    modifiedFlag = new ModifiedFlag(getHome());
    Arrival arrival = pendingArrival;
    pendingArrival = null;
    // The window's menus and tool bar are built after init().
    EventQueue.invokeLater(() -> {
      ActionRewiring.install((JComponent) getHomeController().getView(), new ActionRewiring.Hook() {
        @Override
        public void before(ActionType action) {
          if (action == ActionType.UNDO || action == ActionType.REDO) {
            beforeUndo();
          }
        }

        @Override
        public void after(ActionType action) {
          modifiedFlag.after(action);
          if (action == ActionType.UNDO || action == ActionType.REDO) {
            undone(action);
          }
        }
      });
      if (arrival != null) {
        arrive(arrival);
      }
    });
  }

  @Override
  public PluginAction[] getActions() {
    return new PluginAction[] {openOrClose, join, leave};
  }

  @Override
  public void destroy() {
    destroyed = true;
    getUserPreferences().removePropertyChangeListener(UserPreferences.Property.LANGUAGE, languageListener);
    modifiedFlag.close();
    if (localCopy != null) {
      localCopy.endAndWait();
      localCopy = null;
    }
    if (host != null) {
      closeHost();
    }
    endSession();
    if (progress != null) {
      progress.dispose();
      progress = null;
    }
    if (guest != null) {
      guest.close();
      guest = null;
    }
  }

  /**
   * Opens this window's home to the network, the host taking part as {@code name}, with {@code password}, empty for
   * none, and returns the port opened, {@code port} unless 0.
   */
  int openToNetwork(int port, String name, String password) throws IOException {
    host = Host.open(getHome(), getUserPreferences(), EDT, null, port, version(), name, password,
        new Host.Listener() {
          @Override
          public void remoteApplied() {
            modifiedFlag.remoteApplied();
          }

          @Override
          public void arrived(int id, String name) {
            RealtimePlugin.this.arrived(id, name);
          }

          @Override
          public void departed(int id, String name, Bye reason) {
            presence(dialogs.text("departed." + reason, name));
          }

          @Override
          public void contentsRefused(List<RefusedContent> refused) {
            showRefusals(refused);
          }

          @Override
          public void operationsRefused(int guest, int count) {
            logRefusal(dialogs.text("operationsRefused", count, author(guest)));
          }

          @Override
          public void contentRefused(int guest, ContentCheck.Refusal refusal) {
            logRefusal(dialogs.text("guestContentRefused", author(guest), dialogs.describe(refusal)));
          }

          @Override
          public boolean modalWindowShown() {
            return RealtimePlugin.this.modalWindowShown();
          }

          @Override
          public void editedUnderModalWindow(Object object, int author) {
            editedUnderWindow(object, author);
          }

          @Override
          public void deletedUnderModalWindow(Object object, int author) {
            deletedUnderWindow(object, author);
          }
        });
    String home = getHome().getName() == null ? dialogs.text("sharedHome")
        : new File(getHome().getName()).getName().replaceFirst("(?i)\\.sh3d$", "");
    startSession(new File(SessionLog.folder(), home + " " + LocalCopy.TIME.format(LocalDateTime.now()) + ".log"),
        host::exclude);
    log(SessionLog.Severity.INFO, dialogs.text("opened", String.valueOf(host.port())));
    warnOfAdditionalLoaders();
    updateSession();
    updateActions();
    return host.port();
  }

  /**
   * Connects to the shared home at {@code address} as {@code name}, with {@code password}, empty for none, behind a
   * progress dialog that can cancel; once the host welcomes this guest, receives the home in a new window.
   */
  void join(InetSocketAddress address, String name, String password) {
    String text = Arrival.text(address);
    JOptionPane pane = new JOptionPane(dialogs.text("joining", text), JOptionPane.INFORMATION_MESSAGE,
        JOptionPane.DEFAULT_OPTION, null, new Object[] {dialogs.text("cancel")});
    JDialog connecting = pane.createDialog(window(), dialogs.text("joinTitle"));
    pane.addPropertyChangeListener(JOptionPane.VALUE_PROPERTY, event -> {
      if (event.getNewValue() != JOptionPane.UNINITIALIZED_VALUE && connecting.isDisplayable()) {
        connecting.dispose();
        dialogs.showMessage(window(), dialogs.text("arrivalCancelled", text));
      }
    });
    Thread connect = new Thread(() -> {
      try {
        Guest guest = Guest.join(getUserPreferences(), EDT, InetAddress.getByName(address.getHostString()),
            address.getPort(), version(), name, password);
        EDT.execute(() -> {
          if (!connecting.isDisplayable()) {
            guest.close();
          } else {
            connecting.dispose();
            openArrivalWindow(new Arrival(address, this, guest));
          }
        });
      } catch (Guest.Refused e) {
        EDT.execute(() -> {
          if (connecting.isDisplayable()) {
            connecting.dispose();
            if (e.hostVersion != null) {
              dialogs.showVersionMismatch(window(), version(), e.hostVersion);
            } else {
              askJoin(text, dialogs.text("wrongPassword", text));
            }
          }
        });
      } catch (IOException e) {
        EDT.execute(() -> {
          if (connecting.isDisplayable()) {
            connecting.dispose();
            askJoin(text, dialogs.text("unreachable", text, e.getLocalizedMessage()));
          }
        });
      }
    }, "sh3drealtime-connect");
    connect.setDaemon(true);
    connect.start();
    // Modal: returns once cancelled, or once the connection, posted after it on the EDT, disposes it.
    connecting.setVisible(true);
  }

  /**
   * Opens the window of an arrival, whose plug-in is created during newHome(), with a home of the host's wall height,
   * which newHome() takes from the preferences.
   */
  private void openArrivalWindow(Arrival arrival) {
    pendingArrival = arrival;
    UserPreferences preferences = getUserPreferences();
    float wallHeight = preferences.getNewWallHeight();
    boolean handedOver;
    try {
      preferences.setNewWallHeight(arrival.guest.wallHeight());
      getHomeController().newHome();
    } finally {
      preferences.setNewWallHeight(wallHeight);
      handedOver = pendingArrival == null;
      pendingArrival = null;
    }
    if (!handedOver) {
      arrival.guest.close();
      throw new IllegalStateException("No plug-in initialized for the new window");
    }
  }

  private void askOpen() {
    Settings settings = settings();
    String error = null;
    boolean checked = false;
    while (dialogs.askOpen(window(), settings, error)) {
      if (!checked) {
        List<RefusedContent> refused = checkContents();
        if (refused == null) {
          return;
        }
        if (!refused.isEmpty()) {
          dialogs.showOpeningRefused(window(), refused);
          return;
        }
        checked = true;
      }
      try {
        openToNetwork(settings.port, settings.name, settings.password);
      } catch (IOException e) {
        error = dialogs.text("portUnavailable", String.valueOf(settings.port), e.getLocalizedMessage());
        continue;
      }
      settings.save();
      dialogs.showAddresses(window(), host.port());
      return;
    }
  }

  /**
   * Checks every content of the home behind a modal progress dialog, which keeps the home from changing meanwhile.
   *
   * @return the objects of the content refused, empty if none, or null if the contents could not be read
   */
  private List<RefusedContent> checkContents() {
    Opening opening = new Opening(getHome(), getUserPreferences());
    JProgressBar bar = new JProgressBar();
    JOptionPane pane = new JOptionPane(new Object[] {dialogs.text("checkingContents"), bar},
        JOptionPane.INFORMATION_MESSAGE, JOptionPane.DEFAULT_OPTION, null, new Object[0]);
    JDialog dialog = pane.createDialog(window(), dialogs.text("openTitle"));
    dialog.setDefaultCloseOperation(JDialog.DO_NOTHING_ON_CLOSE);
    Object[] result = new Object[1];
    Thread check = new Thread(() -> {
      Object outcome;
      try {
        outcome = opening.check((done, total) -> EventQueue.invokeLater(() -> {
          bar.setMaximum(total);
          bar.setValue(done);
        }));
      } catch (IOException | RuntimeException e) {
        outcome = e;
      }
      Object checkedOutcome = outcome;
      EventQueue.invokeLater(() -> {
        result[0] = checkedOutcome;
        dialog.dispose();
      });
    }, "sh3drealtime-opening");
    check.setDaemon(true);
    check.start();
    // Modal: returns once the check, posted after it on the EDT, disposes it.
    dialog.setVisible(true);
    if (result[0] instanceof Exception) {
      dialogs.showMessage(window(), dialogs.text("contentsUnreadable", ((Exception) result[0]).getLocalizedMessage()));
      return null;
    }
    @SuppressWarnings("unchecked")
    List<RefusedContent> refused = (List<RefusedContent>) result[0];
    return refused;
  }

  /**
   * Logs own additions taken back, then lists them in a dialog, outside of the session's EDT task: a modal dialog's
   * nested loop must not interleave with it.
   */
  private void showRefusals(List<RefusedContent> refused) {
    for (RefusedContent refusal : refused) {
      log(SessionLog.Severity.WARNING, dialogs.describeRefusal(refusal));
    }
    EventQueue.invokeLater(() -> {
      if (!destroyed) {
        dialogs.showRefusals(window(), refused);
      }
    });
  }

  private void closeToNetwork() {
    int guests = host.participants().size() - 1;
    if (guests == 0 || dialogs.confirm(window(), dialogs.text("closeConfirm", guests)) && host != null) {
      closeHost();
      updateActions();
    }
  }

  private void closeHost() {
    host.close();
    host = null;
    log(SessionLog.Severity.INFO, dialogs.text("closed"));
    endSession();
  }

  private void askJoin(String address, String error) {
    Settings settings = settings();
    String typed = dialogs.askJoin(window(), settings, address, error);
    if (typed != null) {
      settings.remember(typed);
      settings.save();
      join(Dialogs.parseAddress(typed), settings.name, settings.password);
    }
  }

  /** True while a modal window is shown: an edit window of SH3D, or any other (ADR 0008). Remembers the first. */
  private boolean modalWindowShown() {
    for (Window window : Window.getWindows()) {
      if (window instanceof Dialog && ((Dialog) window).isModal() && window.isShowing()) {
        modalWindow = (Dialog) window;
        return true;
      }
    }
    return false;
  }

  private void editedUnderWindow(Object object, int author) {
    signal(SessionLog.Severity.INFO, dialogs.text("editedUnderWindow", dialogs.objectName(object), author(author)));
  }

  /**
   * A warning if the window closed with OK, or if it can't be told: SH3D's edit windows are option panes. Their OK
   * writes nothing to an object deleted meanwhile, no more than Cancel, which only the pane's value tells apart.
   */
  private void deletedUnderWindow(Object object, int author) {
    JOptionPane pane = modalWindow == null ? null : find(modalWindow, JOptionPane.class);
    Object value = pane == null ? JOptionPane.OK_OPTION : pane.getValue();
    if (Integer.valueOf(JOptionPane.OK_OPTION).equals(value)) {
      signal(SessionLog.Severity.WARNING,
          dialogs.text("deletedUnderWindow", dialogs.objectName(object), author(author)));
    } else {
      log(SessionLog.Severity.INFO,
          dialogs.text("deletedUnderCancelledWindow", dialogs.objectName(object), author(author)));
    }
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

  private Version version() {
    return new Version(getVersion(), Home.CURRENT_VERSION);
  }

  /** In the new window: receives the full state behind a progress dialog that can cancel. */
  private void arrive(Arrival arrival) {
    guest = arrival.guest;
    JOptionPane pane = new JOptionPane(dialogs.text("joining", arrival.text()), JOptionPane.INFORMATION_MESSAGE,
        JOptionPane.DEFAULT_OPTION, null, new Object[] {dialogs.text("cancel")});
    progress = pane.createDialog(window(), dialogs.text("joinTitle"));
    updateActions();
    pane.addPropertyChangeListener(JOptionPane.VALUE_PROPERTY, event -> {
      if (event.getNewValue() != JOptionPane.UNINITIALIZED_VALUE && progress != null) {
        abandon();
        dialogs.showMessage(arrival.originWindow(), dialogs.text("arrivalCancelled", arrival.text()));
      }
    });
    Guest.Listener listener = new Guest.Listener() {
      @Override
      public void joined(String hostFileName) {
        if (progress != null) {
          progress.dispose();
          progress = null;
          joined = true;
          updateActions();
          startLocalCopy(hostFileName);
          startGuestSession(arrival);
        }
      }

      @Override
      public void closed(Bye reason) {
        guest = null;
        if (joined) {
          joined = false;
          String path = localCopy.path();
          endLocalCopy();
          String cause = dialogs.text("end." + reason);
          log(SessionLog.Severity.WARNING, cause);
          endSession();
          updateActions();
          dialogs.showMessage(window(), dialogs.text("sessionEnded", cause, path));
        } else if (progress != null) {
          abandon();
          dialogs.showMessage(arrival.originWindow(), dialogs.text("arrivalLost", arrival.text()));
        }
      }

      @Override
      public void reconnecting(Bye cause) {
        reconnectCause = cause;
        localCopy.write();
        log(SessionLog.Severity.WARNING, dialogs.text("reconnecting." + cause));
        if (bar != null) {
          bar.reconnecting(System.currentTimeMillis());
        }
      }

      @Override
      public void reconnected() {
        if (bar != null) {
          if (reconnectCause == Bye.DIVERGED) {
            signal(SessionLog.Severity.WARNING, dialogs.text("resynchronized"));
          } else {
            signal(SessionLog.Severity.INFO, dialogs.text("reconnected"));
          }
          updateSession();
        }
      }

      @Override
      public void remoteApplied() {
        modifiedFlag.remoteApplied();
      }

      @Override
      public void arrived(int id, String name) {
        RealtimePlugin.this.arrived(id, name);
      }

      @Override
      public void departed(int id, String name, Bye reason) {
        presence(dialogs.text("departed." + reason, name));
      }

      @Override
      public void contentsRefused(List<RefusedContent> refused) {
        showRefusals(refused);
      }

      @Override
      public void conflictLost(Object object, int author) {
        signal(SessionLog.Severity.WARNING, dialogs.text("conflictLost", dialogs.objectName(object), author(author)));
      }

      @Override
      public void duplicateRefused(Object object) {
        log(SessionLog.Severity.INFO, dialogs.text("duplicateRefused", dialogs.objectName(object)));
      }

      @Override
      public boolean modalWindowShown() {
        return RealtimePlugin.this.modalWindowShown();
      }

      @Override
      public void editedUnderModalWindow(Object object, int author) {
        editedUnderWindow(object, author);
      }

      @Override
      public void deletedUnderModalWindow(Object object, int author) {
        deletedUnderWindow(object, author);
      }
    };
    // Within the progress dialog's loop: what the full state brings may dispose it at once.
    EventQueue.invokeLater(() -> {
      if (progress != null) {
        arrival.guest.start(getHome(), listener);
      }
    });
    progress.setVisible(true);
  }

  /** Names the home after its local copy, which it then writes like a home saved by the user. */
  private void startLocalCopy(String hostFileName) {
    Home home = getHome();
    String name = LocalCopy.reserve(LocalCopy.folder(), hostFileName, dialogs.text("sharedHome"), LocalDateTime.now())
        .getPath();
    home.setName(name);
    // The recorder of Sweet Home 3D's "Save", which a plug-in can't reach.
    localCopy = new LocalCopy(home, new HomeFileRecorder(0, false, getUserPreferences(), false, true, true),
        modifiedFlag::mark);
    localCopy.write();
    List<String> recentHomes = new ArrayList<>(getUserPreferences().getRecentHomes());
    recentHomes.remove(name);
    recentHomes.add(0, name);
    getUserPreferences().setRecentHomes(recentHomes);
  }

  private void startGuestSession(Arrival arrival) {
    String copy = new File(localCopy.path()).getName().replaceFirst("(?i)\\.sh3d$", "");
    startSession(new File(SessionLog.folder(), copy + ".log"), null);
    SessionLog log = bar.window.log;
    SessionBar bar = this.bar;
    log.add(SessionLog.Severity.INFO, dialogs.text("connected", guest.participants().get(Host.ID), arrival.text()));
    warnOfAdditionalLoaders();
    LocalCopy localCopy = this.localCopy;
    // Also after the session: its last write is logged.
    localCopy.onWritten(() -> {
      Throwable failure = localCopy.failure();
      if (failure == null) {
        log.add(SessionLog.Severity.INFO, dialogs.text("copyWritten", localCopy.path()));
      } else {
        log.add(SessionLog.Severity.ERROR,
            dialogs.text("copyFailed", localCopy.path(), String.valueOf(failure.getMessage())));
      }
      bar.localCopy(localCopy.path(), failure);
    });
    bar.localCopy(localCopy.path(), localCopy.failure());
    updateSession();
  }

  /** Shows the session bar, whose session log is appended to {@code logFile}. */
  private void startSession(File logFile, IntConsumer exclude) {
    names.clear();
    lastRefusal = null;
    bar = new SessionBar(dialogs, new SessionWindow(window(), dialogs, new SessionLog(logFile), exclude));
    Container content = ((JRootPane) getHomeController().getView()).getContentPane();
    content.add(bar, BorderLayout.SOUTH);
    content.revalidate();
  }

  private void endSession() {
    if (bar != null) {
      bar.dispose();
      Container content = bar.getParent();
      content.remove(bar);
      content.revalidate();
      content.repaint();
      bar = null;
    }
  }

  /** Received models also go through these loaders, which the content check knows nothing of. */
  private void warnOfAdditionalLoaders() {
    String loaders = System.getProperty("com.eteks.sweethome3d.j3d.additionalLoaderClasses");
    if (loaders != null) {
      log(SessionLog.Severity.WARNING, dialogs.text("additionalLoaders", loaders));
    }
  }

  private SessionLog.Entry log(SessionLog.Severity severity, String text) {
    return bar == null ? null : bar.window.log.add(severity, text);
  }

  /** Logs {@code text} and shows it in the session bar. */
  private void signal(SessionLog.Severity severity, String text) {
    if (bar != null) {
      bar.signal(log(severity, text));
    }
  }

  private void logRefusal(String text) {
    if (!text.equals(lastRefusal)) {
      lastRefusal = text;
      log(SessionLog.Severity.INFO, text);
    }
  }

  /** The name participant {@code id} had, even if departed. */
  private String author(int id) {
    String name = names.get(id);
    return name == null ? dialogs.text("unknownAuthor") : name;
  }

  private void beforeUndo() {
    if (host != null) {
      host.beforeUndo();
    } else if (guest != null && joined) {
      guest.beforeUndo();
    }
  }

  /** Filters what an undo or redo did by last writer, and signals what it kept, if anything. */
  private void undone(ActionType action) {
    UndoOutcome outcome;
    if (host != null) {
      outcome = host.undone();
    } else if (guest != null && joined) {
      outcome = guest.undone();
    } else {
      return;
    }
    if (outcome.effect != UndoOutcome.Effect.COMPLETE) {
      signal(outcome.effect == UndoOutcome.Effect.NONE ? SessionLog.Severity.WARNING : SessionLog.Severity.INFO,
          dialogs.describeUndo(action == ActionType.UNDO ? "undo" : "redo", outcome, names));
    }
  }

  private void arrived(int id, String name) {
    names.put(id, name);
    presence(dialogs.text("arrived", name));
  }

  /** An arrival or a departure of another participant. */
  private void presence(String text) {
    if (bar != null) {
      bar.signal(log(SessionLog.Severity.INFO, text));
      updateSession();
    }
  }

  private void updateSession() {
    Map<Integer, String> participants = host != null ? host.participants() : guest.participants();
    names.putAll(participants);
    if (host != null) {
      bar.role(dialogs.text("hostRole", participants.size()));
      bar.window.participants(participants, Host.ID);
    } else {
      bar.role(dialogs.text("guestRole", participants.get(Host.ID)));
      bar.window.participants(participants, guest.id());
    }
  }

  private void endLocalCopy() {
    if (localCopy != null) {
      localCopy.end();
      localCopy = null;
    }
  }

  /** Closes the window of an arrival that won't complete. */
  private void abandon() {
    progress.dispose();
    progress = null;
    if (guest != null) {
      guest.close();
      guest = null;
    }
    getHomeController().close();
  }

  private void endGuestSession() {
    if (guest != null) {
      guest.close();
      guest = null;
    }
    joined = false;
    log(SessionLog.Severity.INFO, dialogs.text("left"));
    endLocalCopy();
    endSession();
    updateActions();
  }

  private void updateActions() {
    boolean guestWindow = progress != null || joined;
    openOrClose.putPropertyValue(PluginAction.Property.NAME,
        dialogs.text(host == null ? "openToNetwork" : "closeToNetwork"));
    openOrClose.setEnabled(!guestWindow);
    join.putPropertyValue(PluginAction.Property.NAME, dialogs.text("join"));
    join.setEnabled(true);
    leave.putPropertyValue(PluginAction.Property.NAME, dialogs.text("leave"));
    leave.setEnabled(joined);
  }

  private Settings settings() {
    UserPreferences preferences = getUserPreferences();
    File file = null;
    if (preferences instanceof FileUserPreferences) {
      try {
        file = new File(((FileUserPreferences) preferences).getApplicationFolder(), "sh3drealtime.properties");
      } catch (IOException e) {
        // No application folder: nothing is remembered.
      }
    }
    return Settings.load(file);
  }

  private Window window() {
    return SwingUtilities.getWindowAncestor((JComponent) getHomeController().getView());
  }

  private PluginAction action(Runnable execute) {
    PluginAction action = new PluginAction() {
      @Override
      public void execute() {
        execute.run();
      }
    };
    action.putPropertyValue(PluginAction.Property.MENU, dialogs.text("menu"));
    return action;
  }

  /** A guest welcomed by the host, handed from the window that asked to join to the new window. */
  private static final class Arrival {
    final InetSocketAddress address;
    final RealtimePlugin origin;
    final Guest guest;

    Arrival(InetSocketAddress address, RealtimePlugin origin, Guest guest) {
      this.address = address;
      this.origin = origin;
      this.guest = guest;
    }

    Window originWindow() {
      return origin.destroyed ? null : origin.window();
    }

    String text() {
      return text(address);
    }

    static String text(InetSocketAddress address) {
      return address.getHostString() + ":" + address.getPort();
    }
  }

}
