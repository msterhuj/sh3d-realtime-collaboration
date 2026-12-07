package sh3drealtime.session;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static sh3drealtime.session.SessionHarness.CHAIR;

import com.eteks.sweethome3d.model.Home;
import com.eteks.sweethome3d.model.HomeFurnitureGroup;
import com.eteks.sweethome3d.model.HomePieceOfFurniture;
import com.eteks.sweethome3d.model.Level;
import com.eteks.sweethome3d.model.Selectable;
import com.eteks.sweethome3d.model.Wall;
import com.eteks.sweethome3d.viewcontroller.FurnitureController;
import com.eteks.sweethome3d.viewcontroller.HomeFurnitureController;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import org.junit.jupiter.api.Test;
import sh3drealtime.sync.UndoOutcome;
import sh3drealtime.sync.UndoOutcome.Effect;

class UndoTest {
  @Test
  void anUndoLeavesAValueAnotherWroteSince() throws Exception {
    try (SessionHarness session = SessionHarness.start(1, host -> host.home.addPieceOfFurniture(host.newPiece(CHAIR)))) {
      SessionHarness.Participant guest = session.guest(1);
      guest.edit(home -> move(guest, home.getFurniture(), 100));
      session.awaitCalm();
      session.host().edit(home -> home.getFurniture().get(0).setX(300));
      session.awaitCalm();

      UndoOutcome outcome = guest.undo();
      session.awaitCalm();

      assertEquals(Effect.NONE, outcome.effect);
      HomePieceOfFurniture hostChair = session.host().call(home -> home.getFurniture().get(0));
      assertEquals(Collections.singletonMap(guest.piece(hostChair.getId()), Host.ID), outcome.keptByOthers);
      for (SessionHarness.Participant participant : session.participants()) {
        assertEquals(300, firstPiece(participant).getX(), participant.name);
      }
      assertAllEqual(session);
    }
  }

  @Test
  void undoingTheMoveOfAPieceDeletedElsewhereHasNoEffectAndNamesWhoDeletedIt() throws Exception {
    try (SessionHarness session = SessionHarness.start(2, host -> host.home.addPieceOfFurniture(host.newPiece(CHAIR)))) {
      SessionHarness.Participant mover = session.guest(1);
      SessionHarness.Participant deleter = session.guest(2);
      HomePieceOfFurniture moved = firstPiece(mover);
      mover.edit(home -> move(mover, home.getFurniture(), 100));
      session.awaitCalm();
      deleter.edit(home -> home.deletePieceOfFurniture(home.getFurniture().get(0)));
      session.awaitCalm();
      long seq = session.hostSeq();

      UndoOutcome outcome = mover.undo();
      session.awaitCalm();

      assertEquals(Effect.NONE, outcome.effect);
      assertEquals(Collections.singletonMap(moved, deleter.id()), outcome.keptByOthers);
      assertEquals(seq, session.hostSeq(), "nothing sent");
      for (SessionHarness.Participant participant : session.participants()) {
        assertTrue(participant.<Boolean>call(home -> home.getFurniture().isEmpty()), participant.name);
      }
      assertAllEqual(session);
    }
  }

  @Test
  void undoingTheDeletionOfAWallLeavesTheEndOfANeighbourMovedSince() throws Exception {
    String[] ids = new String[2];
    try (SessionHarness session = SessionHarness.start(1, host -> {
      Wall wall = new Wall(0, 0, 100, 0, 10, 250);
      Wall neighbour = new Wall(100, 0, 100, 100, 10, 250);
      host.home.addWall(wall);
      host.home.addWall(neighbour);
      wall.setWallAtEnd(neighbour);
      neighbour.setWallAtStart(wall);
      ids[0] = wall.getId();
      ids[1] = neighbour.getId();
    })) {
      SessionHarness.Participant guest = session.guest(1);
      guest.edit(home -> guest.plan().deleteItems(Collections.singletonList(wall(home, ids[0]))));
      session.awaitCalm();
      session.host().edit(home -> wall(home, ids[1]).setYStart(20));
      session.awaitCalm();

      UndoOutcome outcome = guest.undo();
      session.awaitCalm();

      assertEquals(Effect.PARTIAL, outcome.effect);
      assertEquals(Collections.singletonMap(guest.<Wall>call(home -> wall(home, ids[1])), Host.ID),
          outcome.keptByOthers);
      for (SessionHarness.Participant participant : session.participants()) {
        participant.edit(home -> {
          Wall wall = wall(home, ids[0]);
          Wall neighbour = wall(home, ids[1]);
          assertEquals(100, wall.getXEnd(), participant.name);
          assertEquals(0, wall.getYEnd(), participant.name);
          // Restoring the neighbour's free end detaches the wall, whose end it no longer meets.
          assertEquals(null, wall.getWallAtEnd(), participant.name);
          assertEquals(20, neighbour.getYStart(), participant.name);
          assertEquals(null, neighbour.getWallAtStart(), participant.name);
        });
      }
      assertAllEqual(session);
    }
  }

