package sh3drealtime;

import com.eteks.sweethome3d.plugin.Plugin;
import com.eteks.sweethome3d.plugin.PluginAction;
import java.awt.EventQueue;
import javax.swing.JComponent;

public class RealtimePlugin extends Plugin {
  public RealtimePlugin() {
    // Blocks XXE in received models: SH3D creates a fresh SAX parser per load, which reads this property.
    System.setProperty("javax.xml.accessExternalDTD", "");
  }

  @Override
  public void init() {
    // The window's menus and tool bar are built after init().
    EventQueue.invokeLater(() ->
        ActionRewiring.install((JComponent) getHomeController().getView(), new ActionRewiring.Hook() {}));
  }

  @Override
  public PluginAction[] getActions() {
    return new PluginAction[0];
  }
}
