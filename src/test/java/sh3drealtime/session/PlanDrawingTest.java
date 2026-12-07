package sh3drealtime.session;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.eteks.sweethome3d.model.Baseboard;
import com.eteks.sweethome3d.model.CatalogTexture;
import com.eteks.sweethome3d.model.Content;
import com.eteks.sweethome3d.model.DimensionLine;
import com.eteks.sweethome3d.model.Home;
import com.eteks.sweethome3d.model.HomeTexture;
import com.eteks.sweethome3d.model.Label;
import com.eteks.sweethome3d.model.Level;
import com.eteks.sweethome3d.model.Polyline;
import com.eteks.sweethome3d.model.Room;
import com.eteks.sweethome3d.model.TextStyle;
import com.eteks.sweethome3d.model.Wall;
import com.eteks.sweethome3d.tools.URLContent;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class PlanDrawingTest {
  /** Long enough for a participant's next flush to reach a held executor's queue. */
  private static final long QUEUED_MS = 150;
  private static final Content IMAGE = image();

  @Test
  void everyGroupDrawnByTheHostReachesAGuestWhoJoins() throws Exception {
    try (SessionHarness session = SessionHarness.start(1, host -> drawEverything(host))) {
      assertEverything(session.guest(1));
      assertAllEqual(session.fingerprints());
    }
  }

  @Test
  void everyGroupAGuestChangesOnExistingObjectsReachesEveryone() throws Exception {
    try (SessionHarness session = SessionHarness.start(2, host -> drawDefaults(host.home))) {
      session.guest(1).edit(home -> setEverything(session.guest(1)));
      session.awaitCalm();

      for (SessionHarness.Participant participant : session.participants()) {
        assertEverything(participant);
      }
      assertAllEqual(session.fingerprints());
    }
  }

  @Test
  void twoParticipantsDraggingBothWallsOfASharedCornerKeepItClosed() throws Exception {
    try (SessionHarness session = SessionHarness.start(2, host -> drawDefaults(host.home))) {
      Random random = new Random(7);
      for (int i = 0; i < 100; i++) {
        float x = random.nextFloat() * 100;
        float y = random.nextFloat() * 100;
        if (i % 2 == 0) {
          session.guest(1).edit(home -> dragCorner(home, 500 + x, y));
        } else {
          session.guest(2).edit(home -> dragEastEnd(home, 500 + x, 400 + y));
        }
      }
      // Ordered after the corner, a write of the whole east wall would reopen it.
      CountDownLatch release = session.host().hold(home -> {});
      session.guest(1).edit(home -> dragCorner(home, 650, -50));
      Thread.sleep(QUEUED_MS);
      session.guest(2).edit(home -> dragEastEnd(home, 650, 450));
      Thread.sleep(QUEUED_MS);
      release.countDown();
      session.awaitCalm();

      for (SessionHarness.Participant participant : session.participants()) {
        participant.edit(home -> {
          Wall north = wall(home, "north");
          Wall east = wall(home, "east");
          String name = participant.name;
          assertArrayEquals(new float[] {650, -50}, new float[] {north.getXEnd(), north.getYEnd()}, name);
          assertArrayEquals(new float[] {650, -50}, new float[] {east.getXStart(), east.getYStart()}, name);
          assertArrayEquals(new float[] {650, 450}, new float[] {east.getXEnd(), east.getYEnd()}, name);
          assertSame(east, north.getWallAtEnd(), name);
          assertSame(north, east.getWallAtStart(), name);
        });
      }
      assertAllEqual(session.fingerprints());
    }
  }

  /** As PlanController moving a wall end: the joined wall's start follows. */
  private static void dragCorner(Home home, float x, float y) {
    Wall north = wall(home, "north");
    Wall east = wall(home, "east");
    north.setXEnd(x);
    north.setYEnd(y);
    east.setXStart(x);
    east.setYStart(y);
  }

  private static void dragEastEnd(Home home, float x, float y) {
    Wall east = wall(home, "east");
    east.setXEnd(x);
    east.setYEnd(y);
  }

  @Test
  void aWallBeingDrawnIsSeenAtEachStepAndGoneWhenCancelled() throws Exception {
    try (SessionHarness session = SessionHarness.start(1, host -> {})) {
      Wall drawn = session.guest(1).call(home -> {
        Wall wall = new Wall(0, 0, 10, 0, 10, 250);
        home.addWall(wall);
        return wall;
      });
      for (int x = 20; x <= 100; x += 40) {
        float end = x;
        session.guest(1).edit(home -> drawn.setXEnd(end));
        session.awaitCalm();
        assertEquals(end, (float) session.host().call(home -> wall(home, drawn.getId()).getXEnd()));
      }

      session.guest(1).edit(home -> home.deleteWall(drawn));
      session.awaitCalm();
      assertNull(session.host().call(home -> wall(home, drawn.getId())));
      assertAllEqual(session.fingerprints());
    }
  }

  @Test
  void aJointToAWallDeletedMeanwhileBecomesNull() throws Exception {
    try (SessionHarness session = SessionHarness.start(2, host -> drawDefaults(host.home))) {
      CountDownLatch release = session.host().hold(home -> {});
      session.guest(1).edit(home -> home.deleteWall(wall(home, "south")));
      Thread.sleep(QUEUED_MS);
      session.guest(2).edit(home -> {
        wall(home, "east").setWallAtEnd(wall(home, "south"));
        wall(home, "south").setWallAtStart(wall(home, "east"));
      });
      Thread.sleep(QUEUED_MS);
      release.countDown();
      session.awaitCalm();

      for (SessionHarness.Participant participant : session.participants()) {
        participant.edit(home -> {
          assertNull(wall(home, "south"), participant.name);
          assertNull(wall(home, "east").getWallAtEnd(), participant.name);
        });
      }
      assertAllEqual(session.fingerprints());
    }
  }

  @Test
  void aPatternMissingFromTheReceiversCatalogIsIgnored() throws Exception {
    try (SessionHarness session = SessionHarness.start(1, host -> {
      Wall wall = new Wall("north", 0, 0, 500, 0, 10, 250);
      wall.setPattern(new CatalogTexture("ownPattern", IMAGE, 10, 10));
      host.home.addWall(wall);
    })) {
      assertNull(session.guest(1).call(home -> wall(home, "north").getPattern()));
    }
  }

  @Test
  void anElevationAPolylineLosesWithoutEventReachesEveryone() throws Exception {
    try (SessionHarness session = SessionHarness.start(1, host -> {
      Polyline polyline = new Polyline("arrow", new float[][] {{0, 0}, {100, 100}});
      host.home.addPolyline(polyline);
      polyline.setVisibleIn3D(true);
      polyline.setElevation(35);
    })) {
      assertEquals(35, (float) session.guest(1).call(home -> home.getPolylines().get(0).getElevation()));

      session.host().edit(home -> {
        home.getPolylines().get(0).setVisibleIn3D(false);
        home.getPolylines().get(0).setVisibleIn3D(true);
      });
      session.awaitCalm();

      assertEquals(0, (float) session.guest(1).call(home -> home.getPolylines().get(0).getElevation()));
      assertAllEqual(session.fingerprints());
    }
  }

  @Test
  void roomsAndPolylinesKeepTheirCreationIndex() throws Exception {
    try (SessionHarness session = SessionHarness.start(1, host -> {
      host.home.addRoom(new Room("room-first", new float[][] {{0, 0}, {1, 0}, {1, 1}}));
      host.home.addRoom(new Room("room-last", new float[][] {{0, 0}, {1, 0}, {1, 1}}));
      host.home.addPolyline(new Polyline("polyline-first", new float[][] {{0, 0}, {1, 1}}));
      host.home.addPolyline(new Polyline("polyline-last", new float[][] {{0, 0}, {1, 1}}));
    })) {
      session.guest(1).edit(home -> {
        home.addRoom(new Room("room-middle", new float[][] {{0, 0}, {1, 0}, {1, 1}}), 1);
        home.addPolyline(new Polyline("polyline-middle", new float[][] {{0, 0}, {1, 1}}), 1);
      });
      session.awaitCalm();

      for (SessionHarness.Participant participant : session.participants()) {
        participant.edit(home -> {
          assertEquals(Arrays.asList("room-first", "room-middle", "room-last"),
              home.getRooms().stream().map(Room::getId).collect(Collectors.toList()), participant.name);
          assertEquals(Arrays.asList("polyline-first", "polyline-middle", "polyline-last"),
              home.getPolylines().stream().map(Polyline::getId).collect(Collectors.toList()), participant.name);
        });
      }
    }
  }

  private static void drawEverything(SessionHarness.Participant participant) {
    drawDefaults(participant.home);
    setEverything(participant);
  }

  /** One object of each class with default values, joined walls included. */
  private static void drawDefaults(Home home) {
    home.addLevel(new Level("ground", "Ground", 0, 12, 250));
    home.addLevel(new Level("upstairs", "Upstairs", 262, 15, 240));
    Wall north = new Wall("north", 0, 0, 500, 0, 10, 250);
    Wall east = new Wall("east", 500, 0, 500, 400, 10, 250);
    Wall south = new Wall("south", 500, 400, 0, 400, 10, 250);
    home.addWall(north);
    home.addWall(east);
    home.addWall(south);
    north.setWallAtEnd(east);
    east.setWallAtStart(north);
    home.addRoom(new Room("kitchen", new float[][] {{0, 0}, {500, 0}, {500, 400}}));
    home.addPolyline(new Polyline("arrow", new float[][] {{0, 0}, {100, 100}}));
    home.addDimensionLine(new DimensionLine("span", 0, 0, 500, 0, 20));
    home.addLabel(new Label("note", "Hello", 10, 20));
  }

  /** Every synchronized group away from its default value. */
  private static void setEverything(SessionHarness.Participant participant) {
    Home home = participant.home;
    Level upstairs = home.getLevels().get(1);
    Wall north = wall(home, "north");
    Wall east = wall(home, "east");
    Wall south = wall(home, "south");
    north.setXStart(-10);
    north.setYStart(-20);
    east.setXEnd(510);
    east.setYEnd(410);
    east.setWallAtEnd(south);
    south.setWallAtStart(east);
    south.setArcExtent(0.5f);
    south.setThickness(22);
    south.setHeight(260f);
    south.setHeightAtEnd(280f);
    south.setLeftSideColor(0x112233);
    south.setLeftSideTexture(texture("Brick"));
    south.setLeftSideShininess(0.25f);
    south.setLeftSideBaseboard(Baseboard.getInstance(1, 12, 0x445566, texture("Oak")));
    south.setRightSideColor(0x778899);
    south.setRightSideTexture(texture("Plaster"));
    south.setRightSideShininess(0.5f);
    south.setRightSideBaseboard(Baseboard.getInstance(2, 8, null, null));
    south.setPattern(participant.preferences.getPatternsCatalog().getPattern("crossHatch"));
    south.setTopColor(0x0a0b0c);
    south.setLevel(upstairs);

    Room room = home.getRooms().get(0);
    room.setPoints(new float[][] {{0, 0}, {510, 0}, {510, 410}, {0, 410}});
    room.setName("Kitchen");
    room.setNameXOffset(5);
    room.setNameYOffset(6);
    room.setNameStyle(new TextStyle("Serif", 30, true, false, TextStyle.Alignment.LEFT));
    room.setNameAngle(0.3f);
    room.setAreaVisible(false);
    room.setAreaXOffset(7);
    room.setAreaYOffset(8);
    room.setAreaStyle(new TextStyle(20, false, true));
    room.setAreaAngle(0.4f);
    room.setFloorVisible(false);
    room.setFloorColor(0x123456);
    room.setFloorShininess(0.6f);
    room.setCeilingVisible(false);
    room.setCeilingTexture(texture("Stucco"));
    room.setCeilingShininess(0.7f);
    room.setCeilingFlat(false);
    room.setLevel(upstairs);

    Polyline polyline = home.getPolylines().get(0);
    polyline.setPoints(new float[][] {{0, 0}, {100, 100}, {200, 50}});
    polyline.setThickness(4);
    polyline.setCapStyle(Polyline.CapStyle.ROUND);
    polyline.setJoinStyle(Polyline.JoinStyle.CURVED);
    polyline.setStartArrowStyle(Polyline.ArrowStyle.DISC);
    polyline.setEndArrowStyle(Polyline.ArrowStyle.DELTA);
    polyline.setDashStyle(Polyline.DashStyle.CUSTOMIZED);
    polyline.setDashPattern(new float[] {3, 1, 7, 1});
    polyline.setDashOffset(2);
    polyline.setClosedPath(true);
    polyline.setColor(0x00ff00);
    polyline.setVisibleIn3D(true);
    polyline.setElevation(35);
    polyline.setLevel(upstairs);

    DimensionLine dimensionLine = home.getDimensionLines().iterator().next();
    dimensionLine.setXStart(1);
    dimensionLine.setYStart(2);
    dimensionLine.setElevationStart(3);
    dimensionLine.setXEnd(4);
    dimensionLine.setYEnd(5);
    dimensionLine.setElevationEnd(6);
    dimensionLine.setOffset(-15);
    dimensionLine.setEndMarkSize(12);
    dimensionLine.setPitch(0.5f);
    dimensionLine.setLengthStyle(new TextStyle(14));
    dimensionLine.setColor(0xff0000);
    dimensionLine.setVisibleIn3D(true);
    dimensionLine.setLevel(upstairs);

    Label label = home.getLabels().iterator().next();
    label.setText("Kitchen\nfloor");
    label.setX(30);
    label.setY(40);
    label.setElevation(50);
    label.setStyle(new TextStyle(18));
    label.setColor(0x0000ff);
    label.setOutlineColor(0xffffff);
    label.setAngle(1.5f);
    label.setPitch(0.2f);
    label.setLevel(upstairs);
  }

  private static void assertEverything(SessionHarness.Participant participant) throws Exception {
    String name = participant.name;
    participant.edit(home -> {
      Level upstairs = home.getLevels().get(1);
      Wall north = wall(home, "north");
      Wall east = wall(home, "east");
      Wall south = wall(home, "south");
      assertEquals(-10, north.getXStart(), name);
      assertEquals(-20, north.getYStart(), name);
      assertNull(north.getWallAtStart(), name);
      assertSame(east, north.getWallAtEnd(), name);
      assertSame(north, east.getWallAtStart(), name);
      assertEquals(510, east.getXEnd(), name);
      assertEquals(410, east.getYEnd(), name);
      assertSame(south, east.getWallAtEnd(), name);
      assertSame(east, south.getWallAtStart(), name);
      assertEquals(0.5f, south.getArcExtent(), name);
      assertEquals(22, south.getThickness(), name);
      assertEquals(260f, south.getHeight(), name);
      assertEquals(280f, south.getHeightAtEnd(), name);
      assertEquals(0x112233, south.getLeftSideColor(), name);
      assertEquals("Brick", south.getLeftSideTexture().getName(), name);
      assertEquals(0.25f, south.getLeftSideShininess(), name);
      assertEquals(12, south.getLeftSideBaseboard().getHeight(), name);
      assertEquals(0x445566, south.getLeftSideBaseboard().getColor(), name);
      assertEquals("Oak", south.getLeftSideBaseboard().getTexture().getName(), name);
      assertEquals(0x778899, south.getRightSideColor(), name);
      assertEquals("Plaster", south.getRightSideTexture().getName(), name);
      assertEquals(0.5f, south.getRightSideShininess(), name);
      assertEquals(2, south.getRightSideBaseboard().getThickness(), name);
      assertNull(south.getRightSideBaseboard().getColor(), name);
      assertSame(participant.preferences.getPatternsCatalog().getPattern("crossHatch"), south.getPattern(), name);
      assertEquals(0x0a0b0c, south.getTopColor(), name);
      assertSame(upstairs, south.getLevel(), name);

      Room room = home.getRooms().get(0);
      assertEquals("kitchen", room.getId(), name);
      assertArrayEquals(new float[][] {{0, 0}, {510, 0}, {510, 410}, {0, 410}}, room.getPoints(), name);
      assertEquals("Kitchen", room.getName(), name);
      assertEquals(5, room.getNameXOffset(), name);
      assertEquals(6, room.getNameYOffset(), name);
      assertEquals(new TextStyle("Serif", 30, true, false, TextStyle.Alignment.LEFT), room.getNameStyle(), name);
      assertEquals(TextStyle.Alignment.LEFT, room.getNameStyle().getAlignment(), name);
      assertEquals(0.3f, room.getNameAngle(), name);
      assertFalse(room.isAreaVisible(), name);
      assertEquals(7, room.getAreaXOffset(), name);
      assertEquals(8, room.getAreaYOffset(), name);
      assertEquals(new TextStyle(20, false, true), room.getAreaStyle(), name);
      assertEquals(0.4f, room.getAreaAngle(), name);
      assertFalse(room.isFloorVisible(), name);
      assertEquals(0x123456, room.getFloorColor(), name);
      assertNull(room.getFloorTexture(), name);
      assertEquals(0.6f, room.getFloorShininess(), name);
      assertFalse(room.isCeilingVisible(), name);
      assertNull(room.getCeilingColor(), name);
      assertEquals("Stucco", room.getCeilingTexture().getName(), name);
      assertEquals(0.7f, room.getCeilingShininess(), name);
      assertFalse(room.isCeilingFlat(), name);
      assertSame(upstairs, room.getLevel(), name);

      Polyline polyline = home.getPolylines().get(0);
      assertEquals("arrow", polyline.getId(), name);
      assertArrayEquals(new float[][] {{0, 0}, {100, 100}, {200, 50}}, polyline.getPoints(), name);
      assertEquals(4, polyline.getThickness(), name);
      assertEquals(Polyline.CapStyle.ROUND, polyline.getCapStyle(), name);
      assertEquals(Polyline.JoinStyle.CURVED, polyline.getJoinStyle(), name);
      assertEquals(Polyline.ArrowStyle.DISC, polyline.getStartArrowStyle(), name);
      assertEquals(Polyline.ArrowStyle.DELTA, polyline.getEndArrowStyle(), name);
      assertEquals(Polyline.DashStyle.CUSTOMIZED, polyline.getDashStyle(), name);
      assertArrayEquals(new float[] {3, 1, 7, 1}, polyline.getDashPattern(), name);
      assertEquals(2, polyline.getDashOffset(), name);
      assertTrue(polyline.isClosedPath(), name);
      assertEquals(0x00ff00, polyline.getColor(), name);
      assertTrue(polyline.isVisibleIn3D(), name);
      assertEquals(35, polyline.getElevation(), name);
      assertSame(upstairs, polyline.getLevel(), name);

      DimensionLine dimensionLine = home.getDimensionLines().iterator().next();
      assertEquals("span", dimensionLine.getId(), name);
      assertEquals(1, dimensionLine.getXStart(), name);
      assertEquals(2, dimensionLine.getYStart(), name);
      assertEquals(3, dimensionLine.getElevationStart(), name);
      assertEquals(4, dimensionLine.getXEnd(), name);
      assertEquals(5, dimensionLine.getYEnd(), name);
      assertEquals(6, dimensionLine.getElevationEnd(), name);
      assertEquals(-15, dimensionLine.getOffset(), name);
      assertEquals(12, dimensionLine.getEndMarkSize(), name);
      assertEquals(0.5f, dimensionLine.getPitch(), name);
      assertEquals(new TextStyle(14), dimensionLine.getLengthStyle(), name);
      assertEquals(0xff0000, dimensionLine.getColor(), name);
      assertTrue(dimensionLine.isVisibleIn3D(), name);
      assertSame(upstairs, dimensionLine.getLevel(), name);

      Label label = home.getLabels().iterator().next();
      assertEquals("note", label.getId(), name);
      assertEquals("Kitchen\nfloor", label.getText(), name);
      assertEquals(30, label.getX(), name);
      assertEquals(40, label.getY(), name);
      assertEquals(50, label.getElevation(), name);
      assertEquals(new TextStyle(18), label.getStyle(), name);
      assertEquals(0x0000ff, label.getColor(), name);
      assertEquals(0xffffff, label.getOutlineColor(), name);
      assertEquals(1.5f, label.getAngle(), name);
      assertEquals(0.2f, label.getPitch(), name);
      assertSame(upstairs, label.getLevel(), name);
    });
  }

  private static Wall wall(Home home, String id) {
    return home.getWalls().stream().filter(wall -> wall.getId().equals(id)).findFirst().orElse(null);
  }

  private static HomeTexture texture(String name) {
    return new HomeTexture(new CatalogTexture("test#" + name, name, IMAGE, 100, 120, "tester"), 5, 6, 0.3f, 1.5f,
        true, false);
  }

  private static Content image() {
    try {
      Path file = Files.createTempFile("texture", ".png");
      Files.write(file, new byte[] {1, 2, 3, 4});
      return new URLContent(file.toUri().toURL());
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static void assertAllEqual(List<String> fingerprints) {
    assertEquals(Collections.nCopies(fingerprints.size(), fingerprints.get(0)), fingerprints);
  }
}