  @Test
  void undoingTheAdditionOfALevelAnotherFilledKeepsItWithWhatItHolds() throws Exception {
    try (SessionHarness session = SessionHarness.start(2, host -> {
      Level level = new Level("0", 0, 12, 250);
      host.home.addLevel(level);
      host.home.setSelectedLevel(level);
    })) {
      SessionHarness.Participant adder = session.guest(1);
      SessionHarness.Participant filler = session.guest(2);
      adder.edit(home -> adder.plan().addLevel());
      session.awaitCalm();
      String[] ids = new String[2];
      filler.edit(home -> {
        Level added = home.getLevels().get(1);
        Wall wall = new Wall(0, 0, 100, 0, 10, 250);
        home.addWall(wall);
        wall.setLevel(added);
        ids[0] = added.getId();
        ids[1] = wall.getId();
      });
      session.awaitCalm();

      UndoOutcome outcome = adder.undo();
      session.awaitCalm();

      assertEquals(Effect.NONE, outcome.effect);
      assertEquals(Collections.singleton(filler.id()), new HashSet<>(outcome.keptByOthers.values()));
      for (SessionHarness.Participant participant : session.participants()) {
        participant.edit(home -> {
          assertEquals(2, home.getLevels().size(), participant.name);
          assertEquals(ids[0], home.getLevels().get(1).getId(), participant.name);
          assertEquals(ids[0], wall(home, ids[1]).getLevel().getId(), participant.name);
        });
      }
      assertAllEqual(session);
    }
  }

  @Test
  void undoingAnEditWindowRestoresOnlyWhatNoOneWroteSince() throws Exception {
    try (SessionHarness session = SessionHarness.start(1, host -> {
      HomePieceOfFurniture chair = host.newPiece(CHAIR);
      chair.setName("Chair");
      host.home.addPieceOfFurniture(chair);
    })) {
      SessionHarness.Participant guest = session.guest(1);
      guest.edit(home -> {
        home.setSelectedItems(home.getFurniture());
        HomeFurnitureController window = guest.furnitureWindow();
        window.setName("Desk");
        window.modifyFurniture();
      });
      session.awaitCalm();
      session.host().edit(home -> home.getFurniture().get(0).setWidth(120));
      session.awaitCalm();

      UndoOutcome outcome = guest.undo();
      session.awaitCalm();

      assertEquals(Effect.PARTIAL, outcome.effect);
      assertEquals(Collections.singletonMap(firstPiece(guest), Host.ID), outcome.keptByOthers);
      for (SessionHarness.Participant participant : session.participants()) {
        assertEquals("Chair", firstPiece(participant).getName(), participant.name);
        assertEquals(120, firstPiece(participant).getWidth(), participant.name);
      }
      assertAllEqual(session);
    }
  }

  @Test
  void undoingOwnDeletionBringsTheObjectBackWithItsIdAndRedoingDeletesItAgain() throws Exception {
    try (SessionHarness session = SessionHarness.start(1, host -> host.home.addPieceOfFurniture(host.newPiece(CHAIR)))) {
      SessionHarness.Participant host = session.host();
      String id = firstPiece(host).getId();
      host.edit(home -> {
        home.setSelectedItems(home.getFurniture());
        host.furniture().deleteSelection();
      });
      session.awaitCalm();

      UndoOutcome undone = host.undo();
      session.awaitCalm();

      assertEquals(Effect.COMPLETE, undone.effect);
      assertTrue(undone.keptByOthers.isEmpty());
      for (SessionHarness.Participant participant : session.participants()) {
        assertEquals(id, firstPiece(participant).getId(), participant.name);
      }
      assertAllEqual(session);

      UndoOutcome redone = host.redo();
      session.awaitCalm();

      assertEquals(Effect.COMPLETE, redone.effect);
      for (SessionHarness.Participant participant : session.participants()) {
        assertTrue(participant.<Boolean>call(home -> home.getFurniture().isEmpty()), participant.name);
      }
      assertAllEqual(session);
    }
  }

