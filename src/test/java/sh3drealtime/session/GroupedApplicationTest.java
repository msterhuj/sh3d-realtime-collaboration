package sh3drealtime.session;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static sh3drealtime.session.SessionHarness.CHAIR;

import com.eteks.sweethome3d.model.HomePieceOfFurniture;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import org.junit.jupiter.api.Test;

class GroupedApplicationTest {
  private static final int PIECES = 300;
  /** Per property change at the slowed participant: 2 changes per piece moved, 120 ms per batch, 4 times the flush. */
  private static final long CHANGE_COST_NS = 200_000;
  private static final long MOVE_MS = 2_000;
  /** Applying the batches one by one would leave the slowed receiver about 5 s behind. */
  private static final long CATCH_UP_MS = 1_500;
  /** A new piece is placed at (width / 2, depth / 2). */
  private static final float CHAIR_HALF_WIDTH = 20;
  /** Long enough for a participant's next flush to reach a held executor's queue. */
  private static final long QUEUED_MS = 150;

  @Test
  void aSlowGuestKeepsUpWithAMassMoveByTheHost() throws Exception {
    try (SessionHarness session = SessionHarness.start(1, GroupedApplicationTest::addPieces)) {
      assertKeepsUp(session, session.host(), session.guest(1));
    }
  }

  @Test
  void aSlowHostKeepsUpWithAMassMoveByAGuest() throws Exception {
    try (SessionHarness session = SessionHarness.start(2, GroupedApplicationTest::addPieces)) {
      assertKeepsUp(session, session.guest(1), session.host());
    }
  }

  @Test
  void creationsAndDeletionsQueuedTogetherKeepTheirMeaning() throws Exception {
    String[] kept = new String[1];
    try (SessionHarness session = SessionHarness.start(2, host -> {
      HomePieceOfFurniture chair = host.newPiece(CHAIR);
      host.home.addPieceOfFurniture(chair);
      kept[0] = chair.getId();
    })) {
      SessionHarness.Participant sender = session.guest(2);
      CountDownLatch releaseHost = session.host().hold(home -> {});
      CountDownLatch releaseGuest = session.guest(1).hold(home -> {});
      HomePieceOfFurniture added = sender.call(home -> {
        HomePieceOfFurniture chair = sender.newPiece(CHAIR);
        home.addPieceOfFurniture(chair);
        return chair;
      });
      Thread.sleep(QUEUED_MS);
      sender.edit(home -> added.setX(321));
      Thread.sleep(QUEUED_MS);
      HomePieceOfFurniture undone = sender.call(home -> {
        HomePieceOfFurniture chair = home.getFurniture().get(0);
        home.deletePieceOfFurniture(chair);
        return chair;
      });
      Thread.sleep(QUEUED_MS);
      sender.edit(home -> home.addPieceOfFurniture(undone));
      Thread.sleep(QUEUED_MS);
      releaseHost.countDown();
      Thread.sleep(QUEUED_MS);
      releaseGuest.countDown();
      session.awaitCalm();

      for (SessionHarness.Participant participant : session.participants()) {
        assertEquals(2, participant.call(home -> home.getFurniture()).size(), participant.name);
        assertEquals(321, participant.piece(added.getId()).getX(), participant.name);
        assertNotNull(participant.piece(kept[0]), participant.name);
      }
      assertAllEqual(session.fingerprints());
    }
  }

  @Test
  void aRemoteWriteOrderedAfterOwnAcknowledgementWinsWhenQueuedTogether() throws Exception {
    try (SessionHarness session = SessionHarness.start(2, host -> host.home.addPieceOfFurniture(host.newPiece(CHAIR)))) {
      CountDownLatch releaseHost = session.host().hold(home -> {});
      session.guest(2).edit(home -> home.getFurniture().get(0).setX(5));
      Thread.sleep(QUEUED_MS);
      session.guest(1).edit(home -> home.getFurniture().get(0).setX(10));
      Thread.sleep(QUEUED_MS);
      CountDownLatch releaseGuest = session.guest(1).hold(home -> {});
      releaseHost.countDown();
      Thread.sleep(QUEUED_MS);
      session.guest(2).edit(home -> home.getFurniture().get(0).setX(7));
      Thread.sleep(QUEUED_MS);
      releaseGuest.countDown();
      session.awaitCalm();

      for (SessionHarness.Participant participant : session.participants()) {
        assertEquals(7, participant.call(home -> home.getFurniture().get(0)).getX(), participant.name);
      }
      assertAllEqual(session.fingerprints());
    }
  }

  private static void addPieces(SessionHarness.Participant host) {
    for (int i = 0; i < PIECES; i++) {
      host.home.addPieceOfFurniture(host.newPiece(CHAIR));
    }
  }

  private static void assertKeepsUp(SessionHarness session, SessionHarness.Participant mover,
      SessionHarness.Participant slowed) throws Exception {
    slowed.edit(home -> {
      for (HomePieceOfFurniture piece : home.getFurniture()) {
        piece.addPropertyChangeListener(event -> {
          long end = System.nanoTime() + CHANGE_COST_NS;
          while (System.nanoTime() < end) {
            Thread.onSpinWait();
          }
        });
      }
    });
    long end = System.currentTimeMillis() + MOVE_MS;
    int steps = 0;
    while (System.currentTimeMillis() < end) {
      mover.edit(home -> {
        for (HomePieceOfFurniture piece : home.getFurniture()) {
          piece.setX(piece.getX() + 1);
          piece.setY(piece.getY() + 1);
        }
      });
      steps++;
      Thread.sleep(Protocol.FLUSH_MS);
    }
    long stopped = System.nanoTime();
    session.awaitCalm();
    long catchUpMs = (System.nanoTime() - stopped) / 1_000_000;

    assertTrue(catchUpMs < CATCH_UP_MS, "caught up in " + catchUpMs + " ms");
    float expected = mover.call(home -> home.getFurniture().get(0).getX());
    assertEquals(steps + CHAIR_HALF_WIDTH, expected);
    for (SessionHarness.Participant participant : session.participants()) {
      List<HomePieceOfFurniture> furniture = participant.call(home -> home.getFurniture());
      assertEquals(PIECES, furniture.size(), participant.name);
      assertEquals(expected, furniture.get(PIECES - 1).getX(), participant.name);
    }
    assertAllEqual(session.fingerprints());
  }

  private static void assertAllEqual(List<String> fingerprints) {
    assertEquals(Collections.nCopies(fingerprints.size(), fingerprints.get(0)), fingerprints);
  }
}
