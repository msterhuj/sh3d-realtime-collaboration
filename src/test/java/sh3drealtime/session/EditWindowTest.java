package sh3drealtime.session;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.eteks.sweethome3d.model.DimensionLine;
import com.eteks.sweethome3d.model.Home;
import com.eteks.sweethome3d.model.HomeDoorOrWindow;
import com.eteks.sweethome3d.model.HomeObject;
import com.eteks.sweethome3d.model.HomePieceOfFurniture;
import com.eteks.sweethome3d.model.Label;
import com.eteks.sweethome3d.model.Level;
import com.eteks.sweethome3d.model.Polyline;
import com.eteks.sweethome3d.model.Room;
import com.eteks.sweethome3d.model.Selectable;
import com.eteks.sweethome3d.model.UserPreferences;
import com.eteks.sweethome3d.model.Wall;
import com.eteks.sweethome3d.viewcontroller.CompassController;
import com.eteks.sweethome3d.viewcontroller.DimensionLineController;
import com.eteks.sweethome3d.viewcontroller.Home3DAttributesController;
import com.eteks.sweethome3d.viewcontroller.HomeFurnitureController;
import com.eteks.sweethome3d.viewcontroller.LabelController;
import com.eteks.sweethome3d.viewcontroller.LevelController;
import com.eteks.sweethome3d.viewcontroller.PolylineController;
import com.eteks.sweethome3d.viewcontroller.RoomController;
import com.eteks.sweethome3d.viewcontroller.WallController;
import java.util.Collections;
import java.util.List;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import javax.swing.undo.UndoableEditSupport;
import org.junit.jupiter.api.Test;

/**
 * SH3D's nine edit windows, through their real controllers, with the modal window simulated: opened on the guest's
 * selection, a change of the host while open, then the user's change and OK (ADR 0008).
 */
class EditWindowTest {
  private static final int RED = 0xFF0000;

  @Test
  void furnitureWindow() throws Exception {
    assertMerged(EditWindowTest::piece,
        (home, preferences) -> new HomeFurnitureController(home, preferences, null, null, new UndoableEditSupport()),
        piece -> {
          piece.setX(150);
          piece.setY(80);
          piece.setColor(RED);
          piece.setWidth(90);
        },
        window -> window.setName("Guest's chair"), HomeFurnitureController::modifyFurniture,
        piece -> {
          assertArrayEquals(new float[] {150, 80, 90}, new float[] {piece.getX(), piece.getY(), piece.getWidth()});
          assertEquals(RED, (int) piece.getColor());
          assertEquals("Guest's chair", piece.getName());
        });
  }

  @Test
  void wallWindow() throws Exception {
    assertMerged(EditWindowTest::wall,
        (home, preferences) -> new WallController(home, preferences, null, null, new UndoableEditSupport()),
        wall -> {
          wall.setXStart(-100);
          wall.setYStart(30);
          wall.setLeftSideColor(RED);
          wall.setHeight(300f);
        },
        window -> window.setThickness(25f), WallController::modifyWalls,
        wall -> {
          assertArrayEquals(new float[] {-100, 30, 300, 25},
              new float[] {wall.getXStart(), wall.getYStart(), wall.getHeight(), wall.getThickness()});
          assertEquals(RED, (int) wall.getLeftSideColor());
        });
  }

  @Test
  void roomWindow() throws Exception {
    float[][] points = {{0, 0}, {600, 0}, {600, 400}, {0, 400}};
    assertMerged(EditWindowTest::room,
        (home, preferences) -> new RoomController(home, preferences, null, null, new UndoableEditSupport()),
        room -> {
          room.setName("Host's room");
          room.setFloorColor(RED);
          room.setPoints(points);
        },
        window -> window.setCeilingVisible(false), RoomController::modifyRooms,
        room -> {
          assertEquals("Host's room", room.getName());
          assertEquals(RED, (int) room.getFloorColor());
          assertArrayEquals(points, room.getPoints());
          assertFalse(room.isCeilingVisible());
        });
  }

