package sh3drealtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import org.junit.jupiter.api.Test;

class SessionLogTest {
  @Test
  void keepsTheLast1000LinesAndAppendsEveryLineToItsFile() throws Exception {
    File file = new File(Files.createTempDirectory("sh3drealtime-log").toFile(), "Journaux/Villa 2026-12-07 14h03.log");
    SessionLog log = new SessionLog(file);

    for (int i = 1; i <= 1001; i++) {
      log.add(i == 1001 ? SessionLog.Severity.ERROR : SessionLog.Severity.INFO, "event " + i);
    }

    assertEquals(1000, log.getSize());
    assertEquals("event 2", log.getElementAt(0).text);
    List<String> lines = Files.readAllLines(file.toPath(), StandardCharsets.UTF_8);
    assertEquals(1001, lines.size());
    assertTrue(lines.get(0).matches("\\d{4}-\\d\\d-\\d\\d \\d\\d:\\d\\d:\\d\\d INFO event 1"), lines.get(0));
    assertTrue(lines.get(1000).endsWith(" ERROR event 1001"), lines.get(1000));
    assertEquals(String.join("\n", lines.subList(1, 1001)), log.text());
  }
}
