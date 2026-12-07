package sh3drealtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import com.eteks.sweethome3d.HomeFrameController;
import com.eteks.sweethome3d.io.DefaultUserPreferences;
import com.eteks.sweethome3d.model.Home;
import com.eteks.sweethome3d.model.HomeApplication;
import com.eteks.sweethome3d.model.HomeRecorder;
import com.eteks.sweethome3d.model.UserPreferences;
import com.eteks.sweethome3d.plugin.HomePluginController;
import com.eteks.sweethome3d.plugin.PluginManager;
import com.eteks.sweethome3d.swing.ControllerAction;
import com.eteks.sweethome3d.swing.FileContentManager;
import com.eteks.sweethome3d.swing.SwingViewFactory;
import com.eteks.sweethome3d.viewcontroller.ContentManager;
import com.eteks.sweethome3d.viewcontroller.HomeController;
import com.eteks.sweethome3d.viewcontroller.HomeView;
import com.eteks.sweethome3d.viewcontroller.HomeView.ActionType;
import com.eteks.sweethome3d.viewcontroller.ViewFactory;
import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.event.ActionEvent;
import java.io.File;
import java.net.URL;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import javax.swing.AbstractButton;
import javax.swing.Action;
import javax.swing.JComponent;
import javax.swing.JMenu;
import javax.swing.JToolBar;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** Runs against the real Sweet Home 3D window; needs a display. */
public class ActionRewiringTest {
  /** Origins of each action in a Sweet Home 3D 7.5 / 7.6.1 window, from docs/research/interception-actions.md §3. */
  private static final Map<ActionType, Integer> ORIGINS = new EnumMap<>(ActionType.class);

  static {
    ORIGINS.put(ActionType.UNDO, 4);
    ORIGINS.put(ActionType.REDO, 4);
    ORIGINS.put(ActionType.SAVE, 2);
    ORIGINS.put(ActionType.SAVE_AS, 1);
    ORIGINS.put(ActionType.SAVE_AND_COMPRESS, 1);
    ORIGINS.put(ActionType.CLOSE, 1);
  }

  private final List<String> trace = new ArrayList<>();
  private JComponent pane;

  @BeforeAll
  static void needsADisplayAndNoJava3D() {
    assumeFalse(GraphicsEnvironment.isHeadless(), "needs a display");
    System.setProperty("com.eteks.sweethome3d.no3D", "true");
  }

  @AfterEach
  void closeWindow() throws Exception {
    if (pane != null) {
      onEdt(() -> {
        SwingUtilities.getWindowAncestor(pane).dispose();
        return null;
      });
    }
  }

  @Test
  void everyOriginRunsTheActionOnceBetweenBeforeAndAfter() throws Exception {
    openWindow(null);
    onEdt(() -> {
      ActionRewiring.install(pane, new RecordingHook());
      return null;
    });

    Map<ActionType, List<AbstractButton>> origins = onEdt(this::origins);
    for (ActionType type : ORIGINS.keySet()) {
      assertEquals(ORIGINS.get(type), origins.get(type).size(), "origins of " + type);
      for (AbstractButton origin : origins.get(type)) {
        assertRunsOnce(type, () -> {
          view().setEnabled(type, true);
          origin.doClick();
        });
      }
      assertRunsOnce(type, () -> pane.getActionMap().get(type)
          .actionPerformed(new ActionEvent(pane, ActionEvent.ACTION_PERFORMED, null)));
    }
  }

  @Test
  void rewiredOriginsFollowNameAndEnabledState() throws Exception {
    openWindow(null);
    List<AbstractButton> undoOrigins = onEdt(() -> {
      ActionRewiring.install(pane, new RecordingHook());
      view().setEnabled(ActionType.UNDO, true);
      view().setUndoRedoName("probe", null);
      return origins().get(ActionType.UNDO);
    });
    for (AbstractButton origin : undoOrigins) {
      assertTrue(origin.isEnabled());
      if (!(origin.getParent() instanceof JToolBar)) {
        assertTrue(origin.getText().contains("probe"), origin.getText());
      }
    }
    onEdt(() -> {
      view().setEnabled(ActionType.UNDO, false);
      return null;
    });
    for (AbstractButton origin : undoOrigins) {
      assertFalse(origin.isEnabled());
    }
  }

  @Test
  void aMissingOriginIsLogged() throws Exception {
    openWindow(null);
    List<LogRecord> records = new ArrayList<>();
    Handler handler = new Handler() {
      @Override
      public void publish(LogRecord record) {
        records.add(record);
      }

      @Override
      public void flush() {}

      @Override
      public void close() {}
    };
    Logger logger = Logger.getLogger(ActionRewiring.class.getName());
    logger.addHandler(handler);
    try {
      onEdt(() -> {
        for (AbstractButton origin : origins().get(ActionType.UNDO)) {
          if (origin.getParent() instanceof JToolBar) {
            origin.getParent().remove(origin);
          }
        }
        ActionRewiring.install(pane, new RecordingHook());
        return null;
      });
    } finally {
      logger.removeHandler(handler);
    }
    assertEquals(1, records.size(), records.toString());
    assertEquals(Level.WARNING, records.get(0).getLevel());
    assertTrue(records.get(0).getMessage().contains("UNDO"), records.get(0).getMessage());
  }