  @Test
  void polylineWindow() throws Exception {
    float[][] points = {{0, 0}, {200, 100}};
    assertMerged(EditWindowTest::polyline,
        (home, preferences) -> new PolylineController(home, preferences, null, null, new UndoableEditSupport()),
        polyline -> {
          polyline.setColor(RED);
          polyline.setPoints(points);
        },
        window -> window.setThickness(5f), PolylineController::modifyPolylines,
        polyline -> {
          assertEquals(RED, polyline.getColor());
          assertArrayEquals(points, polyline.getPoints());
          assertEquals(5f, polyline.getThickness());
        });
  }

  @Test
  void labelWindow() throws Exception {
    assertMerged(EditWindowTest::label,
        (home, preferences) -> new LabelController(home, preferences, null, new UndoableEditSupport()),
        label -> {
          label.setX(150);
          label.setY(80);
          label.setColor(RED);
        },
        window -> window.setText("Guest's text"), LabelController::modifyLabels,
        label -> {
          assertArrayEquals(new float[] {150, 80}, new float[] {label.getX(), label.getY()});
          assertEquals(RED, (int) label.getColor());
          assertEquals("Guest's text", label.getText());
        });
  }

  @Test
  void dimensionLineWindow() throws Exception {
    assertMerged(EditWindowTest::dimensionLine,
        (home, preferences) -> new DimensionLineController(home, preferences, null, new UndoableEditSupport()),
        dimensionLine -> {
          dimensionLine.setXEnd(400);
          dimensionLine.setColor(RED);
        },
        window -> window.setOffset(40f), DimensionLineController::modifyDimensionLines,
        dimensionLine -> {
          assertEquals(400f, dimensionLine.getXEnd());
          assertEquals(RED, (int) dimensionLine.getColor());
          assertEquals(40f, dimensionLine.getOffset());
        });
  }

  @Test
  void levelWindow() throws Exception {
    assertMerged(home -> level(home, "ground"),
        (home, preferences) -> new LevelController(home, preferences, null, new UndoableEditSupport()),
        level -> {
          level.setHeight(300);
          level.setFloorThickness(20);
        },
        window -> window.setName("Guest's ground"), LevelController::modifyLevels,
        level -> {
          assertArrayEquals(new float[] {300, 20}, new float[] {level.getHeight(), level.getFloorThickness()});
          assertEquals("Guest's ground", level.getName());
        });
  }

  @Test
  void compassWindow() throws Exception {
    assertMerged(Home::getCompass,
        (home, preferences) -> new CompassController(home, preferences, null, new UndoableEditSupport()),
        compass -> {
          compass.setX(-200);
          compass.setNorthDirection(1f);
        },
        window -> window.setDiameter(200f), CompassController::modifyCompass,
        compass -> assertArrayEquals(new float[] {-200, 1, 200},
            new float[] {compass.getX(), compass.getNorthDirection(), compass.getDiameter()}));
  }

  @Test
  void view3DWindow() throws Exception {
    assertMerged(Home::getEnvironment,
        (home, preferences) -> new Home3DAttributesController(home, preferences, null, null, new UndoableEditSupport()),
        environment -> {
          environment.setSkyColor(0x123456);
          environment.setWallsAlpha(0.5f);
        },
        window -> window.setGroundColor(0x00FF00), Home3DAttributesController::modify3DAttributes,
        environment -> {
          assertEquals(0x123456, environment.getSkyColor());
          assertEquals(0.5f, environment.getWallsAlpha());
          assertEquals(0x00FF00, environment.getGroundColor());
        });
  }

  /**
   * Opens the window on {@code object} at guest 1, changes it at the host meanwhile, then applies the user's change
   * and closes it with OK: everyone ends with both changes.
   */
  private static <T, C> void assertMerged(Function<Home, T> object, BiFunction<Home, UserPreferences, C> open,
      Consumer<T> remote, Consumer<C> user, Consumer<C> ok, Consumer<T> expected) throws Exception {
    try (SessionHarness session = SessionHarness.start(1, EditWindowTest::furnish)) {
      SessionHarness.Participant guest = session.guest(1);
      C window = openWindow(guest, object, open);
      session.host().edit(home -> remote.accept(object.apply(home)));
      session.awaitCalm();
      close(guest, window, user, ok);
      session.awaitCalm();

      for (SessionHarness.Participant participant : session.participants()) {
        participant.edit(home -> expected.accept(object.apply(home)));
      }
      assertAllEqual(session.fingerprints());
    }
  }

