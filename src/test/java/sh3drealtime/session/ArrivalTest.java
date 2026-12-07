package sh3drealtime.session;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class ArrivalTest {
  @Test
  void aGuestIsToldWhenItsArrivalIsAppliedThenWhenTheLinkIsLost() throws Exception {
    try (SessionHarness session = SessionHarness.start(1, host -> {})) {
      SessionHarness.Participant guest = session.guest(1);
      assertEquals(Arrays.asList("joined"), events(guest));

      session.closeHost();

      long deadline = System.currentTimeMillis() + 5_000;
      while (events(guest).size() < 2 && System.currentTimeMillis() < deadline) {
        Thread.sleep(20);
      }
      assertEquals(Arrays.asList("joined", "closed"), events(guest));
    }
  }

  @Test
  void aGuestReceivesTheNameOfTheHostsFileWithoutItsFolderNorExtension() throws Exception {
    try (SessionHarness session = SessionHarness.start(1,
        host -> host.home.setName(new File("folder", "Villa.SH3D").getPath()))) {
      SessionHarness.Participant guest = session.guest(1);
      assertEquals("Villa", guest.call(home -> guest.hostFileName));
    }
  }

  @Test
  void aGuestOfAnUnsavedHomeReceivesNoFileName() throws Exception {
    try (SessionHarness session = SessionHarness.start(1, host -> {})) {
      SessionHarness.Participant guest = session.guest(1);
      assertEquals("", guest.call(home -> guest.hostFileName));
    }
  }

  private static List<String> events(SessionHarness.Participant participant) throws Exception {
    return participant.call(home -> new ArrayList<>(participant.events));
  }
}
