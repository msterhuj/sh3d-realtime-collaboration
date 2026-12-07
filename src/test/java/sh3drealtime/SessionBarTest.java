package sh3drealtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import com.eteks.sweethome3d.io.DefaultUserPreferences;
import com.eteks.sweethome3d.model.UserPreferences;
import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.event.MouseEvent;
import java.io.File;
import java.nio.file.Files;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.Icon;
import javax.swing.JList;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The signals of the session bar; needs a display. */
class SessionBarTest {
  private SessionBar bar;
  private SessionLog log;

  @BeforeAll
  static void needsADisplay() {
    assumeFalse(GraphicsEnvironment.isHeadless(), "needs a display");
  }

  @BeforeEach
  void openABar() throws Exception {
    UserPreferences preferences = new DefaultUserPreferences();
    preferences.setLanguage("en");
    Dialogs dialogs = new Dialogs(preferences);
    log = new SessionLog(new File(Files.createTempDirectory("sh3drealtime-log").toFile(), "session.log"));
    bar = onEdt(() -> new SessionBar(dialogs, new SessionWindow(null, dialogs, log, null)));
  }

  @AfterEach
  void dispose() throws Exception {
    onEdt(() -> {
      bar.dispose();
      return null;
    });
  }

  @Test
  void anInfoClearsAfterItsDelayAndAWarningStaysUntilTheNextSignal() throws Exception {
    onEdt(() -> {
      bar.infoTimer.setInitialDelay(100);
      bar.signal(log.add(SessionLog.Severity.INFO, "Bob joined"));
      return null;
    });
    assertEquals("Bob joined", onEdt(bar.signal::getText));
    assertNotNull(onEdt(bar.signal::getIcon));
    Thread.sleep(400);
    assertEquals("", onEdt(bar.signal::getText));
    assertNull(onEdt(bar.signal::getIcon));

    onEdt(() -> {
      bar.signal(log.add(SessionLog.Severity.WARNING, "Nothing to undo"));
      return null;
    });
    Thread.sleep(400);
    assertEquals("Nothing to undo", onEdt(bar.signal::getText));
    Icon warning = onEdt(bar.signal::getIcon);
    onEdt(() -> {
      bar.signal(log.add(SessionLog.Severity.INFO, "Carol joined"));
      return null;
    });
    assertEquals("Carol joined", onEdt(bar.signal::getText));
    assertNotSame(warning, onEdt(bar.signal::getIcon), "an icon per level");
  }

  @Test
  void theButtonCountsWarningsAndErrorsLoggedWhileTheWindowIsHidden() throws Exception {
    onEdt(() -> {
      log.add(SessionLog.Severity.INFO, "Bob joined");
      log.add(SessionLog.Severity.WARNING, "Connection to the host lost: reconnecting");
      bar.signal(log.add(SessionLog.Severity.ERROR, "Local copy not written"));
      return null;
    });
    assertEquals("Session (2)", onEdt(bar.button::getText));

    onEdt(() -> {
      bar.button.doClick();
      return null;
    });
    assertEquals("Session", onEdt(bar.button::getText));
    assertEquals("", onEdt(bar.signal::getText), "a warning or an error goes once the window is shown");

    onEdt(() -> {
      log.add(SessionLog.Severity.WARNING, "seen at once");
      return null;
    });
    assertEquals("Session", onEdt(bar.button::getText));
  }

  @Test
  void clickingTheSignalShowsTheWindowOnItsLine() throws Exception {
    SessionLog.Entry entry = onEdt(() -> {
      log.add(SessionLog.Severity.INFO, "Bob joined");
      SessionLog.Entry signalled = log.add(SessionLog.Severity.WARNING, "Nothing to undo");
      log.add(SessionLog.Severity.INFO, "Carol joined");
      bar.signal(signalled);
      return signalled;
    });

    onEdt(() -> {
      bar.signal.dispatchEvent(new MouseEvent(bar.signal, MouseEvent.MOUSE_CLICKED, 0, 0, 1, 1, 1, false));
      return null;
    });

    assertTrue(onEdt(bar.window::isShowing));
    assertEquals(entry, onEdt(() -> find(bar.window).getSelectedValue()));
  }

  @SuppressWarnings("unchecked")
  private static JList<SessionLog.Entry> find(Container container) {
    for (Component child : container.getComponents()) {
      if (child instanceof JList && ((JList<?>) child).getModel() instanceof SessionLog) {
        return (JList<SessionLog.Entry>) child;
      }
      if (child instanceof Container) {
        JList<SessionLog.Entry> found = find((Container) child);
        if (found != null) {
          return found;
        }
      }
    }
    return null;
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