  @Test
  void aWindowAtTheHostKeepsWhatAGuestChangedMeanwhile() throws Exception {
    try (SessionHarness session = SessionHarness.start(1, EditWindowTest::furnish)) {
      SessionHarness.Participant host = session.host();
      HomeFurnitureController window = openWindow(host, EditWindowTest::piece,
          (home, preferences) -> new HomeFurnitureController(home, preferences, null, null, new UndoableEditSupport()));
      session.guest(1).edit(home -> piece(home).setX(150));
      session.awaitCalm();
      close(host, window, controller -> controller.setName("Host's chair"), HomeFurnitureController::modifyFurniture);
      session.awaitCalm();

      for (SessionHarness.Participant participant : session.participants()) {
        participant.edit(home -> {
          assertEquals(150f, piece(home).getX());
          assertEquals("Host's chair", piece(home).getName());
        });
      }
      assertAllEqual(session.fingerprints());
    }
  }

  /** Writing back its opening position, the window unbinds the door silently; the known position binds it again. */
  @Test
  void aDoorMovedAlongItsWallUnderItsWindowStaysBound() throws Exception {
    try (SessionHarness session = SessionHarness.start(1, FurnitureTest::addBoundDoor)) {
      SessionHarness.Participant guest = session.guest(1);
      HomeFurnitureController window = openWindow(guest, EditWindowTest::piece,
          (home, preferences) -> new HomeFurnitureController(home, preferences, null, null, new UndoableEditSupport()));
      session.host().edit(home -> {
        HomeDoorOrWindow door = (HomeDoorOrWindow) piece(home);
        door.setX(400);
        door.setBoundToWall(true);
      });
      session.awaitCalm();
      close(guest, window, controller -> controller.setName("Guest's door"), HomeFurnitureController::modifyFurniture);
      session.awaitCalm();

      for (SessionHarness.Participant participant : session.participants()) {
        participant.edit(home -> {
          HomeDoorOrWindow door = (HomeDoorOrWindow) piece(home);
          assertEquals(400f, door.getX());
          assertTrue(door.isBoundToWall(), participant.name);
          assertEquals("Guest's door", door.getName());
        });
      }
      assertAllEqual(session.fingerprints());
    }
  }

  @Test
  void onceTheWindowClosedTheOpeningValuesAreForgotten() throws Exception {
    try (SessionHarness session = SessionHarness.start(1, EditWindowTest::furnish)) {
      SessionHarness.Participant guest = session.guest(1);
      float opening = guest.call(home -> piece(home).getX());
      HomeFurnitureController window = openWindow(guest, EditWindowTest::piece,
          (home, preferences) -> new HomeFurnitureController(home, preferences, null, null, new UndoableEditSupport()));
      session.host().edit(home -> piece(home).setX(150));
      session.awaitCalm();
      close(guest, window, controller -> {}, controller -> {});
      session.awaitCalm();
      guest.edit(home -> piece(home).setX(opening));
      session.awaitCalm();

      for (SessionHarness.Participant participant : session.participants()) {
        participant.edit(home -> assertEquals(opening, piece(home).getX()));
      }
    }
  }

