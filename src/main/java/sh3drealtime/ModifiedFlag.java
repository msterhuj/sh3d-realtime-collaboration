package sh3drealtime;

import com.eteks.sweethome3d.model.Home;
import com.eteks.sweethome3d.model.HomeEnvironment;
import com.eteks.sweethome3d.viewcontroller.HomeView.ActionType;
import java.awt.EventQueue;
import java.beans.PropertyChangeEvent;
import java.beans.PropertyChangeListener;

/**
 * Keeps a home modified while remote changes applied to it are not saved, through undo and redo, and through a save
 * that cloned the home before the last of them (docs/research/modified-apres-annulation.md). On the EDT.
 */
final class ModifiedFlag implements ActionRewiring.Hook {
  private final Home home;
  private final PropertyChangeListener listener = this::modifiedChanged;
  private long remoteApplications;
  /** {@link #remoteApplications} when the last save or close cloned the home, or -1. */
  private long cloned = -1;
  /** Whether Sweet Home 3D counts a modification undo can't revert since {@code modified} last went false. */
  private boolean marked;

  ModifiedFlag(Home home) {
    this.home = home;
    home.addPropertyChangeListener(Home.Property.MODIFIED, listener);
  }

  void close() {
    home.removePropertyChangeListener(Home.Property.MODIFIED, listener);
  }

  void remoteApplied() {
    remoteApplications++;
    mark();
  }

  /**
   * Undo and redo recompute {@code modified} from HomeController's own counts, which {@code setModified} doesn't touch;
   * a change of video quality counts there as a modification undo can't revert, and nothing else listens to it.
   */
  void mark() {
    if (!marked) {
      HomeEnvironment environment = home.getEnvironment();
      int quality = environment.getVideoQuality();
      environment.setVideoQuality(quality == 0 ? 1 : quality - 1);
      environment.setVideoQuality(quality);
      marked = true;
    }
    home.setModified(true);
  }

  @Override
  public void after(ActionType action) {
    switch (action) {
      case SAVE:
      case SAVE_AS:
      case SAVE_AND_COMPRESS:
      case CLOSE:
        // The home is cloned within the action; it is written, then set unmodified, later.
        cloned = remoteApplications;
        break;
      default:
        break;
    }
  }

  private void modifiedChanged(PropertyChangeEvent event) {
    if (Boolean.FALSE.equals(event.getNewValue())) {
      marked = false;
      if (cloned >= 0 && remoteApplications > cloned) {
        // Later than HomeController's own listener, which resets its counts on this change.
        EventQueue.invokeLater(this::mark);
      }
      cloned = -1;
    }
  }
}
