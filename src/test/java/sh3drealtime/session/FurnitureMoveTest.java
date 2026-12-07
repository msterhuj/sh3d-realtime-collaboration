package sh3drealtime.session;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static sh3drealtime.session.SessionHarness.CHAIR;

import com.eteks.sweethome3d.model.HomePieceOfFurniture;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;

class FurnitureMoveTest {
  @Test
  void aGuestWhoJoinsReceivesTheHostsFurniture() throws Exception {
    String[] id = new String[1];
    try (SessionHarness session = SessionHarness.start(1, host -> {
      HomePieceOfFurniture chair = host.newPiece(CHAIR);
      chair.setX(120);
      chair.setY(-35);
      chair.setAngle(1.5f);
      host.home.addPieceOfFurniture(chair);
      id[0] = chair.getId();
    })) {
      HomePieceOfFurniture received = session.guest(1).piece(id[0]);
      assertEquals(CHAIR, received.getCatalogId());
      assertEquals(120, received.getX());
      assertEquals(-35, received.getY());
      assertEquals(1.5f, received.getAngle());
      assertAllEqual(session.fingerprints());
    }
  }

  @Test
  void aPieceMovedByAGuestMovesAtEveryoneWithoutEcho() throws Exception {
    String[] id = new String[1];
    try (SessionHarness session = SessionHarness.start(2, host -> {
      HomePieceOfFurniture chair = host.newPiece(CHAIR);
      host.home.addPieceOfFurniture(chair);
      id[0] = chair.getId();
    })) {
      long seqBefore = session.hostSeq();

      session.guest(1).edit(home -> {
        HomePieceOfFurniture chair = home.getFurniture().get(0);
        chair.setX(250);
        chair.setY(80);
        chair.setAngle(7f);
      });
      session.awaitCalm();

      assertEquals(seqBefore + 1, session.hostSeq(), "one batch, no echo");
      for (SessionHarness.Participant participant : session.participants()) {
        HomePieceOfFurniture chair = participant.piece(id[0]);
        assertEquals(250, chair.getX(), participant.name);
        assertEquals(80, chair.getY(), participant.name);
        assertEquals(7f - (float) (2 * Math.PI), chair.getAngle(), 1e-5, participant.name);
      }
      assertAllEqual(session.fingerprints());
    }
  }

  @Test
  void threeParticipantsDraggingTheSamePieceConvergeWithoutLooping() throws Exception {
    try (SessionHarness session = SessionHarness.start(2, host -> {
      host.home.addPieceOfFurniture(host.newPiece(CHAIR));
      HomePieceOfFurniture untouched = host.newPiece(CHAIR);
      untouched.setX(300);
      untouched.setY(310);
      host.home.addPieceOfFurniture(untouched);
    })) {
      List<SessionHarness.Participant> participants = session.participants();
      Random random = new Random(42);
      for (int i = 0; i < 300; i++) {
        float step = random.nextFloat() * 10 - 5;
        float turn = random.nextFloat();
        participants.get(random.nextInt(participants.size())).edit(home -> {
          HomePieceOfFurniture chair = home.getFurniture().get(0);
          chair.setX(chair.getX() + step);
          chair.setY(chair.getY() - step);
          chair.setAngle(chair.getAngle() + turn);
        });
        Thread.sleep(random.nextInt(10));
      }
      session.awaitCalm();
      long seq = session.hostSeq();
      Thread.sleep(10 * Protocol.FLUSH_MS);

      assertEquals(seq, session.hostSeq(), "no batch once calm");
      assertAllEqual(session.fingerprints());
      for (SessionHarness.Participant participant : participants) {
        HomePieceOfFurniture untouched = participant.call(home -> home.getFurniture().get(1));
        assertEquals(300, untouched.getX(), participant.name);
        assertEquals(310, untouched.getY(), participant.name);
      }
    }
  }

  @Test
  void sh3dCascadesOfAnAppliedBatchAreNotSentBack() throws Exception {
    try (SessionHarness session = SessionHarness.start(2, host -> {
      host.home.addPieceOfFurniture(host.newPiece(CHAIR));
      host.home.addPieceOfFurniture(host.newPiece(CHAIR));
    })) {
      for (SessionHarness.Participant participant : session.participants()) {
        participant.edit(home -> {
          HomePieceOfFurniture leader = home.getFurniture().get(0);
          HomePieceOfFurniture follower = home.getFurniture().get(1);
          leader.addPropertyChangeListener(event -> follower.setX(leader.getX() + 100));
        });
      }
      long seqBefore = session.hostSeq();

      session.guest(1).edit(home -> home.getFurniture().get(0).setX(30));
      session.awaitCalm();

      assertEquals(seqBefore + 1, session.hostSeq(), "only the guest's batch");
      for (SessionHarness.Participant participant : session.participants()) {
        assertEquals(130, participant.call(home -> home.getFurniture().get(1)).getX(), participant.name);
      }
      assertAllEqual(session.fingerprints());
    }
  }

  @Test
  void aGuestJoiningDuringADragCatchesUpWithTheBatchesThatFollowTheState() throws Exception {
    try (SessionHarness session = SessionHarness.start(1, host -> host.home.addPieceOfFurniture(host.newPiece(CHAIR)))) {
      AtomicBoolean dragging = new AtomicBoolean(true);
      Thread drag = new Thread(() -> {
        try {
          for (int i = 1; dragging.get(); i++) {
            float x = i;
            session.host().edit(home -> home.getFurniture().get(0).setX(x));
            session.guest(1).edit(home -> home.getFurniture().get(0).setY(-x));
            Thread.sleep(2);
          }
        } catch (Exception e) {
          throw new IllegalStateException(e);
        }
      });
      drag.start();
      Thread.sleep(100);
      session.join();
      Thread.sleep(100);
      dragging.set(false);
      drag.join();
      session.awaitCalm();

      assertAllEqual(session.fingerprints());
      HomePieceOfFurniture hostChair = session.host().call(home -> home.getFurniture().get(0));
      HomePieceOfFurniture lateChair = session.guest(2).call(home -> home.getFurniture().get(0));
      assertEquals(hostChair.getX(), lateChair.getX());
      assertEquals(hostChair.getY(), lateChair.getY());
    }
  }

  private static void assertAllEqual(List<String> fingerprints) {
    assertEquals(Collections.nCopies(fingerprints.size(), fingerprints.get(0)), fingerprints);
  }
}
