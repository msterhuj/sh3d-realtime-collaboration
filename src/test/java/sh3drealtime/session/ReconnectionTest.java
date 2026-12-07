package sh3drealtime.session;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static sh3drealtime.session.SessionHarness.CHAIR;

import com.eteks.sweethome3d.model.CatalogTexture;
import com.eteks.sweethome3d.model.Content;
import com.eteks.sweethome3d.model.Home;
import com.eteks.sweethome3d.model.HomePieceOfFurniture;
import com.eteks.sweethome3d.model.Wall;
import java.beans.PropertyChangeEvent;
import java.beans.PropertyChangeListener;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class ReconnectionTest {
  @Test
  void aGuestCutDuringAGestureReconnectsAndKeepsWhatBothSidesDidMeanwhile() throws Exception {
    try (SessionHarness session = SessionHarness.start(1, host -> {
      for (int i = 0; i < 6; i++) {
        host.home.addPieceOfFurniture(host.newPiece(CHAIR));
      }
    })) {
      List<String> ids = session.host().call(home -> home.getFurniture().stream().map(HomePieceOfFurniture::getId)
          .collect(Collectors.toList()));
      String gesture = ids.get(0);
      String hostMoved = ids.get(1);
      String guestDeleted = ids.get(2);
      String hostDeleted = ids.get(3);
      String bothMoved = ids.get(4);
      SessionHarness.Participant guest = session.joinThroughLink();
      session.awaitCalm();

      for (int x = 1; x <= 5; x++) {
        moveTo(guest, gesture, x);
      }
      session.awaitCalm();
      // These moves reach the link but never the host.
      guest.link.carry(false, false);
      for (int x = 6; x <= 10; x++) {
        moveTo(guest, gesture, x);
      }
      Thread.sleep(3 * Protocol.FLUSH_MS);
      guest.link.down();
      assertEquals(Arrays.asList("joined", "reconnecting LOST"), guest.awaitEvents(2));

      for (int x = 11; x <= 15; x++) {
        moveTo(guest, gesture, x);
      }
      String guestCreated = guest.call(home -> {
        HomePieceOfFurniture chair = guest.newPiece(CHAIR);
        chair.setX(77);
        home.addPieceOfFurniture(chair);
        return chair.getId();
      });
      guest.edit(home -> home.deletePieceOfFurniture(piece(home, guestDeleted)));
      guest.edit(home -> piece(home, hostDeleted).setX(55));
      guest.edit(home -> piece(home, bothMoved).setX(66));
      guest.edit(home -> {
        home.getCompass().setDiameter(123);
        piece(home, gesture).setProperty("note", "guest");
      });
      session.host().edit(home -> {
        piece(home, hostMoved).setX(44);
        piece(home, bothMoved).setX(33);
        home.deletePieceOfFurniture(piece(home, hostDeleted));
        home.getCompass().setNorthDirection(1);
        piece(home, hostMoved).setProperty("note", "host");
      });
      String hostCreated = session.host().call(home -> {
        HomePieceOfFurniture chair = session.host().newPiece(CHAIR);
        chair.setX(88);
        home.addPieceOfFurniture(chair);
        return chair.getId();
      });
      Thread.sleep(3 * Protocol.FLUSH_MS);

      guest.link.up();
      assertEquals("reconnected", guest.awaitEvents(3).get(2));
      session.awaitCalm();

      for (SessionHarness.Participant participant : session.participants()) {
        assertEquals(15, participant.piece(gesture).getX(), participant.name);
        assertEquals(44, participant.piece(hostMoved).getX(), participant.name);
        assertEquals(66, participant.piece(bothMoved).getX(), "re-sent, hence ordered last, at " + participant.name);
        assertEquals(77, participant.piece(guestCreated).getX(), participant.name);
        assertEquals(88, participant.piece(hostCreated).getX(), participant.name);
        assertNull(participant.piece(guestDeleted), participant.name);
        assertNull(participant.piece(hostDeleted), "a deletion received wins at " + participant.name);
        assertEquals("guest", participant.piece(gesture).getProperty("note"), participant.name);
        assertEquals("host", participant.piece(hostMoved).getProperty("note"), participant.name);
        assertEquals(123f, (float) participant.call(home -> home.getCompass().getDiameter()), participant.name);
        assertEquals(1f, (float) participant.call(home -> home.getCompass().getNorthDirection()), participant.name);
      }
      assertAllEqual(session.fingerprints());
      assertEquals(2, session.hostGuestCount());
    }
  }

  @Test
  void aContentWhoseAnnouncementWasLostIsAnnouncedAgain() throws Exception {
    Content model = ContentTransferTest.multiPartModel(1 << 10);
    try (SessionHarness session = SessionHarness.start(0, host -> {})) {
      SessionHarness.Participant guest = session.joinThroughLink();
      session.awaitCalm();

      guest.link.carry(false, false);
      String imported = guest.call(home -> {
        HomePieceOfFurniture piece = guest.importedPiece(model, null);
        home.addPieceOfFurniture(piece);
        return piece.getId();
      });
      Thread.sleep(3 * Protocol.FLUSH_MS);
      guest.link.down();
      guest.awaitEvents(2);
      guest.link.up();
      assertEquals("reconnected", guest.awaitEvents(3).get(2));
      session.awaitCalm();

      assertNotNull(session.host().piece(imported));
      assertNotNull(session.host().piece(imported).getModel());
      assertAllEqual(session.fingerprints());
    }
  }

  @Test
  void aDivergentFingerprintIsRepairedByAReconnection() throws Exception {
    try (SessionHarness session =
        SessionHarness.start(1, host -> host.home.addPieceOfFurniture(host.newPiece(CHAIR)))) {
      SessionHarness.Participant guest = session.guest(1);
      String id = session.host().call(home -> home.getFurniture().get(0).getId());
      // A silent mutation on the guest, as an SH3D cascade the table would miss: its y follows a received angle, the last of its group.
      guest.edit(home -> piece(home, id).addPropertyChangeListener(new PropertyChangeListener() {
        @Override
        public void propertyChange(PropertyChangeEvent event) {
          if ("ANGLE".equals(event.getPropertyName())) {
            HomePieceOfFurniture piece = (HomePieceOfFurniture) event.getSource();
            piece.removePropertyChangeListener(this);
            piece.setY(999);
          }
        }
      }));
      session.host().edit(home -> home.getFurniture().get(0).setAngle(1));
      session.awaitCalm();
      assertEquals(999, guest.piece(id).getY());

      assertEquals(Arrays.asList("joined", "reconnecting DIVERGED", "reconnected"), guest.awaitEvents(3));
      session.awaitCalm();

      assertEquals(session.host().piece(id).getY(), guest.piece(id).getY());
      assertEquals(1, guest.piece(id).getAngle());
      assertAllEqual(session.fingerprints());
    }
  }

  @Test
  void aDivergenceNoReconnectionRepairsReconnectsOnlyOnce() throws Exception {
    try (SessionHarness session = SessionHarness.start(1, host -> {
      Wall wall = new Wall(0, 0, 500, 0, 10, 250);
      // Missing from the guest's patterns catalog: the guest keeps none.
      wall.setPattern(new CatalogTexture("ownPattern",
          host.preferences.getPatternsCatalog().getPattern("hatchUp").getImage(), 10, 10));
      host.home.addWall(wall);
    })) {
      SessionHarness.Participant guest = session.guest(1);

      assertEquals(Arrays.asList("joined", "reconnecting DIVERGED", "reconnected"), guest.awaitEvents(3));
      Thread.sleep(Protocol.FINGERPRINT_MS + 2_000);
      assertEquals(3, guest.awaitEvents(3).size(), "reconnected again");
    }
  }

  @Test
  void theHostDropsTheOldConnectionOfAGuestThatReconnects() throws Exception {
    try (SessionHarness session = SessionHarness.start(0, host -> {})) {
      SessionHarness.Participant guest = session.joinThroughLink();
      session.awaitCalm();

      guest.link.dropGuestSide();

      assertEquals(Arrays.asList("joined", "reconnecting LOST", "reconnected"), guest.awaitEvents(3));
      session.awaitCalm();
      // The old connection would otherwise live until 15 s of silence, and keep the guest's name taken.
      assertEquals(1, session.hostGuestCount());
      assertEquals(Arrays.asList(SessionHarness.HOST_NAME, guest.name),
          new ArrayList<>(session.hostParticipants().values()));
    }
  }

  @Test
  void aGuestCutAgainBeforeItsWelcomeStillComesBackUnderItsName() throws Exception {
    try (SessionHarness session = SessionHarness.start(0, host -> {})) {
      SessionHarness.Participant guest = session.joinThroughLink();
      session.awaitCalm();

      guest.link.refuse();
      guest.link.dropGuestSide();
      assertEquals("reconnecting LOST", guest.awaitEvents(2).get(1));
      // The first attempt, at once, connects and is cut before its WELCOME.
      Thread.sleep(500);
      guest.link.up();

      assertEquals("reconnected", guest.awaitEvents(3).get(2));
      session.awaitCalm();
      assertEquals(1, session.hostGuestCount());
      assertEquals(Arrays.asList(SessionHarness.HOST_NAME, guest.name),
          new ArrayList<>(session.hostParticipants().values()));
    }
  }

  @Test
  void aPairMovedAwayThenBackDuringACutTakesTheMoveOthersMadeMeanwhile() throws Exception {
    try (SessionHarness session = SessionHarness.start(0, host -> {
      HomePieceOfFurniture chair = host.newPiece(CHAIR);
      chair.setX(20);
      host.home.addPieceOfFurniture(chair);
    })) {
      String id = session.host().call(home -> home.getFurniture().get(0).getId());
      SessionHarness.Participant guest = session.joinThroughLink();
      session.awaitCalm();

      // Sent, never received by the host.
      guest.link.carry(false, false);
      moveTo(guest, id, 10);
      Thread.sleep(3 * Protocol.FLUSH_MS);
      guest.link.down();
      guest.awaitEvents(2);
      moveTo(guest, id, 20);
      session.host().edit(home -> piece(home, id).setX(50));
      Thread.sleep(3 * Protocol.FLUSH_MS);

      guest.link.up();
      assertEquals("reconnected", guest.awaitEvents(3).get(2));
      session.awaitCalm();

      for (SessionHarness.Participant participant : session.participants()) {
        assertEquals(50, participant.piece(id).getX(), "back to the value before the cut: not sent again, at "
            + participant.name);
      }
      assertAllEqual(session.fingerprints());
    }
  }

  @Test
  void aGuestReconnectingToAHomeReopenedToTheNetworkEndsItsSession() throws Exception {
    try (SessionHarness session =
        SessionHarness.start(0, host -> host.home.addPieceOfFurniture(host.newPiece(CHAIR)))) {
      SessionHarness.Participant guest = session.joinThroughLink();
      session.awaitCalm();

      guest.link.down();
      guest.awaitEvents(2);
      session.reopenHost();
      session.host().edit(home -> home.deletePieceOfFurniture(home.getFurniture().get(0)));
      guest.link.up();

      assertEquals(Arrays.asList("joined", "reconnecting LOST", "closed OTHER_HOME"), guest.awaitEvents(3));
      assertEquals(1, guest.call(Home::getFurniture).size(), "ended without merging");
    }
  }

  @Test
  void reconnectionGivesUpAtTheEndOfItsWindow() throws Exception {
    long window = Guest.reconnectWindowMs;
    Guest.reconnectWindowMs = 3_000;
    try (SessionHarness session = SessionHarness.start(0, host -> {})) {
      SessionHarness.Participant guest = session.joinThroughLink();
      session.awaitCalm();

      guest.link.down();
      long start = System.nanoTime();

      assertEquals(Arrays.asList("joined", "reconnecting LOST", "closed GAVE_UP"), guest.awaitEvents(3));
      long elapsedMs = (System.nanoTime() - start) / 1_000_000;
      assertTrue(elapsedMs < Guest.reconnectWindowMs + 1_000, elapsedMs + " ms");
      guest.link.up();
      Thread.sleep(3_000);
      assertEquals(3, guest.awaitEvents(3).size(), "no attempt after giving up");
    } finally {
      Guest.reconnectWindowMs = window;
    }
  }

  private static void moveTo(SessionHarness.Participant participant, String id, float x) throws Exception {
    participant.edit(home -> piece(home, id).setX(x));
    Thread.sleep(Protocol.FLUSH_MS);
  }

  private static HomePieceOfFurniture piece(Home home, String id) {
    return home.getFurniture().stream().filter(p -> p.getId().equals(id)).findFirst().get();
  }

  private static void assertAllEqual(List<String> fingerprints) {
    assertEquals(1, new HashSet<>(fingerprints).size(), fingerprints.toString());
  }
}
