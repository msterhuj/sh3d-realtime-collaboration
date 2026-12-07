package sh3drealtime;

import com.eteks.sweethome3d.model.Elevatable;
import com.eteks.sweethome3d.model.Home;
import com.eteks.sweethome3d.model.HomeEnvironment;
import com.eteks.sweethome3d.model.HomePieceOfFurniture;
import com.eteks.sweethome3d.model.UserPreferences;
import java.awt.Component;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.io.File;
import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.net.URI;
import java.net.URISyntaxException;
import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.ResourceBundle;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SpinnerNumberModel;
import sh3drealtime.content.ContentCheck;
import sh3drealtime.session.RefusedContent;
import sh3drealtime.session.Version;
import sh3drealtime.sync.UndoOutcome;

/** The session dialogs, in the language of Sweet Home 3D: French, else English. */
final class Dialogs {
  private static final Logger LOGGER = Logger.getLogger(Dialogs.class.getName());
  static final String RELEASES = "https://github.com/msterhuj/sh3d-realtime-collaboration/releases";

  private final UserPreferences preferences;

  Dialogs(UserPreferences preferences) {
    this.preferences = preferences;
  }

  /** The text of {@code key}, a {@link MessageFormat} pattern. Follows language changes. */
  String text(String key, Object... arguments) {
    Locale locale = new Locale(preferences.getLanguage().split("_")[0]);
    ResourceBundle bundle = ResourceBundle.getBundle(Dialogs.class.getPackage().getName() + ".Messages", locale,
        Dialogs.class.getClassLoader(), ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES));
    return MessageFormat.format(bundle.getString(key), arguments);
  }

  /** Edits the name, port and password of {@code settings}; false if cancelled. */
  boolean askOpen(Component parent, Settings settings, String error) {
    JTextField name = new JTextField(settings.name, 20);
    JSpinner port = new JSpinner(new SpinnerNumberModel(settings.port, 1, 65535, 1));
    port.setEditor(new JSpinner.NumberEditor(port, "#"));
    JPasswordField password = new JPasswordField(settings.password, 20);
    if (!ask(parent, text("openTitle"), error, text("name"), name, text("port"), port, text("password"), password)) {
      return false;
    }
    settings.name = name.getText().trim();
    settings.port = (Integer) port.getValue();
    settings.password = new String(password.getPassword());
    return true;
  }

  /**
   * Edits the name and password of {@code settings} and returns the typed address, prefilled with {@code address};
   * null if cancelled.
   */
  String askJoin(Component parent, Settings settings, String address, String error) {
    JTextField name = new JTextField(settings.name, 20);
    JComboBox<String> addresses = new JComboBox<>(settings.addresses.toArray(new String[0]));
    addresses.setEditable(true);
    addresses.setSelectedItem(address != null ? address : settings.addresses.isEmpty() ? "" : settings.addresses.get(0));
    JPasswordField password = new JPasswordField(settings.password, 20);
    while (ask(parent, text("joinTitle"), error, text("name"), name, text("address"), addresses, text("password"),
        password)) {
      String typed = String.valueOf(addresses.getEditor().getItem()).trim();
      try {
        parseAddress(typed);
        settings.name = name.getText().trim();
        settings.password = new String(password.getPassword());
        return typed;
      } catch (IllegalArgumentException e) {
        error = text("invalidAddress", typed);
      }
    }
    return null;
  }

  /** The addresses to give guests, with the firewall warning. */
  void showAddresses(Component parent, int port) {
    JPanel panel = new JPanel(new GridBagLayout());
    List<Inet4Address> addresses = networkAddresses();
    int row = 0;
    panel.add(wrapped(text(addresses.isEmpty() ? "noAddress" : "addressesIntro")), cell(0, row++, 3));
    for (Inet4Address address : addresses) {
      String shared = address.getHostAddress() + ":" + port;
      JTextField field = new JTextField(shared);
      field.setEditable(false);
      panel.add(field, cell(0, row, 1));
      panel.add(new JLabel(isTailscale(address) ? text("tailscale") : ""), cell(1, row, 1));
      JButton copy = new JButton(text("copy"));
      copy.addActionListener(e -> Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(shared), null));
      panel.add(copy, cell(2, row++, 1));
    }
    panel.add(wrapped(text("firewall")), cell(0, row, 3));
    JOptionPane.showMessageDialog(parent, panel, text("addressesTitle"), JOptionPane.INFORMATION_MESSAGE);
  }

  void showMessage(Component parent, String message) {
    JOptionPane.showMessageDialog(parent, message, text("menu"), JOptionPane.WARNING_MESSAGE);
  }

  boolean confirm(Component parent, String message) {
    return JOptionPane.showConfirmDialog(parent, message, text("menu"), JOptionPane.YES_NO_OPTION,
        JOptionPane.WARNING_MESSAGE) == JOptionPane.YES_OPTION;
  }

  /** Opens {@code folder} in the file manager; a failure goes to {@code log}. */
  void openFolder(File folder, SessionLog log) {
    try {
      Desktop.getDesktop().open(folder);
    } catch (IOException | RuntimeException e) {
      log.add(SessionLog.Severity.WARNING, text("folderNotOpened", folder.getPath(), String.valueOf(e.getMessage())));
    }
  }

  /** Both versions and where to get the plug-in, as text that can be selected and copied. */
  void showVersionMismatch(Component parent, Version ours, Version host) {
    JTextArea message = wrapped(text("versionMismatch", ours.plugin, String.valueOf(ours.fileFormat), host.plugin,
        String.valueOf(host.fileFormat), RELEASES));
    JOptionPane.showMessageDialog(parent, message, text("menu"), JOptionPane.WARNING_MESSAGE);
  }

  /** Own additions taken back because their content was refused, in one dialog. */
  void showRefusals(Component parent, List<RefusedContent> refused) {
    StringBuilder message = new StringBuilder();
    boolean budget = false;
    for (RefusedContent refusal : refused) {
      message.append(describeRefusal(refusal)).append('\n');
      budget |= refusal.refusal.reason == ContentCheck.Reason.BUDGET;
    }
    if (budget) {
      message.append('\n').append(text("budgetHelp"));
    }
    JOptionPane.showMessageDialog(parent, wrapped(message.toString().trim()), text("contentRefusedTitle"),
        JOptionPane.WARNING_MESSAGE);
  }

  /** Why a home can't open to the network: a table of the objects whose content is refused, which can be copied. */
  void showOpeningRefused(Component parent, List<RefusedContent> refused) {
    String[] columns = {text("columnObject"), text("columnLevel"), text("columnReason"), text("columnValues")};
    String[][] rows = new String[refused.size()][];
    StringBuilder copied = new StringBuilder(String.join("\t", columns)).append('\n');
    for (int i = 0; i < rows.length; i++) {
      RefusedContent refusal = refused.get(i);
      com.eteks.sweethome3d.model.Level level =
          refusal.object instanceof Elevatable ? ((Elevatable) refusal.object).getLevel() : null;
      rows[i] = new String[] {objectName(refusal.object), level == null ? "" : level.getName(),
          text("reason." + refusal.refusal.reason), describe(refusal.refusal)};
      copied.append(String.join("\t", rows[i])).append('\n');
    }
    JTable table = new JTable(rows, columns);
    table.setDefaultEditor(Object.class, null);
    JScrollPane scroll = new JScrollPane(table);
    scroll.setPreferredSize(new Dimension(640, 160));
    JButton copy = new JButton(text("copy"));
    copy.addActionListener(e -> Toolkit.getDefaultToolkit().getSystemClipboard()
        .setContents(new StringSelection(copied.toString()), null));
    JPanel panel = new JPanel(new GridBagLayout());
    panel.add(wrapped(text("openingRefused")), cell(0, 0, 1));
    panel.add(scroll, cell(0, 1, 1));
    panel.add(copy, new GridBagConstraints(0, 2, 1, 1, 0, 0, GridBagConstraints.LINE_START,
        GridBagConstraints.NONE, new Insets(2, 2, 2, 2), 0, 0));
    JOptionPane.showMessageDialog(parent, panel, text("openTitle"), JOptionPane.WARNING_MESSAGE);
  }

  /** An object taken back, and why. */
  String describeRefusal(RefusedContent refusal) {
    return text("contentRefused", objectName(refusal.object), describe(refusal.refusal));
  }

  /** The reason of a refusal, translated, with the entry, measured value and limit it carries. */
  String describe(ContentCheck.Refusal refusal) {
    String key = "refusal." + refusal.reason;
    double mebibytes = 1 << 20;
    Object measured = refusal.measured;
    Object limit = refusal.limit;
    if (refusal.reason == ContentCheck.Reason.SIZE
        || refusal.reason == ContentCheck.Reason.BUDGET && refusal.limit != ContentCheck.MAX_SHARED_CONTENTS) {
      measured = refusal.measured / mebibytes;
      limit = refusal.limit / mebibytes;
    } else if (refusal.reason == ContentCheck.Reason.BUDGET) {
      key += ".contents";
    } else if (refusal.reason == ContentCheck.Reason.NAME && refusal.measured < 0) {
      key += ".duplicate";
    }
    return text(key, refusal.entry, measured, limit, refusal.reference);
  }

  /**
   * The outcome of a partial or ineffective undo or redo, {@code action} "undo" or "redo", naming what others wrote
   * with the names of {@code participants}.
   */
  String describeUndo(String action, UndoOutcome outcome, Map<Integer, String> participants) {
    List<String> kept = new ArrayList<>();
    for (Map.Entry<Object, Integer> object : outcome.keptByOthers.entrySet()) {
      String author = participants.get(object.getValue());
      kept.add(text("keptBy", objectName(object.getKey()), author == null ? text("unknownAuthor") : author));
    }
    if (kept.isEmpty()) {
      kept.add(text("keptBy", text("unknownObject"), text("unknownAuthor")));
    }
    return text(action + "." + outcome.effect, String.join(", ", kept));
  }

  String objectName(Object object) {
    if (object == null) {
      return text("unknownObject");
    }
    if (object instanceof Home || object instanceof HomeEnvironment) {
      return text("theHome");
    }
    String name = object instanceof HomePieceOfFurniture ? ((HomePieceOfFurniture) object).getName()
        : object instanceof com.eteks.sweethome3d.model.Level
            ? ((com.eteks.sweethome3d.model.Level) object).getName() : null;
    return name == null || name.isEmpty() ? object.getClass().getSimpleName() : name;
  }

  private boolean ask(Component parent, String title, String error, Object... labelsAndFields) {
    JPanel panel = new JPanel(new GridBagLayout());
    int row = 0;
    if (error != null) {
      panel.add(wrapped(error), cell(0, row++, 2));
    }
    for (int i = 0; i < labelsAndFields.length; i += 2, row++) {
      panel.add(new JLabel((String) labelsAndFields[i]), cell(0, row, 1));
      panel.add((JComponent) labelsAndFields[i + 1], cell(1, row, 1));
    }
    return JOptionPane.showConfirmDialog(parent, panel, title, JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE)
        == JOptionPane.OK_OPTION;
  }

  private static JTextArea wrapped(String text) {
    JTextArea area = new JTextArea(text, 0, 36);
    area.setEditable(false);
    area.setOpaque(false);
    area.setLineWrap(true);
    area.setWrapStyleWord(true);
    return area;
  }

  private static GridBagConstraints cell(int x, int y, int width) {
    return new GridBagConstraints(x, y, width, 1, x == 0 ? 1 : 0, 0, GridBagConstraints.LINE_START,
        GridBagConstraints.HORIZONTAL, new Insets(2, 2, 2, 2), 0, 0);
  }

  /** {@code host[:port]}, port {@value Settings#DEFAULT_PORT} if absent. */
  static InetSocketAddress parseAddress(String text) {
    try {
      URI uri = new URI("tcp://" + text.trim());
      if (uri.getHost() == null || !uri.getPath().isEmpty() || uri.getUserInfo() != null || uri.getQuery() != null
          || uri.getFragment() != null) {
        throw new IllegalArgumentException(text);
      }
      return InetSocketAddress.createUnresolved(uri.getHost(), uri.getPort() == -1 ? Settings.DEFAULT_PORT : uri.getPort());
    } catch (URISyntaxException e) {
      throw new IllegalArgumentException(text, e);
    }
  }

  /** In 100.64.0.0/10, the range Tailscale gives its nodes. */
  static boolean isTailscale(InetAddress address) {
    byte[] bytes = address.getAddress();
    return bytes.length == 4 && (bytes[0] & 0xFF) == 100 && (bytes[1] & 0xC0) == 64;
  }

  /** IPv4 addresses of this computer reachable from others: not loopback, not link-local. */
  private static List<Inet4Address> networkAddresses() {
    List<Inet4Address> addresses = new ArrayList<>();
    try {
      Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
      for (NetworkInterface networkInterface : interfaces == null
          ? Collections.<NetworkInterface>emptyList() : Collections.list(interfaces)) {
        if (networkInterface.isUp() && !networkInterface.isLoopback()) {
          for (InetAddress address : Collections.list(networkInterface.getInetAddresses())) {
            if (address instanceof Inet4Address && !address.isLinkLocalAddress()) {
              addresses.add((Inet4Address) address);
            }
          }
        }
      }
    } catch (SocketException e) {
      LOGGER.log(Level.WARNING, "Can't list network addresses", e);
    }
    return addresses;
  }
}
