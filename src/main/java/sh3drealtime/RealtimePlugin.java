package sh3drealtime;

import com.eteks.sweethome3d.io.FileUserPreferences;
import com.eteks.sweethome3d.model.UserPreferences;
import com.eteks.sweethome3d.plugin.Plugin;
import com.eteks.sweethome3d.plugin.PluginAction;
import com.eteks.sweethome3d.viewcontroller.HomeView.ActionType;
import java.awt.EventQueue;
import java.awt.Window;
import java.beans.PropertyChangeListener;
import java.io.File;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.concurrent.Executor;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import sh3drealtime.session.Guest;
import sh3drealtime.session.Host;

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
  /** Shown from the creation of a guest window until its arrival is applied or abandoned. */
  private JDialog progress;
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
    leave = action(this::endGuestSession);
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
        public void after(ActionType action) {
          modifiedFlag.after(action);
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
    if (host != null) {
      host.close();
      host = null;
    }
    if (progress != null) {
      progress.dispose();
      progress = null;
    }
    if (guest != null) {
      guest.close();
      guest = null;
    }
  }

  /** Opens this window's home to the network and returns the port opened, {@code port} unless 0. */
  int openToNetwork(int port) throws IOException {
    host = Host.open(getHome(), getUserPreferences(), EDT, null, port, modifiedFlag::remoteApplied);
    updateActions();
    return host.port();
  }

  /** Joins the shared home at {@code address} in a new window. */
  void join(InetSocketAddress address, String name) {
    pendingArrival = new Arrival(address, name, this);
    boolean handedOver;
    try {
      getHomeController().newHome();
    } finally {
      handedOver = pendingArrival == null;
      pendingArrival = null;
    }
    if (!handedOver) {
      throw new IllegalStateException("No plug-in initialized for the new window");
    }
  }

  private void askOpen() {
    Settings settings = settings();
    String error = null;
    while (dialogs.askOpen(window(), settings, error)) {
      try {
        openToNetwork(settings.port);
      } catch (IOException e) {
        error = dialogs.text("portUnavailable", String.valueOf(settings.port), e.getLocalizedMessage());
        continue;
      }
      settings.save();
      dialogs.showAddresses(window(), host.port());
      return;
    }
  }

  private void closeToNetwork() {
    host.close();
    host = null;
    updateActions();
  }

  private void askJoin(String address, String error) {
    Settings settings = settings();
    String typed = dialogs.askJoin(window(), settings, address, error);
    if (typed != null) {
      settings.remember(typed);
      settings.save();
      join(Dialogs.parseAddress(typed), settings.name);
    }
  }

  /** In the new window: connects, then waits for the full state behind a progress dialog that can cancel. */
  private void arrive(Arrival arrival) {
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
      public void joined() {
        if (progress != null) {
          progress.dispose();
          progress = null;
          joined = true;
          updateActions();
        }
      }

      @Override
      public void closed() {
        guest = null;
        if (joined) {
          joined = false;
          updateActions();
          dialogs.showMessage(window(), dialogs.text("sessionLost"));
        } else if (progress != null) {
          abandon();
          dialogs.showMessage(arrival.originWindow(), dialogs.text("arrivalLost", arrival.text()));
        }
      }

      @Override
      public void remoteApplied() {
        modifiedFlag.remoteApplied();
      }
    };
    Thread connect = new Thread(() -> {
      try {
        Guest connected = Guest.join(getHome(), getUserPreferences(), EDT,
            InetAddress.getByName(arrival.address.getHostString()), arrival.address.getPort(), arrival.name, listener);
        EDT.execute(() -> {
          if (progress == null && !joined) {
            connected.close();
          } else {
            guest = connected;
          }
        });
      } catch (IOException e) {
        EDT.execute(() -> {
          if (progress != null) {
            abandon();
            String message = dialogs.text("unreachable", arrival.text(), e.getLocalizedMessage());
            if (arrival.origin.destroyed) {
              dialogs.showMessage(null, message);
            } else {
              arrival.origin.askJoin(arrival.text(), message);
            }
          }
        });
      }
    }, "sh3drealtime-connect");
    connect.setDaemon(true);
    connect.start();
    progress.setVisible(true);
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

  private static final class Arrival {
    final InetSocketAddress address;
    final String name;
    final RealtimePlugin origin;

    Arrival(InetSocketAddress address, String name, RealtimePlugin origin) {
      this.address = address;
      this.name = name;
      this.origin = origin;
    }

    Window originWindow() {
      return origin.destroyed ? null : origin.window();
    }

    String text() {
      return address.getHostString() + ":" + address.getPort();
    }
  }
}