  @Test
  void othersChangingTheSelectionUnderAWindowIsToldOncePerObjectWithTheirAuthor() throws Exception {
    try (SessionHarness session = SessionHarness.start(2, EditWindowTest::furnish)) {
      SessionHarness.Participant guest = session.guest(1);
      SessionHarness.Participant author = session.guest(2);
      String id = guest.call(home -> piece(home).getId());
      openWindow(guest, EditWindowTest::piece,
          (home, preferences) -> new HomeFurnitureController(home, preferences, null, null, new UndoableEditSupport()));
      author.edit(home -> piece(home).setX(150));
      session.awaitCalm();
      session.host().edit(home -> {
        piece(home).setColor(RED);
        wall(home).setHeight(300f);
      });
      session.awaitCalm();
      String edited = "edited " + id + " " + author.id();
      assertEquals(Collections.singletonList(edited), guest.call(home -> guest.windowEvents));

      guest.edit(home -> guest.modal = false);
      session.host().edit(home -> piece(home).setX(170));
      session.awaitCalm();
      assertEquals(Collections.singletonList(edited), guest.call(home -> guest.windowEvents));
    }
  }

  @Test
  void furnitureDeletedUnderItsWindow() throws Exception {
    assertDeletionIgnored(EditWindowTest::piece,
        (home, preferences) -> new HomeFurnitureController(home, preferences, null, null, new UndoableEditSupport()),
        window -> window.setName("Guest's chair"), HomeFurnitureController::modifyFurniture);
  }

  @Test
  void wallDeletedUnderItsWindow() throws Exception {
    assertDeletionIgnored(EditWindowTest::wall,
        (home, preferences) -> new WallController(home, preferences, null, null, new UndoableEditSupport()),
        window -> window.setThickness(25f), WallController::modifyWalls);
  }

  @Test
  void roomDeletedUnderItsWindow() throws Exception {
    assertDeletionIgnored(EditWindowTest::room,
        (home, preferences) -> new RoomController(home, preferences, null, null, new UndoableEditSupport()),
        window -> window.setCeilingVisible(false), RoomController::modifyRooms);
  }

  @Test
  void polylineDeletedUnderItsWindow() throws Exception {
    assertDeletionIgnored(EditWindowTest::polyline,
        (home, preferences) -> new PolylineController(home, preferences, null, null, new UndoableEditSupport()),
        window -> window.setThickness(5f), PolylineController::modifyPolylines);
  }

  @Test
  void labelDeletedUnderItsWindow() throws Exception {
    assertDeletionIgnored(EditWindowTest::label,
        (home, preferences) -> new LabelController(home, preferences, null, new UndoableEditSupport()),
        window -> window.setText("Guest's text"), LabelController::modifyLabels);
  }

  @Test
  void dimensionLineDeletedUnderItsWindow() throws Exception {
    assertDeletionIgnored(EditWindowTest::dimensionLine,
        (home, preferences) -> new DimensionLineController(home, preferences, null, new UndoableEditSupport()),
        window -> window.setOffset(40f), DimensionLineController::modifyDimensionLines);
  }

  /** SH3D's level window writes on the level selected at OK: once the edited one is gone, on another. */
  @Test
  void levelDeletedUnderItsWindow() throws Exception {
    assertDeletionIgnored(home -> level(home, "upstairs"),
        (home, preferences) -> new LevelController(home, preferences, null, new UndoableEditSupport()),
        window -> {
          window.setName("Attic");
          window.setHeight(999f);
          window.setElevation(10f);
        },
        LevelController::modifyLevels);
  }

  /**
   * Opens the window on {@code object} at guest 1, deletes it at the host meanwhile, then closes the window with OK
   * after a change of the user: nothing else changes, and the guest is told once the window closed.
   */
  private static <T extends HomeObject, C> void assertDeletionIgnored(Function<Home, T> object,
      BiFunction<Home, UserPreferences, C> open, Consumer<C> user, Consumer<C> ok) throws Exception {
    try (SessionHarness session = SessionHarness.start(1, EditWindowTest::furnish)) {
      SessionHarness.Participant guest = session.guest(1);
      String before = session.fingerprints().get(0);
      String id = guest.call(home -> object.apply(home).getId());
      C window = openWindow(guest, object, open);
      session.host().edit(home -> delete(home, object.apply(home)));
      session.awaitCalm();
      String deleted = session.fingerprints().get(0);
      assertFalse(deleted.equals(before));
      assertEquals(Collections.emptyList(), guest.call(home -> guest.windowEvents));

      close(guest, window, user, ok);
      session.awaitCalm();

      assertAllEqual(session.fingerprints());
      assertEquals(deleted, session.fingerprints().get(0));
      assertEquals(Collections.singletonList("deleted " + id + " " + Protocol.HOST_ID),
          guest.call(home -> guest.windowEvents));
      for (SessionHarness.Participant participant : session.participants()) {
        participant.edit(home -> assertNull(home.getHomeObjects().stream()
            .filter(o -> o.getId().equals(id)).findFirst().orElse(null)));
      }
    }
  }

