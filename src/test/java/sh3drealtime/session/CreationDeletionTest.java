package sh3drealtime.session;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static sh3drealtime.session.SessionHarness.CHAIR;

import com.eteks.sweethome3d.model.HomePieceOfFurniture;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class CreationDeletionTest {
  /** Long enough for a participant's next flush to reach a held executor's queue. */
  private static final long QUEUED_MS = 150;

  @Test
  void aPieceAddedThenDeletedByAGuestIsAddedThenDeletedEverywhere() throws Exception {
    try (SessionHarness session = SessionHarness.start(2, host -> {})) {
      HomePieceOfFurniture added = session.guest(1).call(home -> {
        HomePieceOfFurniture chair = session.guest(1).newPiece(CHAIR);
        chair.setX(42);
        home.addPieceOfFurniture(chair);
        return chair;
      });
      session.awaitCalm();

      for (SessionHarness.Participant participant : session.participants()) {
        HomePieceOfFurniture chair = participant.piece(added.getId());
        assertEquals(CHAIR, chair.getCatalogId(), participant.name);
        assertEquals(42, chair.getX(), participant.name);
      }
      assertAllEqual(session.fingerprints());

      session.guest(1).edit(home -> home.deletePieceOfFurniture(added));
      session.awaitCalm();

      for (SessionHarness.Participant participant : session.participants()) {
        assertNull(participant.piece(added.getId()), participant.name);
      }
      assertAllEqual(session.fingerprints());
    }
  }

  @Test
  void aCreationCarriesItsIndexClampedIntoBounds() throws Exception {
    try (SessionHarness session = SessionHarness.start(1, host -> {
      host.home.addPieceOfFurniture(host.newPiece(CHAIR));
      host.home.addPieceOfFurniture(host.newPiece(CHAIR));
    })) {
      session.guest(1).edit(home -> home.addPieceOfFurniture(session.guest(1).newPiece(CHAIR), 1));
      session.awaitCalm();

      List<String> order = ids(session.guest(1));
      for (SessionHarness.Participant participant : session.participants()) {
        assertEquals(order, ids(participant), participant.name);
      }

      CountDownLatch release = session.host().hold(home -> {
        for (HomePieceOfFurniture piece : new ArrayList<>(home.getFurniture())) {
          home.deletePieceOfFurniture(piece);
        }
      });
      HomePieceOfFurniture appended = session.guest(1).call(home -> {
        HomePieceOfFurniture chair = session.guest(1).newPiece(CHAIR);
        home.addPieceOfFurniture(chair);
        return chair;
      });
      Thread.sleep(QUEUED_MS);
      release.countDown();
      session.awaitCalm();

      for (SessionHarness.Participant participant : session.participants()) {
        assertEquals(Collections.singletonList(appended.getId()), ids(participant), participant.name);
      }
      assertAllEqual(session.fingerprints());
    }
  }

  @Test
  void concurrentAdditionsAndDeletionsConverge() throws Exception {
    try (SessionHarness session = SessionHarness.start(2, host -> {
      host.home.addPieceOfFurniture(host.newPiece(CHAIR));
      host.home.addPieceOfFurniture(host.newPiece(CHAIR));
    })) {
      Set<String> expected = new HashSet<>();
      for (int i = 0; i < 3; i++) {
        SessionHarness.Participant participant = session.participants().get(i);
        int deleted = i;
        expected.add(participant.call(home -> {
          if (deleted < 2) {
            home.deletePieceOfFurniture(home.getFurniture().get(deleted == 0 ? 0 : home.getFurniture().size() - 1));
          }
          HomePieceOfFurniture chair = participant.newPiece(CHAIR);
          home.addPieceOfFurniture(chair);
          return chair.getId();
        }));
      }
      session.awaitCalm();

      for (SessionHarness.Participant participant : session.participants()) {
        assertEquals(expected, new HashSet<>(ids(participant)), participant.name);
      }
      assertAllEqual(session.fingerprints());
    }
  }

  @Test
  void aMoveOfAPieceDeletedElsewhereIsRefusedAndTheMoverAligns() throws Exception {
    try (SessionHarness session = SessionHarness.start(2, host -> host.home.addPieceOfFurniture(host.newPiece(CHAIR)))) {
      CountDownLatch release = session.host().hold(home -> {});
      session.guest(1).edit(home -> home.deletePieceOfFurniture(home.getFurniture().get(0)));
      Thread.sleep(QUEUED_MS);
      session.guest(2).edit(home -> home.getFurniture().get(0).setX(99));
      Thread.sleep(QUEUED_MS);
      release.countDown();
      session.awaitCalm();

      for (SessionHarness.Participant participant : session.participants()) {
        assertEquals(Collections.emptyList(), ids(participant), participant.name);
      }
      assertAllEqual(session.fingerprints());
    }
  }

  @Test
  void aMoverIsToldOnceThatWhoDeletedThePieceItKeptMoving() throws Exception {
    try (SessionHarness session = SessionHarness.start(2, host -> host.home.addPieceOfFurniture(host.newPiece(CHAIR)))) {
      SessionHarness.Participant mover = session.guest(2);
      String id = mover.call(home -> home.getFurniture().get(0).getId());
      CountDownLatch release = session.host().hold(home -> {});
      session.guest(1).edit(home -> home.deletePieceOfFurniture(home.getFurniture().get(0)));
      Thread.sleep(QUEUED_MS);
      for (int x = 99; x < 102; x++) {
        float moved = x;
        mover.edit(home -> home.getFurniture().get(0).setX(moved));
        Thread.sleep(QUEUED_MS);
      }
      release.countDown();
      session.awaitCalm();

      assertEquals(Collections.singletonList("lost " + id + " " + session.guest(1).id()),
          mover.call(home -> new ArrayList<>(mover.conflicts)));
      assertEquals(Collections.nCopies(3, "refused " + mover.id() + " 1"),
          session.host().call(home -> new ArrayList<>(session.host().conflicts)));
    }
  }

  @Test
  void aDuplicateIdIsRefusedAndTheSenderReplacesItsDuplicate() throws Exception {
    try (SessionHarness session = SessionHarness.start(2, host -> {})) {
      CountDownLatch release = session.host().hold(home -> {});
      session.guest(1).edit(home -> {
        home.addPieceOfFurniture(pieceWithId(session.guest(1), "kept", 500, 0));
        home.addPieceOfFurniture(pieceWithId(session.guest(1), "moved", 500, 0));
      });
      Thread.sleep(QUEUED_MS);
      session.guest(2).edit(home -> {
        home.addPieceOfFurniture(pieceWithId(session.guest(2), "kept", 0, 500));
        home.addPieceOfFurniture(pieceWithId(session.guest(2), "moved", 0, 500));
      });
      Thread.sleep(QUEUED_MS);
      session.guest(2).edit(home -> home.getFurniture().get(1).setY(600));
      Thread.sleep(QUEUED_MS);
      release.countDown();
      session.awaitCalm();

      for (SessionHarness.Participant participant : session.participants()) {
        assertEquals(Arrays.asList("kept", "moved"), ids(participant), participant.name);
        HomePieceOfFurniture kept = participant.piece("kept");
        HomePieceOfFurniture moved = participant.piece("moved");
        assertEquals(500, kept.getX(), participant.name);
        assertEquals(0, kept.getY(), participant.name);
        assertEquals(0, moved.getX(), "the later move of the refused duplicate wins at " + participant.name);
        assertEquals(600, moved.getY(), participant.name);
      }
      assertAllEqual(session.fingerprints());
      assertEquals(Arrays.asList("duplicate kept", "duplicate moved"),
          session.guest(2).call(home -> new ArrayList<>(session.guest(2).conflicts)));
    }
  }

  @Test
  void aPieceDeletedAndAddedBackWithinOneBatchStaysEverywhere() throws Exception {
    String[] id = new String[1];
    try (SessionHarness session = SessionHarness.start(1, host -> {
      HomePieceOfFurniture chair = host.newPiece(CHAIR);
      host.home.addPieceOfFurniture(chair);
      id[0] = chair.getId();
    })) {
      session.guest(1).edit(home -> {
        HomePieceOfFurniture chair = home.getFurniture().get(0);
        home.deletePieceOfFurniture(chair);
        home.addPieceOfFurniture(chair);
        chair.setX(77);
      });
      session.awaitCalm();

      for (SessionHarness.Participant participant : session.participants()) {
        assertEquals(Collections.singletonList(id[0]), ids(participant), participant.name);
        assertEquals(77, participant.piece(id[0]).getX(), participant.name);
      }
      assertAllEqual(session.fingerprints());
    }
  }

  @Test
  void aPieceAddedBackWhileAnEarlierDeletionIsInFlightSurvives() throws Exception {
    try (SessionHarness session = SessionHarness.start(2, host -> host.home.addPieceOfFurniture(host.newPiece(CHAIR)))) {
      HomePieceOfFurniture chair = session.guest(1).call(home -> home.getFurniture().get(0));
      CountDownLatch releaseHost = session.host().hold(home -> {});
      session.guest(1).edit(home -> home.deletePieceOfFurniture(chair));
      Thread.sleep(QUEUED_MS);
      session.guest(2).edit(home -> home.deletePieceOfFurniture(home.getFurniture().get(0)));
      Thread.sleep(QUEUED_MS);
      CountDownLatch releaseGuest = session.guest(1).hold(home -> home.addPieceOfFurniture(chair));
      releaseHost.countDown();
      Thread.sleep(QUEUED_MS);
      releaseGuest.countDown();
      session.awaitCalm();

      for (SessionHarness.Participant participant : session.participants()) {
        assertEquals(Collections.singletonList(chair.getId()), ids(participant), participant.name);
      }
      assertAllEqual(session.fingerprints());
    }
  }

  private static HomePieceOfFurniture pieceWithId(SessionHarness.Participant participant, String id, float x, float y) {
    HomePieceOfFurniture piece = new HomePieceOfFurniture(id,
        participant.preferences.getFurnitureCatalog().getPieceOfFurnitureWithId(CHAIR));
    piece.setX(x);
    piece.setY(y);
    return piece;
  }

  private static List<String> ids(SessionHarness.Participant participant) throws Exception {
    return participant.call(home -> home.getFurniture().stream().map(HomePieceOfFurniture::getId)
        .collect(Collectors.toList()));
  }

  private static void assertAllEqual(List<String> fingerprints) {
    assertEquals(Collections.nCopies(fingerprints.size(), fingerprints.get(0)), fingerprints);
  }
}
