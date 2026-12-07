package sh3drealtime.session;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ParticipantsTest {
  @Test
  void everyParticipantKnowsEveryNameWithTheHostFirstAndDuplicatesNumbered() throws Exception {
    try (SessionHarness session = SessionHarness.start(0, host -> {})) {
      SessionHarness.Participant bob = session.join("Bob");
      SessionHarness.Participant otherBob = session.join("Bob");
      session.awaitCalm();

      Map<Integer, String> expected = new LinkedHashMap<>();
      expected.put(Host.ID, "Alice");
      expected.put(bob.id(), "Bob");
      expected.put(otherBob.id(), "Bob (2)");
      assertEquals(expected, session.hostParticipants());
      assertEquals(expected, bob.participants());
      assertEquals(expected, otherBob.participants());
    }
  }

  @Test
  void othersAreToldOfAnArrivalAndOfADepartureWithItsReason() throws Exception {
    try (SessionHarness session = SessionHarness.start(1, host -> {})) {
      SessionHarness.Participant bob = session.guest(1);
      SessionHarness.Participant carol = session.join("Carol");
      carol.awaitEvents(1);

      assertEquals(Arrays.asList("arrived " + carol.id() + " Carol"), bob.awaitPresence(1));
      assertEquals(Arrays.asList("arrived " + bob.id() + " guest1", "arrived " + carol.id() + " Carol"),
          session.host().awaitPresence(2));

      carol.leave();

      assertEquals("departed " + carol.id() + " Carol LEFT", bob.awaitPresence(2).get(1));
      assertEquals("departed " + carol.id() + " Carol LEFT", session.host().awaitPresence(3).get(2));
      assertEquals(2, session.hostParticipants().size());
    }
  }

  @Test
  void anExcludedGuestIsToldWhyAndTheOthersToo() throws Exception {
    try (SessionHarness session = SessionHarness.start(2, host -> {})) {
      SessionHarness.Participant bob = session.guest(1);
      SessionHarness.Participant carol = session.guest(2);
      carol.awaitEvents(1);

      session.exclude(bob.id());

      assertEquals("closed EXCLUDED", bob.awaitEvents(2).get(1));
      assertEquals("departed " + bob.id() + " guest1 EXCLUDED", carol.awaitPresence(1).get(0));
      assertEquals("departed " + bob.id() + " guest1 EXCLUDED", session.host().awaitPresence(3).get(2));
      assertEquals(1, session.hostGuestCount());
    }
  }
}
