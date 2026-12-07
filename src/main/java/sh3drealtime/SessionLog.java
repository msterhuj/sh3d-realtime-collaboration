package sh3drealtime;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.swing.AbstractListModel;

/**
 * The session log of a window: one timestamped line per session event, the last {@value #CAPACITY} in memory, every
 * line appended to a file that is never deleted. On the EDT.
 */
final class SessionLog extends AbstractListModel<SessionLog.Entry> {
  static final int CAPACITY = 1000;
  private static final Logger LOGGER = Logger.getLogger(SessionLog.class.getName());
  private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

  enum Severity {
    INFO,
    WARNING,
    ERROR
  }

  static final class Entry {
    final LocalDateTime time;
    final Severity severity;
    final String text;

    Entry(LocalDateTime time, Severity severity, String text) {
      this.time = time;
      this.severity = severity;
      this.text = text;
    }

    @Override
    public String toString() {
      return TIME.format(time) + " " + severity + " " + text;
    }
  }

  private final File file;
  private final List<Entry> entries = new ArrayList<>();
  private boolean fileFailed;

  SessionLog(File file) {
    this.file = file;
  }

  /** {@code Documents/Sweet Home 3D Realtime/Journaux}. */
  static File folder() {
    return new File(LocalCopy.folder(), "Journaux");
  }

  File file() {
    return file;
  }

  Entry add(Severity severity, String text) {
    Entry entry = new Entry(LocalDateTime.now(), severity, text);
    if (entries.size() == CAPACITY) {
      entries.remove(0);
      fireIntervalRemoved(this, 0, 0);
    }
    entries.add(entry);
    fireIntervalAdded(this, entries.size() - 1, entries.size() - 1);
    append(entry);
    return entry;
  }

  /** The lines in memory, as in the file. */
  String text() {
    StringBuilder text = new StringBuilder();
    for (Entry entry : entries) {
      text.append(text.length() == 0 ? "" : "\n").append(entry);
    }
    return text.toString();
  }

  int indexOf(Entry entry) {
    return entries.indexOf(entry);
  }

  @Override
  public int getSize() {
    return entries.size();
  }

  @Override
  public Entry getElementAt(int index) {
    return entries.get(index);
  }

  // ponytail: written on the EDT, one open per line; session events are rare.
  private void append(Entry entry) {
    if (fileFailed) {
      return;
    }
    try {
      Files.createDirectories(file.getParentFile().toPath());
      Files.write(file.toPath(), (entry + System.lineSeparator()).getBytes(StandardCharsets.UTF_8),
          StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    } catch (IOException e) {
      fileFailed = true;
      LOGGER.log(Level.WARNING, "Can't write the session log " + file, e);
    }
  }
}
