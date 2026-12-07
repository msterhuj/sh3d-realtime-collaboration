package sh3drealtime.session;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.File;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

class ArrivalTest {
  @Test
  void aGuestIsToldWhenItsArrivalIsAppliedThenWhenTheHostLeaves() throws Exception {
    try (SessionHarness session = SessionHarness.start(1, host -> {})) {
      SessionHarness.Participant guest = session.guest(1);
      assertEquals(Arrays.asList("joined"), guest.awaitEvents(1));

      session.closeHost();

      assertEquals(Arrays.asList("joined", "closed LEFT"), guest.awaitEvents(2));
    }
  }

  @Test
  void theHostHasSaidByeToEveryGuestWhenClosingReturns() throws Exception {
    try (SessionHarness session = SessionHarness.start(3, host -> {})) {
      assertEquals(0, session.closeHost(), "links still open, their BYE maybe unsent, when the host may exit");
      for (int i = 1; i <= 3; i++) {
        assertEquals("closed LEFT", session.guest(i).awaitEvents(2).get(1));
      }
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
}
