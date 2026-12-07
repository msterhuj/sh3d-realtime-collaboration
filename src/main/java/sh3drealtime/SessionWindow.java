package sh3drealtime;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.datatransfer.StringSelection;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.IntConsumer;
import javax.swing.BorderFactory;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.ListSelectionModel;
import javax.swing.event.ListDataEvent;
import javax.swing.event.ListDataListener;
import sh3drealtime.session.Host;

/** The non-modal "Session" window of a window in session: its participants, then its session log. On the EDT. */
final class SessionWindow extends JDialog {
  static final Color WARNING = new Color(0xB36B00);
  static final Color ERROR = new Color(0xC00000);

  final SessionLog log;
  private final Dialogs dialogs;
  final JList<String> participants = new JList<>(new DefaultListModel<>());
  final JButton exclude;
  private final JList<SessionLog.Entry> lines;
  private final List<Integer> ids = new ArrayList<>();

  /** {@code exclude} excludes a guest by participant id, after confirmation; null in a guest window. */
  SessionWindow(Window owner, Dialogs dialogs, SessionLog log, IntConsumer exclude) {
    super(owner, dialogs.text("menu"), ModalityType.MODELESS);
    this.log = log;
    this.dialogs = dialogs;
    setDefaultCloseOperation(HIDE_ON_CLOSE);

    participants.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
    participants.setVisibleRowCount(5);
    this.exclude = new JButton(dialogs.text("exclude"));
    this.exclude.setVisible(exclude != null);
    this.exclude.setEnabled(false);
    participants.addListSelectionListener(event -> this.exclude.setEnabled(selectedGuest() != Host.ID));
    this.exclude.addActionListener(event -> {
      int id = selectedGuest();
      String name = participants.getSelectedValue();
      if (id != Host.ID && dialogs.confirm(this, dialogs.text("excludeConfirm", name))) {
        exclude.accept(id);
      }
    });
    JPanel top = new JPanel(new BorderLayout());
    top.setBorder(BorderFactory.createTitledBorder(dialogs.text("participants")));
    top.add(new JScrollPane(participants), BorderLayout.CENTER);
    top.add(row(this.exclude), BorderLayout.SOUTH);

    lines = new JList<>(log);
    lines.setVisibleRowCount(14);
    lines.setCellRenderer(new DefaultListCellRenderer() {
      @Override
      public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean selected,
          boolean focused) {
        super.getListCellRendererComponent(list, value, index, selected, focused);
        SessionLog.Entry entry = (SessionLog.Entry) value;
        if (!selected && entry.severity != SessionLog.Severity.INFO) {
          setForeground(entry.severity == SessionLog.Severity.WARNING ? SessionWindow.WARNING : SessionWindow.ERROR);
        }
        return this;
      }
    });
    log.addListDataListener(new ListDataListener() {
      @Override
      public void intervalAdded(ListDataEvent event) {
        lines.ensureIndexIsVisible(event.getIndex1());
      }

      @Override
      public void intervalRemoved(ListDataEvent event) {}

      @Override
      public void contentsChanged(ListDataEvent event) {}
    });
    JButton copy = new JButton(dialogs.text("copy"));
    copy.addActionListener(event ->
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(log.text()), null));
    JButton openFolder = new JButton(dialogs.text("openFolder"));
    openFolder.addActionListener(event -> dialogs.openFolder(log.file().getParentFile(), log));
    JPanel bottom = new JPanel(new BorderLayout());
    bottom.setBorder(BorderFactory.createTitledBorder(dialogs.text("sessionLog")));
    bottom.add(new JScrollPane(lines), BorderLayout.CENTER);
    bottom.add(row(copy, openFolder), BorderLayout.SOUTH);

    getContentPane().add(top, BorderLayout.NORTH);
    getContentPane().add(bottom, BorderLayout.CENTER);
    pack();
    setLocationRelativeTo(owner);
  }

  /** Shows {@code participants} by id, {@code you} being this window's. */
  void participants(Map<Integer, String> participants, int you) {
    DefaultListModel<String> model = (DefaultListModel<String>) this.participants.getModel();
    model.clear();
    ids.clear();
    for (Map.Entry<Integer, String> participant : participants.entrySet()) {
      int id = participant.getKey();
      String name = participant.getValue();
      ids.add(id);
      model.addElement(id == Host.ID && id == you ? dialogs.text("participantHostYou", name)
          : id == Host.ID ? dialogs.text("participantHost", name)
          : id == you ? dialogs.text("participantYou", name)
          : name);
    }
  }

  List<String> participantLabels() {
    List<String> labels = new ArrayList<>();
    for (int i = 0; i < participants.getModel().getSize(); i++) {
      labels.add(participants.getModel().getElementAt(i));
    }
    return labels;
  }

  /** Shows this window, on {@code entry} if not null. */
  void show(SessionLog.Entry entry) {
    setVisible(true);
    toFront();
    int index = entry == null ? -1 : log.indexOf(entry);
    if (index >= 0) {
      lines.setSelectedIndex(index);
      lines.ensureIndexIsVisible(index);
    }
  }

  private int selectedGuest() {
    int index = participants.getSelectedIndex();
    return index < 0 ? Host.ID : ids.get(index);
  }

  private static JPanel row(Component... components) {
    JPanel row = new JPanel(new FlowLayout(FlowLayout.TRAILING));
    for (Component component : components) {
      row.add(component);
    }
    return row;
  }
}
