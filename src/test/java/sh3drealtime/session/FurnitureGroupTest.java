package sh3drealtime.session;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static sh3drealtime.session.SessionHarness.CHAIR;

import com.eteks.sweethome3d.model.Home;
import com.eteks.sweethome3d.model.HomeFurnitureGroup;
import com.eteks.sweethome3d.model.HomePieceOfFurniture;
import com.eteks.sweethome3d.viewcontroller.FurnitureController;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import javax.swing.undo.UndoableEditSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class FurnitureGroupTest {
  /** Long enough for a participant's next flush to reach a held executor's queue. */
  private static final long QUEUED_MS = 150;

  @Test
  void aHomeWithNestedGroupsOpensAndReachesAGuestWhoJoins() throws Exception {
    try (SessionHarness session = SessionHarness.start(1, host -> {
      List<HomePieceOfFurniture> pieces = addChairs(host, "a", "b", "c", "d");
      HomeFurnitureGroup inner = new HomeFurnitureGroup("inner", pieces.subList(0, 2), 0.3f, false, "Inner");
      HomeFurnitureGroup outer = new HomeFurnitureGroup("outer", Arrays.asList(inner, pieces.get(2)), 0, true, "Outer");
      for (HomePieceOfFurniture piece : pieces.subList(0, 3)) {
        host.home.deletePieceOfFurniture(piece);
      }
      host.home.addPieceOfFurniture(outer, 0);
      pieces.get(1).setVisible(false);
      outer.setPrice(new BigDecimal("99"));
      outer.setProperty("note", "kept");
    })) {
      SessionHarness.Participant guest = session.guest(1);
      assertEquals("((a,b),c),d", structure(guest));
      HomePieceOfFurniture outer = guest.piece("outer");
      assertEquals("Outer", outer.getName());
      assertTrue(outer.isModelMirrored());
      assertEquals(new BigDecimal("99"), outer.getPrice());
      assertEquals("kept", outer.getProperty("note"));
      assertEquals(0.3f, guest.piece("inner").getAngle());
      assertFalse(guest.piece("b").isVisible());
      assertTrue(guest.piece("a").isVisible());
      assertSame(session.host(), guest, "a", "b", "c");
      assertAllEqual(session.fingerprints());
    }
  }

  @Test
  void groupingThenUngroupingByGuestsReachesEveryone() throws Exception {
    try (SessionHarness session = SessionHarness.start(2, host -> addChairs(host, "a", "b", "c"))) {
      session.guest(1).edit(home -> group(session.guest(1), home, "a", "b"));
      session.awaitCalm();

      String grouped = session.host().call(home -> home.getFurniture().get(0).getId());
      for (SessionHarness.Participant participant : session.participants()) {
        assertEquals("(a,b),c", structure(participant), participant.name);
        assertEquals(grouped, participant.call(home -> home.getFurniture().get(0).getId()), participant.name);
        assertSame(session.guest(1), participant, grouped, "a", "b");
      }
      assertAllEqual(session.fingerprints());

      session.guest(2).edit(home -> ungroup(session.guest(2), home, grouped));
      session.awaitCalm();

      for (SessionHarness.Participant participant : session.participants()) {
        assertEquals("a,b,c", structure(participant), participant.name);
        assertNull(participant.piece(grouped), participant.name);
        assertSame(session.guest(2), participant, "a", "b");
      }
      assertAllEqual(session.fingerprints());
    }
  }

  @Test
  void nestedGroupsAreGroupedAndUngroupedEverywhere() throws Exception {
    try (SessionHarness session = SessionHarness.start(2, host -> addChairs(host, "a", "b", "c", "d"))) {
      // Both groupings in one batch: the outer group's creation takes the inner one created just before.
      session.guest(1).edit(home -> {
        group(session.guest(1), home, "a", "b");
        group(session.guest(1), home, home.getFurniture().get(0).getId(), "c");
      });
      session.awaitCalm();

      for (SessionHarness.Participant participant : session.participants()) {
        assertEquals("((a,b),c),d", structure(participant), participant.name);
      }
      assertAllEqual(session.fingerprints());

      String outer = session.host().call(home -> home.getFurniture().get(0).getId());
      session.guest(2).edit(home -> ungroup(session.guest(2), home, outer));
      session.awaitCalm();

      for (SessionHarness.Participant participant : session.participants()) {
        assertEquals("(a,b),c,d", structure(participant), participant.name);
        assertSame(session.guest(2), participant, "a", "b", "c");
      }
      assertAllEqual(session.fingerprints());
    }
  }

  @Test
  void reorderingReachesEveryone() throws Exception {
    try (SessionHarness session = SessionHarness.start(1, host -> addChairs(host, "a", "b", "c", "d"))) {
      session.guest(1).edit(home -> {
        FurnitureController controller = controller(session.guest(1), home);
        controller.setSelectedFurniture(pieces(home, "c", "d"));
        controller.moveSelectedFurnitureBefore(pieces(home, "a").get(0));
      });
      session.awaitCalm();

      for (SessionHarness.Participant participant : session.participants()) {
        assertEquals("c,d,a,b", structure(participant), participant.name);
      }
      assertAllEqual(session.fingerprints());
    }
  }

  @Test
  void rotatingResizingAndMirroringAGroupMovesItsChildrenEverywhere() throws Exception {
    try (SessionHarness session = SessionHarness.start(2, FurnitureGroupTest::addGroup)) {
      session.guest(1).edit(home -> {
        HomeFurnitureGroup group = (HomeFurnitureGroup) home.getFurniture().get(0);
        group.setAngle(1);
        group.setWidth(group.getWidth() * 2);
        group.setHeight(group.getHeight() * 1.5f);
        group.setModelMirrored(true);
      });
      session.awaitCalm();

      for (SessionHarness.Participant participant : session.participants()) {
        HomePieceOfFurniture group = participant.piece("group");
        assertEquals(1, group.getAngle(), participant.name);
        assertTrue(group.isModelMirrored(), participant.name);
        assertSame(session.guest(1), participant, "a", "b");
      }
      assertAllEqual(session.fingerprints());
    }
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void groupingConcurrentWithAMoveOfAChildKeepsBoth(boolean groupedFirst) throws Exception {
    try (SessionHarness session = SessionHarness.start(2, host -> addChairs(host, "a", "b", "c"))) {
      concurrently(session,
          home -> group(session.guest(1), home, "a", "b"),
          home -> pieces(home, "a").get(0).setX(500),
          groupedFirst);

      for (SessionHarness.Participant participant : session.participants()) {
        assertEquals("(a,b),c", structure(participant), participant.name);
        assertEquals(500, participant.piece("a").getX(), participant.name);
        assertSame(session.host(), participant, "a", "b");
      }
      assertAllEqual(session.fingerprints());
    }
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void ungroupingConcurrentWithAMoveOfAChildKeepsBoth(boolean ungroupedFirst) throws Exception {
    try (SessionHarness session = SessionHarness.start(2, FurnitureGroupTest::addGroup)) {
      concurrently(session,
          home -> ungroup(session.guest(1), home, "group"),
          home -> pieces(home, "a").get(0).setX(500),
          ungroupedFirst);

      for (SessionHarness.Participant participant : session.participants()) {
        assertEquals("a,b,c", structure(participant), participant.name);
        assertEquals(500, participant.piece("a").getX(), participant.name);
        assertSame(session.host(), participant, "a", "b");
      }
      assertAllEqual(session.fingerprints());
    }
  }

  @Test
  void aMoveIntoAGroupDeletedMeanwhileIsRefused() throws Exception {
    try (SessionHarness session = SessionHarness.start(2, FurnitureGroupTest::addGroup)) {
      concurrently(session,
          home -> home.deletePieceOfFurniture(pieces(home, "group").get(0)),
          home -> {
            HomePieceOfFurniture c = pieces(home, "c").get(0);
            home.deletePieceOfFurniture(c);
            home.addPieceOfFurnitureToGroup(c, (HomeFurnitureGroup) pieces(home, "group").get(0), 0);
          },
          true);

      for (SessionHarness.Participant participant : session.participants()) {
        assertEquals("c", structure(participant), participant.name);
      }
      assertAllEqual(session.fingerprints());
    }
  }

  @Test
  void aGroupEmptiedByConcurrentDeletionsIsDeleted() throws Exception {
    try (SessionHarness session = SessionHarness.start(2, FurnitureGroupTest::addGroup)) {
      concurrently(session,
          home -> home.deletePieceOfFurniture(pieces(home, "a").get(0)),
          home -> home.deletePieceOfFurniture(pieces(home, "b").get(0)),
          true);

      for (SessionHarness.Participant participant : session.participants()) {
        assertEquals("c", structure(participant), participant.name);
        assertNull(participant.piece("group"), participant.name);
      }
      assertAllEqual(session.fingerprints());
    }
  }

  @Test
  void groupsMadeOnBothSidesOfACutSurviveTheReconnection() throws Exception {
    try (SessionHarness session = SessionHarness.start(0, host -> {
      addGroup(host);
      addChairs(host, "d", "e");
    })) {
      SessionHarness.Participant guest = session.joinThroughLink();
      session.awaitCalm();
      guest.link.down();
      assertEquals(Arrays.asList("joined", "reconnecting LOST"), guest.awaitEvents(2));

      session.host().edit(home -> group(session.host(), home, "c", "d"));
      guest.edit(home -> {
        ungroup(guest, home, "group");
        HomePieceOfFurniture f = new HomePieceOfFurniture("f", guest.newPiece(CHAIR));
        home.addPieceOfFurniture(f);
        group(guest, home, "e", "f");
      });
      Thread.sleep(3 * Protocol.FLUSH_MS);
      guest.link.up();
      assertEquals("reconnected", guest.awaitEvents(3).get(2));
      session.awaitCalm();

      String structure = structure(session.host());
      assertEquals(structure, structure(guest));
      assertTrue(Arrays.asList(structure.split(",")).containsAll(Arrays.asList("a", "b", "(c", "d)", "(e", "f)")),
          structure);
      assertAllEqual(session.fingerprints());
    }
  }

  /**
   * Guest 1 does {@code first} and guest 2 {@code second} without seeing each other's, the host receiving them in
   * that order, or the reverse if not {@code inOrder}.
   */
  private static void concurrently(SessionHarness session, Consumer<Home> first, Consumer<Home> second,
      boolean inOrder) throws Exception {
    CountDownLatch release = session.host().hold(home -> {});
    session.guest(inOrder ? 1 : 2).edit(inOrder ? first : second);
    Thread.sleep(QUEUED_MS);
    session.guest(inOrder ? 2 : 1).edit(inOrder ? second : first);
    Thread.sleep(QUEUED_MS);
    release.countDown();
    session.awaitCalm();
  }

  /** "group" of "a" and "b", then "c". */
  private static void addGroup(SessionHarness.Participant host) {
    List<HomePieceOfFurniture> pieces = addChairs(host, "a", "b", "c");
    host.home.deletePieceOfFurniture(pieces.get(0));
    host.home.deletePieceOfFurniture(pieces.get(1));
    pieces.get(1).setAngle(0.5f);
    host.home.addPieceOfFurniture(new HomeFurnitureGroup("group", pieces.subList(0, 2), 0.2f, false, "Group"), 0);
  }

  private static FurnitureController controller(SessionHarness.Participant participant, Home home) {
    return new FurnitureController(home, participant.preferences, null, null, new UndoableEditSupport());
  }

  /** As SH3D's "Group" action on these pieces. */
  static void group(SessionHarness.Participant participant, Home home, String... ids) {
    FurnitureController controller = controller(participant, home);
    controller.setSelectedFurniture(pieces(home, ids));
    controller.groupSelectedFurniture();
  }

  private static void ungroup(SessionHarness.Participant participant, Home home, String id) {
    FurnitureController controller = controller(participant, home);
    controller.setSelectedFurniture(pieces(home, id));
    controller.ungroupSelectedFurniture();
  }

  private static List<HomePieceOfFurniture> pieces(Home home, String... ids) {
    List<HomePieceOfFurniture> pieces = new ArrayList<>();
    for (String id : ids) {
      home.getHomeObjects().stream().filter(object -> object.getId().equals(id))
          .forEach(object -> pieces.add((HomePieceOfFurniture) object));
    }
    return pieces;
  }

  private static List<HomePieceOfFurniture> addChairs(SessionHarness.Participant host, String... ids) {
    List<HomePieceOfFurniture> pieces = new ArrayList<>();
    for (int i = 0; i < ids.length; i++) {
      HomePieceOfFurniture piece = new HomePieceOfFurniture(ids[i], host.newPiece(CHAIR));
      piece.setX(100 * i);
      piece.setY(50 * i);
      host.home.addPieceOfFurniture(piece);
      pieces.add(piece);
    }
    return pieces;
  }

  /** The home's furniture by id, each group's children in parentheses. */
  static String structure(SessionHarness.Participant participant) throws Exception {
    return participant.call(home -> structure(home.getFurniture()));
  }

  private static String structure(List<HomePieceOfFurniture> furniture) {
    return furniture.stream().map(piece -> piece instanceof HomeFurnitureGroup
        ? "(" + structure(((HomeFurnitureGroup) piece).getFurniture()) + ")" : piece.getId())
        .collect(Collectors.joining(","));
  }

  /** The location, size and mirror of these pieces are the same for both participants. */
  private static void assertSame(SessionHarness.Participant expected, SessionHarness.Participant actual,
      String... ids) throws Exception {
    for (String id : ids) {
      assertEquals(geometry(expected.piece(id)), geometry(actual.piece(id)), actual.name + " " + id);
    }
  }

  private static List<Object> geometry(HomePieceOfFurniture piece) {
    return Arrays.asList(piece.getX(), piece.getY(), piece.getAngle(), piece.getElevation(), piece.getWidth(),
        piece.getDepth(), piece.getHeight(), piece.isModelMirrored());
  }

  private static void assertAllEqual(List<String> fingerprints) {
    assertEquals(Collections.nCopies(fingerprints.size(), fingerprints.get(0)), fingerprints);
  }
}