  @Test
  void redoingTheAdditionOfAPieceDeletedElsewhereDoesNotBringItBack() throws Exception {
    try (SessionHarness session = SessionHarness.start(2, host -> {})) {
      SessionHarness.Participant adder = session.guest(1);
      SessionHarness.Participant deleter = session.guest(2);
      HomePieceOfFurniture added = adder.call(home -> {
        HomePieceOfFurniture piece = adder.newPiece(CHAIR);
        adder.furniture().addFurniture(Collections.singletonList(piece));
        return piece;
      });
      session.awaitCalm();
      deleter.edit(home -> home.deletePieceOfFurniture(home.getFurniture().get(0)));
      session.awaitCalm();
      assertEquals(Effect.NONE, adder.undo().effect);
      session.awaitCalm();

      UndoOutcome outcome = adder.redo();
      session.awaitCalm();

      assertEquals(Effect.NONE, outcome.effect);
      assertEquals(Collections.singletonMap(added, deleter.id()), outcome.keptByOthers);
      for (SessionHarness.Participant participant : session.participants()) {
        assertTrue(participant.<Boolean>call(home -> home.getFurniture().isEmpty()), participant.name);
      }
      assertAllEqual(session);
    }
  }

  @Test
  void undoingADeletionOnALevelDeletedElsewhereRemovesTheObjectAgain() throws Exception {
    try (SessionHarness session = SessionHarness.start(1, host -> {
      host.home.addLevel(new Level("0", 0, 12, 250));
      Level upper = new Level("1", 262, 12, 250);
      host.home.addLevel(upper);
      host.home.setSelectedLevel(upper);
      host.home.addPieceOfFurniture(host.newPiece(CHAIR));
    })) {
      SessionHarness.Participant guest = session.guest(1);
      HomePieceOfFurniture deleted = firstPiece(guest);
      guest.edit(home -> {
        home.setSelectedItems(home.getFurniture());
        guest.furniture().deleteSelection();
      });
      session.awaitCalm();
      session.host().edit(home -> home.deleteLevel(home.getLevels().get(1)));
      session.awaitCalm();

      UndoOutcome outcome = guest.undo();
      session.awaitCalm();

      assertEquals(Effect.NONE, outcome.effect);
      assertEquals(Collections.singletonMap(deleted, Host.ID), outcome.keptByOthers);
      for (SessionHarness.Participant participant : session.participants()) {
        assertTrue(participant.<Boolean>call(home -> home.getFurniture().isEmpty()), participant.name);
      }
      assertAllEqual(session);
    }
  }

  @Test
  void undoingADeletionOfAWallJoinedToOneDeletedElsewhereLeavesItsEndFree() throws Exception {
    String[] ids = new String[2];
    try (SessionHarness session = SessionHarness.start(1, host -> {
      Wall wall = new Wall(0, 0, 100, 0, 10, 250);
      Wall neighbour = new Wall(100, 0, 100, 100, 10, 250);
      host.home.addWall(wall);
      host.home.addWall(neighbour);
      wall.setWallAtEnd(neighbour);
      neighbour.setWallAtStart(wall);
      ids[0] = wall.getId();
      ids[1] = neighbour.getId();
    })) {
      SessionHarness.Participant guest = session.guest(1);
      guest.edit(home -> guest.plan().deleteItems(Collections.singletonList(wall(home, ids[0]))));
      session.awaitCalm();
      session.host().edit(home -> home.deleteWall(wall(home, ids[1])));
      session.awaitCalm();

      UndoOutcome outcome = guest.undo();
      session.awaitCalm();

      assertEquals(Effect.PARTIAL, outcome.effect);
      // The wall, and the deleted neighbour the undo joined it to.
      assertEquals(2, outcome.keptByOthers.size());
      assertEquals(Host.ID, outcome.keptByOthers.get(guest.<Wall>call(home -> wall(home, ids[0]))));
      assertEquals(Collections.singleton(Host.ID), new HashSet<>(outcome.keptByOthers.values()));
      for (SessionHarness.Participant participant : session.participants()) {
        participant.edit(home -> {
          assertEquals(1, home.getWalls().size(), participant.name);
          assertEquals(null, wall(home, ids[0]).getWallAtEnd(), participant.name);
        });
      }
      assertAllEqual(session);
    }
  }

  @Test
  void afterAReconnectionEarlierActionsCanNoLongerBeUndone() throws Exception {
    try (SessionHarness session = SessionHarness.start(0, host -> host.home.addPieceOfFurniture(host.newPiece(CHAIR)))) {
      SessionHarness.Participant guest = session.joinThroughLink();
      session.awaitCalm();
      guest.edit(home -> move(guest, home.getFurniture(), 100));
      session.awaitCalm();
      float moved = firstPiece(guest).getX();
      guest.link.down();
      guest.awaitEvents(2);
      guest.link.up();
      assertEquals("reconnected", guest.awaitEvents(3).get(2));
      session.awaitCalm();

      UndoOutcome outcome = guest.undo();
      session.awaitCalm();

      assertEquals(Effect.NONE, outcome.effect);
      assertEquals(Collections.singletonMap(firstPiece(guest), UndoOutcome.UNKNOWN_AUTHOR), outcome.keptByOthers);
      for (SessionHarness.Participant participant : session.participants()) {
        assertEquals(moved, firstPiece(participant).getX(), participant.name);
      }
      assertAllEqual(session);
    }
  }

