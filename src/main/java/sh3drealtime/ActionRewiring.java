package sh3drealtime;

import com.eteks.sweethome3d.swing.ResourceAction;
import com.eteks.sweethome3d.viewcontroller.HomeView.ActionType;
import java.awt.Component;
import java.awt.Container;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.beans.PropertyChangeListener;
import java.util.EnumMap;
import java.util.Map;
import java.util.logging.Logger;
import javax.swing.AbstractButton;
import javax.swing.Action;
import javax.swing.ActionMap;
import javax.swing.JComponent;
import javax.swing.JMenu;
import javax.swing.RootPaneContainer;
import javax.swing.SwingUtilities;

/**
 * Runs a hook just before and just after the undo, redo, save and close actions of a Sweet Home 3D window, whatever
 * their origin. Menus, tool bar and popup menus capture the action instance when the window is built, after
 * {@code Plugin.init()}: their buttons are pointed at the wrapper once the window exists.
 */
final class ActionRewiring {
  interface Hook {
    default void before(ActionType action) {}

    default void after(ActionType action) {}
  }

  private static final Logger LOGGER = Logger.getLogger(ActionRewiring.class.getName());

  /** Buttons that run each action in a Sweet Home 3D 7.5 / 7.6.1 window: menu, tool bar, plan and furniture popups. */
  private static final Map<ActionType, Integer> EXPECTED_ORIGINS = new EnumMap<>(ActionType.class);

  static {
    EXPECTED_ORIGINS.put(ActionType.UNDO, 4);
    EXPECTED_ORIGINS.put(ActionType.REDO, 4);
    EXPECTED_ORIGINS.put(ActionType.SAVE, 2);
    EXPECTED_ORIGINS.put(ActionType.SAVE_AS, 1);
    EXPECTED_ORIGINS.put(ActionType.SAVE_AND_COMPRESS, 1);
    EXPECTED_ORIGINS.put(ActionType.CLOSE, 1);
  }

  /** Marks an original action; read through the Sweet Home 3D decorators, which forward {@code getValue}. */
  private static final String ORIGINAL = ActionRewiring.class.getName() + ".original";

  private ActionRewiring() {}

  /** To call on the EDT once {@code homePane} is in its window. */
  static void install(JComponent homePane, Hook hook) {
    ActionMap actions = homePane.getActionMap();
    Map<ActionType, Integer> origins = new EnumMap<>(ActionType.class);
    for (ActionType type : EXPECTED_ORIGINS.keySet()) {
      Action original = actions.get(type);
      original.putValue(ORIGINAL, type);
      actions.put(type, new Rewired(type, original, hook));
      origins.put(type, 0);
    }
    Window window = SwingUtilities.getWindowAncestor(homePane);
    if (window instanceof RootPaneContainer) {
      rewire(((RootPaneContainer) window).getRootPane().getJMenuBar(), actions, origins);
    }
    rewire(window, actions, origins);
    if (!origins.equals(EXPECTED_ORIGINS)) {
      LOGGER.warning("Rewired origins " + origins + ", expected " + EXPECTED_ORIGINS);
    }
  }

  private static void rewire(Component component, ActionMap actions, Map<ActionType, Integer> origins) {
    if (component instanceof AbstractButton) {
      AbstractButton button = (AbstractButton) component;
      Action action = button.getAction();
      Object type = action == null ? null : action.getValue(ORIGINAL);
      if (type instanceof ActionType) {
        Action decorated = decorate(action, actions.get(type));
        if (decorated != null) {
          button.setAction(decorated);
          origins.merge((ActionType) type, 1, Integer::sum);
        }
      }
    }
    if (component instanceof JMenu) {
      for (Component item : ((JMenu) component).getMenuComponents()) {
        rewire(item, actions, origins);
      }
    }
    if (component instanceof JComponent && ((JComponent) component).getComponentPopupMenu() != null) {
      rewire(((JComponent) component).getComponentPopupMenu(), actions, origins);
    }
    if (component instanceof Container) {
      for (Component child : ((Container) component).getComponents()) {
        rewire(child, actions, origins);
      }
    }
  }

  /** Same decorator type as {@code action}, so the button keeps its platform-specific look; null if unknown. */
  private static Action decorate(Action action, Action rewired) {
    if (action instanceof ResourceAction.PopupMenuItemAction) {
      return new ResourceAction.PopupMenuItemAction(rewired);
    } else if (action instanceof ResourceAction.MenuItemAction) {
      return new ResourceAction.MenuItemAction(rewired);
    } else if (action instanceof ResourceAction.ToolBarAction) {
      return new ResourceAction.ToolBarAction(rewired);
    }
    return null;
  }

  /** Delegates everything to the original action, so names and enabled state follow. */
  private static final class Rewired implements Action {
    private final ActionType type;
    private final Action original;
    private final Hook hook;

    Rewired(ActionType type, Action original, Hook hook) {
      this.type = type;
      this.original = original;
      this.hook = hook;
    }

    @Override
    public void actionPerformed(ActionEvent event) {
      hook.before(type);
      try {
        original.actionPerformed(event);
      } finally {
        hook.after(type);
      }
    }

    @Override
    public Object getValue(String key) {
      // Hidden so a button already rewired is not rewired again.
      return ORIGINAL.equals(key) ? null : original.getValue(key);
    }

    @Override
    public void putValue(String key, Object value) {
      original.putValue(key, value);
    }

    @Override
    public void setEnabled(boolean enabled) {
      original.setEnabled(enabled);
    }

    @Override
    public boolean isEnabled() {
      return original.isEnabled();
    }

    @Override
    public void addPropertyChangeListener(PropertyChangeListener listener) {
      original.addPropertyChangeListener(listener);
    }

    @Override
    public void removePropertyChangeListener(PropertyChangeListener listener) {
      original.removePropertyChangeListener(listener);
    }
  }
}
