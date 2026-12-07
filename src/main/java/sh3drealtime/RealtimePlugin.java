package sh3drealtime;

import com.eteks.sweethome3d.plugin.Plugin;
import com.eteks.sweethome3d.plugin.PluginAction;

public class RealtimePlugin extends Plugin {
  public RealtimePlugin() {
    // Blocks XXE in received models: SH3D creates a fresh SAX parser per load, which reads this property.
    System.setProperty("javax.xml.accessExternalDTD", "");
  }

  @Override
  public PluginAction[] getActions() {
    return new PluginAction[0];
  }
}
