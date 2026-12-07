package sh3drealtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import com.eteks.sweethome3d.io.DefaultUserPreferences;
import com.eteks.sweethome3d.model.Home;
import com.eteks.sweethome3d.model.HomeApplication;
import com.eteks.sweethome3d.model.HomeRecorder;
import com.eteks.sweethome3d.model.UserPreferences;
import com.eteks.sweethome3d.plugin.Plugin;
import com.eteks.sweethome3d.plugin.PluginManager;
import java.io.File;
import java.net.URL;
import java.util.List;
import javax.swing.undo.UndoableEditSupport;
import org.junit.jupiter.api.Test;

class RealtimePluginTest {
  @Test
  void sweetHome3DLoadsTheBuiltPluginForARealHome() throws Exception {
    System.clearProperty("javax.xml.accessExternalDTD");
    HomeApplication application = new HeadlessApplication();
    Home home = new Home();
    application.addHome(home);

    List<Plugin> plugins = loadSh3p().getPlugins(application, home, new DefaultUserPreferences(),
        new UndoableEditSupport());

    assertEquals(1, plugins.size(), "plugin rejected by PluginManager, see stderr");
    Plugin plugin = plugins.get(0);
    assertEquals(RealtimePlugin.class.getName(), plugin.getClass().getName());
    assertSame(home, plugin.getHome());
    assertEquals("", System.getProperty("javax.xml.accessExternalDTD"));
  }

  private static PluginManager loadSh3p() throws Exception {
    URL sh3p = new File(System.getProperty("sh3drealtime.sh3p")).toURI().toURL();
    return new PluginManager(new URL[] {sh3p});
  }

  private static class HeadlessApplication extends HomeApplication {
    @Override
    public HomeRecorder getHomeRecorder() {
      return null;
    }

    @Override
    public UserPreferences getUserPreferences() {
      return null;
    }
  }
}
