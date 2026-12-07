package sh3drealtime;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.swing.BorderFactory;
import javax.swing.Icon;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.Timer;
import javax.swing.UIManager;
import javax.swing.event.ListDataEvent;
import javax.swing.event.ListDataListener;

/**
 * The session bar at the bottom of a window in session: role and state, the guest's local copy, the last signal, and
 * the "Session" button with the count of warnings and errors logged since its window was last shown. On the EDT.
 */
final class SessionBar extends JPanel {
  private static final int INFO_MS = 10_000;

  final JLabel role = new JLabel();
  final JLabel localCopy = new JLabel();
  final JLabel signal = new JLabel();
  final JButton button = new JButton();
  final SessionWindow window;
  private final Dialogs dialogs;
  private final Color normal = localCopy.getForeground();
  private final Timer clock = new Timer(1_000, event -> showElapsed());
  final Timer infoTimer = new Timer(INFO_MS, event -> signal(null));
  private long reconnectingSince;
  private SessionLog.Entry signalled;
  private int unread;

  SessionBar(Dialogs dialogs, SessionWindow window) {
    super(new BorderLayout(12, 0));
    this.dialogs = dialogs;
    this.window = window;
    setBorder(BorderFactory.createEmptyBorder(2, 6, 2, 6));
    infoTimer.setRepeats(false);
    JPanel center = new JPanel(new BorderLayout(12, 0));
    center.add(localCopy, BorderLayout.CENTER);
    center.add(signal, BorderLayout.EAST);
    add(role, BorderLayout.WEST);
    add(center, BorderLayout.CENTER);
    add(button, BorderLayout.EAST);
    updateButton();

    localCopy.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    localCopy.addMouseListener(clicked(() -> {
      if (!localCopy.getText().isEmpty()) {
        dialogs.openFolder(new File(localCopy.getText()).getParentFile(), window.log);
      }
    }));
    signal.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    signal.addMouseListener(clicked(() -> window.show(signalled)));
    button.addActionListener(event -> window.show(null));
    window.addComponentListener(new ComponentAdapter() {
      @Override
      public void componentShown(ComponentEvent event) {
        unread = 0;
        updateButton();
        if (signalled != null && signalled.severity != SessionLog.Severity.INFO) {
          signal(null);
        }
      }
    });
    window.log.addListDataListener(new ListDataListener() {
      @Override
      public void intervalAdded(ListDataEvent event) {
        if (!window.isShowing() && window.log.getElementAt(event.getIndex1()).severity != SessionLog.Severity.INFO) {
          unread++;
          updateButton();
        }
      }

      @Override
      public void intervalRemoved(ListDataEvent event) {}

      @Override
      public void contentsChanged(ListDataEvent event) {}
    });
  }

  void role(String text) {
    clock.stop();
    role.setText(text);
  }

  /** Shows "Reconnecting…" with the time elapsed since {@code sinceMillis}, until {@link #role} is called. */
  void reconnecting(long sinceMillis) {
    reconnectingSince = sinceMillis;
    showElapsed();
    clock.start();
  }

  /** The guest's local copy at {@code path}, in red if its last write failed. */
  void localCopy(String path, Throwable failure) {
    localCopy.setText(path);
    localCopy.setForeground(failure == null ? normal : SessionWindow.ERROR);
    localCopy.setToolTipText(failure == null ? dialogs.text("openFolder")
        : dialogs.text("copyFailed", path, String.valueOf(failure.getMessage())));
  }

  /**
   * Shows {@code entry}, or clears the signal if null: an info clears after 10 s, a warning or an error stays until
   * the next signal or until the "Session" window is shown. A click shows the window on its log line.
   */
  void signal(SessionLog.Entry entry) {
    infoTimer.stop();
    signalled = entry;
    signal.setText(entry == null ? "" : entry.text);
    signal.setIcon(entry == null ? null : icon(entry.severity));
    signal.setForeground(entry == null || entry.severity == SessionLog.Severity.INFO ? normal
        : entry.severity == SessionLog.Severity.WARNING ? SessionWindow.WARNING : SessionWindow.ERROR);
    if (entry != null && entry.severity == SessionLog.Severity.INFO) {
      infoTimer.start();
    }
  }

  void dispose() {
    clock.stop();
    infoTimer.stop();
    window.dispose();
  }

  /** The option pane's icon of {@code severity}, at the height of the text. */
  private Icon icon(SessionLog.Severity severity) {
    Icon icon = UIManager.getIcon(severity == SessionLog.Severity.INFO ? "OptionPane.informationIcon"
        : severity == SessionLog.Severity.WARNING ? "OptionPane.warningIcon" : "OptionPane.errorIcon");
    if (icon == null) {
      return null;
    }
    BufferedImage image = new BufferedImage(icon.getIconWidth(), icon.getIconHeight(), BufferedImage.TYPE_INT_ARGB);
    Graphics2D graphics = image.createGraphics();
    icon.paintIcon(null, graphics, 0, 0);
    graphics.dispose();
    int size = signal.getFontMetrics(signal.getFont()).getHeight();
    return new ImageIcon(image.getScaledInstance(size, size, Image.SCALE_SMOOTH));
  }

  private void showElapsed() {
    long seconds = Math.max(0, (System.currentTimeMillis() - reconnectingSince) / 1_000);
    role.setText(dialogs.text("reconnecting", String.format("%d:%02d", seconds / 60, seconds % 60)));
  }

  private void updateButton() {
    button.setText(unread == 0 ? dialogs.text("menu") : dialogs.text("sessionUnread", String.valueOf(unread)));
  }

  private static MouseAdapter clicked(Runnable action) {
    return new MouseAdapter() {
      @Override
      public void mouseClicked(MouseEvent event) {
        action.run();
      }
    };
  }
}
