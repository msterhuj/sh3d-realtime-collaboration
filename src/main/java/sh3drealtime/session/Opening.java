package sh3drealtime.session;

import com.eteks.sweethome3d.model.Home;
import com.eteks.sweethome3d.model.UserPreferences;
import java.io.IOException;
import java.util.List;
import sh3drealtime.sync.SyncedHome;

/**
 * The check of a home before it opens to the network (ADR 0007): every content but those of the local catalog goes
 * through the same check as a content received, within the budget of the shared home.
 */
public final class Opening {
  /** Called on the checking thread. */
  public interface Progress {
    void checked(int done, int total);
  }

  private final List<Object> objects;
  private final UserPreferences preferences;
  final Contents.Budget budget = new Contents.Budget();

  /** Call on the EDT. */
  public Opening(Home home, UserPreferences preferences) {
    this.objects = SyncedHome.objects(home);
    this.preferences = preferences;
  }

  /**
   * Call off the EDT, while the home can't change: a modal dialog stands in front of it.
   *
   * @return the objects using the first content refused, each with the refusal; empty if the home can open
   */
  public List<RefusedContent> check(Progress progress) throws IOException {
    return Contents.checkHome(SyncedHome.contents(objects), preferences, budget, progress);
  }
}
