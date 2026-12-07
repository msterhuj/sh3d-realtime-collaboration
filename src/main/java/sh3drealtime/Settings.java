package sh3drealtime;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.logging.Level;
import java.util.logging.Logger;

/** What the session dialogs remember: last display name, port and addresses. Never the password. */
final class Settings {
  static final int DEFAULT_PORT = 7654;
  private static final int RECENT_ADDRESSES = 5;
  private static final Logger LOGGER = Logger.getLogger(Settings.class.getName());

  private final File file;
  String name;
  int port;
  /** Most recent first. */
  final List<String> addresses = new ArrayList<>();
  /** Typed in a dialog for one session, never saved; empty for none. */
  String password = "";

  private Settings(File file) {
    this.file = file;
  }

  /** Reads {@code file}, or gives the defaults; a null file keeps nothing. */
  static Settings load(File file) {
    Properties properties = new Properties();
    if (file != null && file.isFile()) {
      try (InputStream in = new FileInputStream(file)) {
        properties.load(in);
      } catch (IOException e) {
        LOGGER.log(Level.WARNING, "Can't read " + file, e);
      }
    }
    Settings settings = new Settings(file);
    settings.name = properties.getProperty("name", System.getProperty("user.name", ""));
    try {
      settings.port = Integer.parseInt(properties.getProperty("port", ""));
    } catch (NumberFormatException e) {
      settings.port = DEFAULT_PORT;
    }
    for (int i = 0; i < RECENT_ADDRESSES && properties.getProperty("address." + i) != null; i++) {
      settings.addresses.add(properties.getProperty("address." + i));
    }
    return settings;
  }

  void remember(String address) {
    addresses.remove(address);
    addresses.add(0, address);
    while (addresses.size() > RECENT_ADDRESSES) {
      addresses.remove(RECENT_ADDRESSES);
    }
  }

  void save() {
    if (file == null) {
      return;
    }
    Properties properties = new Properties();
    properties.setProperty("name", name);
    properties.setProperty("port", Integer.toString(port));
    for (int i = 0; i < addresses.size(); i++) {
      properties.setProperty("address." + i, addresses.get(i));
    }
    try (OutputStream out = new FileOutputStream(file)) {
      properties.store(out, null);
    } catch (IOException e) {
      LOGGER.log(Level.WARNING, "Can't write " + file, e);
    }
  }
}
