package sh3drealtime;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.File;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import org.junit.jupiter.api.Test;

class SettingsTest {
  @Test
  void defaultsThenWhatWasLastUsed() throws Exception {
    File file = new File(Files.createTempDirectory("sh3drealtime-settings").toFile(), "settings.properties");
    Settings settings = Settings.load(file);
    assertEquals(System.getProperty("user.name"), settings.name);
    assertEquals(7654, settings.port);
    assertEquals(Collections.emptyList(), settings.addresses);

    settings.name = "Alice";
    settings.port = 7000;
    for (String address : Arrays.asList("a", "b", "c", "d", "e", "c", "f")) {
      settings.remember(address);
    }
    settings.save();

    Settings reloaded = Settings.load(file);
    assertEquals("Alice", reloaded.name);
    assertEquals(7000, reloaded.port);
    assertEquals(Arrays.asList("f", "c", "e", "d", "b"), reloaded.addresses);
  }

  @Test
  void withoutAFileNothingIsKept() {
    Settings settings = Settings.load(null);
    settings.name = "Bob";
    settings.save();
    assertEquals(System.getProperty("user.name"), Settings.load(null).name);
  }
}
