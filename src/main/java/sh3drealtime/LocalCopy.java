package sh3drealtime;

import com.eteks.sweethome3d.model.Home;
import com.eteks.sweethome3d.model.HomeRecorder;
import java.awt.EventQueue;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import javax.swing.Timer;
import javax.swing.filechooser.FileSystemView;

/**
 * A guest's own copy of the shared home: the file its window is named after, written every 5 minutes while
 * modified, and on demand. Writes go to a temporary file of the same folder, renamed over the copy, so that a copy
 * is never left half written. On the EDT.
 */
final class LocalCopy {
  private static final int PERIOD_MS = 5 * 60_000;
  private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH'h'mm");

  private final Home home;
  private final HomeRecorder recorder;
  private final Runnable mark;
  private final ExecutorService writer = Executors.newSingleThreadExecutor(task -> {
    Thread thread = new Thread(task, "sh3drealtime-local-copy");
    thread.setDaemon(true);
    return thread;
  });
  private final Timer timer = new Timer(PERIOD_MS, event -> tick());
  private Throwable failure;
  private Runnable written = () -> {};

  /** Starts writing {@code home} under its name every 5 minutes; {@code mark} keeps it modified after a failure. */
  LocalCopy(Home home, HomeRecorder recorder, Runnable mark) {
    this.home = home;
    this.recorder = recorder;
    this.mark = mark;
    timer.start();
  }

  /** {@code Documents/Sweet Home 3D Realtime}. */
  static File folder() {
    File documents;
    if (System.getProperty("os.name").startsWith("Windows")) {
      documents = FileSystemView.getFileSystemView().getDefaultDirectory();
    } else {
      File home = new File(System.getProperty("user.home"));
      documents = new File(home, "Documents");
      if (!documents.isDirectory()) {
        documents = home;
      }
    }
    return new File(documents, "Sweet Home 3D Realtime");
  }

  /**
   * Creates an empty, new file in {@code folder}, named after {@code hostFileName} (received from the network) or
   * {@code fallback}, and {@code time}. If {@code folder} can't hold it, returns the name it would have had: writing
   * there will fail and say why.
   */
  static File reserve(File folder, String hostFileName, String fallback, LocalDateTime time) {
    String name = hostFileName.substring(Math.max(hostFileName.lastIndexOf('/'), hostFileName.lastIndexOf('\\')) + 1)
        .replaceAll("[\\p{Cntrl}<>:\"|?*]", "_")
        .replaceAll("^[. ]+|[. ]+$", "");
    if (name.length() > 100) {
      name = name.substring(0, 100);
    }
    String base = (name.isEmpty() ? fallback : name) + " " + TIME.format(time);
    try {
      Files.createDirectories(folder.toPath());
      for (int i = 1; ; i++) {
        File file = new File(folder, base + (i == 1 ? "" : " (" + i + ")") + ".sh3d");
        if (file.createNewFile()) {
          return file;
        }
      }
    } catch (IOException e) {
      return new File(folder, base + ".sh3d");
    }
  }

  /** The copy, unless an "Save as" moved it. */
  String path() {
    return home.getName();
  }

  /** Why the last write failed, or null if it succeeded. */
  Throwable failure() {
    return failure;
  }

  /** {@code written} runs on the EDT after each write, successful or not. */
  void onWritten(Runnable written) {
    this.written = written;
  }

  void write() {
    File target = new File(home.getName());
    Home clone = home.clone();
    home.setModified(false);
    writer.execute(() -> {
      Throwable result = write(clone, target);
      EventQueue.invokeLater(() -> written(result));
    });
  }

  /** Off the EDT; returns why it failed, an out of memory error included, or null. */
  private Throwable write(Home clone, File target) {
    File temp = null;
    try {
      temp = File.createTempFile("sh3drealtime-", ".tmp", target.getParentFile());
      recorder.writeHome(clone, temp.getPath());
      Files.move(temp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
      return null;
    } catch (Throwable e) {
      if (temp != null) {
        temp.delete();
      }
      return e;
    }
  }

  /** Writes now, then stops: the window becomes an ordinary home. */
  void end() {
    timer.stop();
    write();
    writer.shutdown();
  }

  /** {@link #end}, returning once written. */
  void endAndWait() {
    end();
    try {
      writer.awaitTermination(Long.MAX_VALUE, TimeUnit.MILLISECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  void tick() {
    if (home.isModified()) {
      write();
    }
  }

  private void written(Throwable result) {
    failure = result;
    if (result != null) {
      mark.run();
    }
    written.run();
  }
}
