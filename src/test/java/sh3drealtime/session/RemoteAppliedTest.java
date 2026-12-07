package sh3drealtime.session;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static sh3drealtime.session.SessionHarness.CHAIR;

import org.junit.jupiter.api.Test;

class RemoteAppliedTest {
  @Test
  void eachParticipantIsToldOfWhatOthersChangedInItsHomeButNotOfItsAcknowledgements() throws Exception {
    try (SessionHarness session = SessionHarness.start(1, host -> host.home.addPieceOfFurniture(host.newPiece(CHAIR)))) {
      SessionHarness.Participant host = session.host();
      SessionHarness.Participant guest = session.guest(1);
      assertEquals(0, remoteApplications(host));
      assertEquals(1, remoteApplications(guest), "full state");

      host.edit(home -> home.getFurniture().get(0).setX(10));
      session.awaitCalm();
      assertEquals(0, remoteApplications(host));
      assertEquals(2, remoteApplications(guest));

      guest.edit(home -> home.getFurniture().get(0).setX(20));
      session.awaitCalm();
      assertEquals(1, remoteApplications(host));
      assertEquals(2, remoteApplications(guest), "own batch acknowledged");
    }
  }

  @Test
  void aGuestJoiningAnEmptyHomeChangesNothing() throws Exception {
    try (SessionHarness session = SessionHarness.start(1, host -> {})) {
      assertEquals(0, remoteApplications(session.guest(1)));
    }
  }

  private static int remoteApplications(SessionHarness.Participant participant) throws Exception {
    return participant.call(home -> participant.remoteApplications);
  }
}