  @Test
  void thePluginRewiresItsWindowAfterInit() throws Exception {
    URL sh3p = new File(System.getProperty("sh3drealtime.sh3p")).toURI().toURL();
    openWindow(new PluginManager(new URL[] {sh3p}));
    onEdt(() -> null);

    Map<ActionType, List<AbstractButton>> origins = onEdt(this::origins);
    for (ActionType type : ORIGINS.keySet()) {
      assertFalse(pane.getActionMap().get(type) instanceof ControllerAction, type.name());
      assertEquals(ORIGINS.get(type), origins.get(type).size(), "origins of " + type);
    }
  }

  private void assertRunsOnce(ActionType type, Runnable origin) throws Exception {
    onEdt(() -> {
      trace.clear();
      origin.run();
      return null;
    });
    assertEquals(List.of("before " + type, "action " + type, "after " + type), trace);
  }

  private HomeView view() {
    return (HomeView) pane;
  }

  /** Every button of the window that runs one of the rewired actions, found by the resource prefix of its action. */
  private Map<ActionType, List<AbstractButton>> origins() {
    Map<ActionType, List<AbstractButton>> origins = new EnumMap<>(ActionType.class);
    for (ActionType type : ORIGINS.keySet()) {
      origins.put(type, new ArrayList<>());
    }
    collect(SwingUtilities.getWindowAncestor(pane), origins);
    return origins;
  }

  private static void collect(Component component, Map<ActionType, List<AbstractButton>> origins) {
    if (component instanceof AbstractButton) {
      Action action = ((AbstractButton) component).getAction();
      Object prefix = action == null ? null : action.getValue("ResourcePrefix");
      for (ActionType type : origins.keySet()) {
        if (type.name().equals(prefix) && !origins.get(type).contains(component)) {
          origins.get(type).add((AbstractButton) component);
        }
      }
    }
    if (component instanceof JMenu) {
      for (Component item : ((JMenu) component).getMenuComponents()) {
        collect(item, origins);
      }
    }
    if (component instanceof JComponent && ((JComponent) component).getComponentPopupMenu() != null) {
      collect(((JComponent) component).getComponentPopupMenu(), origins);
    }
    if (component instanceof Container) {
      for (Component child : ((Container) component).getComponents()) {
        collect(child, origins);
      }
    }
  }

  private void openWindow(PluginManager pluginManager) throws Exception {
    UserPreferences preferences = new DefaultUserPreferences();
    HomeApplication application = new HomeApplication() {
      @Override
      public HomeRecorder getHomeRecorder() {
        return null;
      }

      @Override
      public UserPreferences getUserPreferences() {
        return preferences;
      }
    };
    Home home = new Home();
    application.addHome(home);
    ViewFactory viewFactory = new SwingViewFactory();
    ContentManager contentManager = new FileContentManager(preferences);
    AtomicReference<HomeController> controller = new AtomicReference<>();
    HomeFrameController frame = new HomeFrameController(home, application, viewFactory, contentManager, pluginManager) {
      @Override
      public HomeController getHomeController() {
        if (controller.get() == null) {
          controller.set(new ProbeController(home, application, viewFactory, contentManager, pluginManager, trace));
        }
        return controller.get();
      }
    };
    pane = onEdt(() -> {
      frame.displayView();
      return (JComponent) controller.get().getView();
    });
  }

  private static <T> T onEdt(Callable<T> task) throws Exception {
    AtomicReference<T> result = new AtomicReference<>();
    AtomicReference<Exception> failure = new AtomicReference<>();
    SwingUtilities.invokeAndWait(() -> {
      try {
        result.set(task.call());
      } catch (Exception ex) {
        failure.set(ex);
      }
    });
    if (failure.get() != null) {
      throw failure.get();
    }
    return result.get();
  }

  private class RecordingHook implements ActionRewiring.Hook {
    @Override
    public void before(ActionType action) {
      trace.add("before " + action);
    }

    @Override
    public void after(ActionType action) {
      trace.add("after " + action);
    }
  }

  /** Records the controller methods behind the rewired actions instead of running them. Public: called by reflection. */
  public static class ProbeController extends HomePluginController {
    private final List<String> trace;

    ProbeController(Home home, HomeApplication application, ViewFactory viewFactory, ContentManager contentManager,
        PluginManager pluginManager, List<String> trace) {
      super(home, application, viewFactory, contentManager, pluginManager);
      this.trace = trace;
    }

    @Override
    public void undo() {
      trace.add("action UNDO");
    }

    @Override
    public void redo() {
      trace.add("action REDO");
    }

    @Override
    public void save() {
      trace.add("action SAVE");
    }

    @Override
    public void saveAs() {
      trace.add("action SAVE_AS");
    }

    @Override
    public void saveAndCompress() {
      trace.add("action SAVE_AND_COMPRESS");
    }

    @Override
    public void close() {
      trace.add("action CLOSE");
    }
  }
}
