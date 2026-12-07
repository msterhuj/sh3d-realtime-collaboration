package sh3drealtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.eteks.sweethome3d.io.DefaultUserPreferences;
import com.eteks.sweethome3d.model.Level;
import com.eteks.sweethome3d.model.UserPreferences;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;
import org.junit.jupiter.api.Test;
import sh3drealtime.session.Bye;
import sh3drealtime.sync.UndoOutcome;

class DialogsTest {
  @Test
  void textsAreFrenchForFrenchAndEnglishOtherwise() throws Exception {
    assertEquals("Quitter la session", dialogs("fr").text("leave"));
    assertEquals("Leave session", dialogs("en").text("leave"));
    assertEquals("Leave session", dialogs("de").text("leave"));
    assertEquals("Impossible d'ouvrir le port 7654 : busy", dialogs("fr").text("portUnavailable", "7654", "busy"));

    Properties english = load("Messages.properties");
    Properties french = load("Messages_fr.properties");
    assertEquals(english.keySet(), french.keySet());
    for (Bye reason : Bye.values()) {
      assertTrue(english.containsKey("end." + reason), "end." + reason);
      assertTrue(english.containsKey("departed." + reason), "departed." + reason);
    }
  }

  private static Dialogs dialogs(String language) {
    UserPreferences preferences = new DefaultUserPreferences();
    preferences.setLanguage(language);
    return new Dialogs(preferences);
  }

  private static Properties load(String name) throws Exception {
    Properties properties = new Properties();
    try (InputStream in = Dialogs.class.getResourceAsStream(name)) {
      properties.load(in);
    }
    return properties;
  }

  @Test
  void aPartialUndoNamesWhatOthersWroteAndWho() {
    Map<Object, Integer> kept = new LinkedHashMap<>();
    kept.put(new Level("Attic", 0, 12, 250), 0);
    kept.put(new Level("Cellar", 0, 12, 250), 7);
    UndoOutcome outcome = new UndoOutcome(UndoOutcome.Effect.PARTIAL, kept);

    assertEquals("Undone in part; left as others wrote them since: Attic (Alice), Cellar (another participant)",
        dialogs("en").describeUndo("undo", outcome, Collections.singletonMap(0, "Alice")));
  }

  @Test
  void anAddressWithoutPortUsesTheDefaultOne() {
    assertEquals(InetSocketAddress.createUnresolved("192.168.1.20", 7654), Dialogs.parseAddress(" 192.168.1.20 "));
    assertEquals(InetSocketAddress.createUnresolved("192.168.1.20", 7000), Dialogs.parseAddress("192.168.1.20:7000"));
    assertEquals(InetSocketAddress.createUnresolved("alice-mac.local", 80), Dialogs.parseAddress("alice-mac.local:80"));
    for (String invalid : Arrays.asList("", "host:port", "1.2.3.4:70000", "a b", "tcp://x")) {
      assertThrows(IllegalArgumentException.class, () -> Dialogs.parseAddress(invalid), invalid);
    }
  }

  @Test
  void tailscaleAddressesAreThoseOfTheCarrierGradeNatRange() throws Exception {
    assertTrue(Dialogs.isTailscale(InetAddress.getByName("100.64.0.1")));
    assertTrue(Dialogs.isTailscale(InetAddress.getByName("100.127.255.254")));
    assertFalse(Dialogs.isTailscale(InetAddress.getByName("100.128.0.1")));
    assertFalse(Dialogs.isTailscale(InetAddress.getByName("100.63.255.255")));
    assertFalse(Dialogs.isTailscale(InetAddress.getByName("192.168.1.20")));
  }
}