  /** Selects {@code object}, then opens its window: the modal window is shown from now on. */
  private static <T, C> C openWindow(SessionHarness.Participant participant, Function<Home, T> object,
      BiFunction<Home, UserPreferences, C> open) throws Exception {
    return participant.call(home -> {
      T edited = object.apply(home);
      if (edited instanceof Level) {
        home.setSelectedLevel((Level) edited);
      } else if (edited instanceof Selectable) {
        home.setSelectedItems(Collections.singletonList((Selectable) edited));
      }
      participant.modal = true;
      return open.apply(home, participant.preferences);
    });
  }

  /** As SH3D does on OK: the window is hidden, then writes in the same event. */
  private static <C> void close(SessionHarness.Participant participant, C window, Consumer<C> user, Consumer<C> ok)
      throws Exception {
    participant.edit(home -> {
      user.accept(window);
      participant.modal = false;
      ok.accept(window);
    });
  }

  /** At ground level: a chair, a wall, a room, a polyline, a label and a dimension line; then the upstairs level. */
  private static void furnish(SessionHarness.Participant host) {
    Home home = host.home;
    Level ground = new Level("ground", "Ground", 0, 12, 250);
    home.addLevel(ground);
    home.setSelectedLevel(ground);
    home.addPieceOfFurniture(host.newPiece(SessionHarness.CHAIR));
    home.addWall(new Wall(0, 0, 500, 0, 10, 250));
    home.addRoom(new Room(new float[][] {{0, 0}, {500, 0}, {500, 400}, {0, 400}}));
    home.addPolyline(new Polyline(new float[][] {{0, 0}, {100, 100}}));
    home.addLabel(new Label("text", 50, 50));
    home.addDimensionLine(new DimensionLine(0, 0, 300, 0, 20));
    home.addLevel(new Level("upstairs", "Upstairs", 262, 15, 240));
  }

  private static void delete(Home home, HomeObject object) {
    if (object instanceof HomePieceOfFurniture) {
      home.deletePieceOfFurniture((HomePieceOfFurniture) object);
    } else if (object instanceof Wall) {
      home.deleteWall((Wall) object);
    } else if (object instanceof Room) {
      home.deleteRoom((Room) object);
    } else if (object instanceof Polyline) {
      home.deletePolyline((Polyline) object);
    } else if (object instanceof Label) {
      home.deleteLabel((Label) object);
    } else if (object instanceof DimensionLine) {
      home.deleteDimensionLine((DimensionLine) object);
    } else {
      home.deleteLevel((Level) object);
    }
  }

  private static HomePieceOfFurniture piece(Home home) {
    return home.getFurniture().get(0);
  }

  private static Wall wall(Home home) {
    return home.getWalls().iterator().next();
  }

  private static Room room(Home home) {
    return home.getRooms().get(0);
  }

  private static Polyline polyline(Home home) {
    return home.getPolylines().get(0);
  }

  private static Label label(Home home) {
    return home.getLabels().iterator().next();
  }

  private static DimensionLine dimensionLine(Home home) {
    return home.getDimensionLines().iterator().next();
  }

  private static Level level(Home home, String id) {
    return home.getLevels().stream().filter(level -> level.getId().equals(id)).findFirst().get();
  }

  private static void assertAllEqual(List<String> fingerprints) {
    assertEquals(Collections.nCopies(fingerprints.size(), fingerprints.get(0)), fingerprints);
  }
}