  @Test
  void anUndoWhileReconnectingIsMergedWithTheRest() throws Exception {
    try (SessionHarness session = SessionHarness.start(0, host -> host.home.addPieceOfFurniture(host.newPiece(CHAIR)))) {
      SessionHarness.Participant guest = session.joinThroughLink();
      session.awaitCalm();
      float before = firstPiece(guest).getX();
      guest.link.down();
      guest.awaitEvents(2);
      guest.edit(home -> move(guest, home.getFurniture(), 100));
      guest.edit(home -> move(guest, home.getFurniture(), 50));

      UndoOutcome outcome = guest.undo();
      guest.link.up();
      assertEquals("reconnected", guest.awaitEvents(3).get(2));
      session.awaitCalm();

      assertEquals(Effect.COMPLETE, outcome.effect);
      for (SessionHarness.Participant participant : session.participants()) {
        assertEquals(before + 100, firstPiece(participant).getX(), participant.name);
      }
      assertAllEqual(session);
    }
  }

  @Test
  void undoingAGroupingLeavesInItsGroupAPieceAnotherMovedThereSince() throws Exception {
    try (SessionHarness session = SessionHarness.start(1, host -> {
      List<HomePieceOfFurniture> chairs = FurnitureGroupTest.addChairs(host, "h1", "h2");
      host.home.deletePieceOfFurniture(chairs.get(0));
      host.home.deletePieceOfFurniture(chairs.get(1));
      host.home.addPieceOfFurniture(new HomeFurnitureGroup("H", chairs, 0, false, "H"));
    })) {
      SessionHarness.Participant alice = session.guest(1);
      alice.edit(home -> {
        home.addPieceOfFurniture(new HomePieceOfFurniture("a", alice.newPiece(CHAIR)));
        home.addPieceOfFurniture(new HomePieceOfFurniture("b", alice.newPiece(CHAIR)));
      });
      session.awaitCalm();
      alice.edit(home -> {
        FurnitureController furniture = alice.furniture();
        furniture.setSelectedFurniture(Arrays.asList(alice.piece(home, "a"), alice.piece(home, "b")));
        furniture.groupSelectedFurniture();
      });
      session.awaitCalm();
      SessionHarness.Participant bob = session.host();
      bob.edit(home -> {
        FurnitureController furniture = bob.furniture();
        furniture.setSelectedFurniture(Collections.singletonList(bob.piece(home, "a")));
        furniture.moveSelectedFurnitureBefore(bob.piece(home, "h1"));
      });
      session.awaitCalm();
      assertTrue(FurnitureGroupTest.structure(alice).contains("(a,h1,h2)"), FurnitureGroupTest.structure(alice));

      UndoOutcome outcome = alice.undo();
      session.awaitCalm();

      assertEquals(Effect.PARTIAL, outcome.effect);
      assertEquals(Collections.singletonMap(alice.piece("a"), Host.ID), outcome.keptByOthers);
      for (SessionHarness.Participant participant : session.participants()) {
        assertEquals(Arrays.asList("(a,h1,h2)", "b"), sorted(FurnitureGroupTest.structure(participant)),
            participant.name);
      }
      assertAllEqual(session);
    }
  }

  private static List<String> sorted(String structure) {
    List<String> top = new ArrayList<>(Arrays.asList(structure.split(",(?![^(]*\\))")));
    Collections.sort(top);
    return top;
  }

  private static Wall wall(Home home, String id) {
    return home.getWalls().stream().filter(wall -> wall.getId().equals(id)).findFirst().orElse(null);
  }

  /** As dragging the items in the plan, undoably. */
  private static void move(SessionHarness.Participant participant, List<? extends Selectable> items, float dx) {
    participant.home.setSelectedItems(items);
    participant.plan().moveSelection(dx, 0);
  }

  private static HomePieceOfFurniture firstPiece(SessionHarness.Participant participant) throws Exception {
    return participant.call(home -> home.getFurniture().get(0));
  }

  private static void assertAllEqual(SessionHarness session) throws Exception {
    assertEquals(1, session.fingerprints().stream().distinct().count(), "fingerprints");
  }
}
