package sh3drealtime.session;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static sh3drealtime.session.SessionHarness.CHAIR;

import com.eteks.sweethome3d.io.ContentDigestManager;
import com.eteks.sweethome3d.model.BackgroundImage;
import com.eteks.sweethome3d.model.Camera;
import com.eteks.sweethome3d.model.CatalogTexture;
import com.eteks.sweethome3d.model.Compass;
import com.eteks.sweethome3d.model.Content;
import com.eteks.sweethome3d.model.Home;
import com.eteks.sweethome3d.model.HomeEnvironment;
import com.eteks.sweethome3d.model.HomePieceOfFurniture;
import com.eteks.sweethome3d.model.HomePrint;
import com.eteks.sweethome3d.model.HomeTexture;
import com.eteks.sweethome3d.model.Level;
import com.eteks.sweethome3d.model.ObserverCamera;
import com.eteks.sweethome3d.tools.URLContent;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class HomeAndLevelsTest {
  /** Long enough for a participant's next flush to reach a held executor's queue. */
  private static final long QUEUED_MS = 150;
  private static final Content IMAGE = file("plan", 1);
  private static final Content TEXTURE = file("grass", 2);

  @Test
  void everySettingReachesAGuestWhoJoins() throws Exception {
    try (SessionHarness session = SessionHarness.start(1, host -> setEverything(host))) {
      assertEverything(session.guest(1));
      assertAllEqual(session.fingerprints());
    }
  }

  @Test
  void everySettingAGuestChangesReachesEveryone() throws Exception {
    try (SessionHarness session = SessionHarness.start(2, host -> {})) {
      session.guest(1).edit(home -> setEverything(session.guest(1)));
      session.awaitCalm();

      for (SessionHarness.Participant participant : session.participants()) {
        assertEverything(participant);
      }
      assertAllEqual(session.fingerprints());
    }
  }

  @Test
  void aBackgroundImageReachesAGuestThatCannotReadTheSendersFile() throws Exception {
    Content image = file("background", 3);
    byte[] bytes = Files.readAllBytes(Paths.get(((URLContent) image).getURL().toURI()));
    try (SessionHarness session = SessionHarness.start(1,
        host -> host.home.setBackgroundImage(new BackgroundImage(image, 300, 0, 0, 300, 0, 0, 0)))) {
      Content received = session.guest(1).call(home -> home.getBackgroundImage().getImage());
      assertNotEquals(((URLContent) image).getURL(), ((URLContent) received).getURL());
      Files.delete(Paths.get(((URLContent) image).getURL().toURI()));
      try (InputStream in = received.openStream()) {
        assertArrayEquals(bytes, in.readAllBytes());
      }
      assertAllEqual(session.fingerprints());
    }
  }

  @Test
  void viewStateAndTheirOwnHomePropertiesStayLocal() throws Exception {
    try (SessionHarness session = SessionHarness.start(1, host -> {
      host.home.addLevel(new Level("ground", "Ground", 0, 12, 250));
      host.home.addLevel(new Level("upstairs", "Upstairs", 262, 15, 240));
    })) {
      session.host().edit(home -> {
        home.setSelectedLevel(home.getLevels().get(1));
        home.getLevels().get(0).setVisible(false);
        home.getEnvironment().setAllLevelsVisible(true);
        home.getEnvironment().setPhotoWidth(1234);
        home.getTopCamera().setX(777);
        home.setProperty("com.eteks.sweethome3d.SweetHome3D.PlanScale", "2");
        home.setProperty("com.eteks.sweethome3d.swing.HomeComponent3D.detachedView", "true");
        home.setProperty("other.plugin.detachedViewX", "12");
        home.setProperty("sh3drealtime.session", "x");
      });
      session.awaitCalm();

      Home guest = session.guest(1).home;
      session.guest(1).edit(home -> {
        assertNull(home.getSelectedLevel());
        assertTrue(home.getLevels().get(0).isVisible());
        assertFalse(home.getEnvironment().isAllLevelsVisible());
        assertEquals(new HomeEnvironment().getPhotoWidth(), home.getEnvironment().getPhotoWidth());
        assertEquals(new Home().getTopCamera().getX(), home.getTopCamera().getX());
        assertEquals(Collections.emptyList(), home.getPropertyNames().stream().sorted().collect(Collectors.toList()));
      });
      assertAllEqual(session.fingerprints());
    }
  }

  @Test
  void receivedOperationsKeepTheLevelEachLooksAtAndCreationsKeepTheirLevel() throws Exception {
    try (SessionHarness session = SessionHarness.start(1, host -> {
      host.home.addLevel(new Level("ground", "Ground", 0, 12, 250));
      host.home.addLevel(new Level("upstairs", "Upstairs", 262, 15, 240));
    })) {
      session.guest(1).edit(home -> {
        home.setSelectedLevel(home.getLevels().get(0));
        // As SH3D's HomeController does in a window.
        home.addLevelsListener(event -> home.setSelectedLevel(event.getItem()));
      });
      session.host().edit(home -> {
        home.setSelectedLevel(home.getLevels().get(1));
        home.addPieceOfFurniture(new HomePieceOfFurniture("chair",
            session.host().preferences.getFurnitureCatalog().getPieceOfFurnitureWithId(CHAIR)));
        home.addLevel(new Level("roof", "Roof", 500, 10, 100));
      });
      session.awaitCalm();

      session.guest(1).edit(home -> {
        assertEquals("ground", home.getSelectedLevel().getId());
        assertEquals("upstairs", home.getFurniture().get(0).getLevel().getId());
      });
      assertAllEqual(session.fingerprints());
    }
  }

  @Test
  void aDeletedLevelTakesItsObjectsEvenOnesAddedMeanwhileAndItsPrintingAwayEverywhere() throws Exception {
    try (SessionHarness session = SessionHarness.start(2, host -> {
      Level ground = new Level("ground", "Ground", 0, 12, 250);
      Level upstairs = new Level("upstairs", "Upstairs", 262, 15, 240);
      host.home.addLevel(ground);
      host.home.addLevel(upstairs);
      addPiece(host, "chair", upstairs);
      host.home.setPrint(print(Arrays.asList(ground, upstairs)));
    })) {
      CountDownLatch release = session.host().hold(home -> {});
      session.guest(2).edit(home -> addPiece(session.guest(2), "stool", home.getLevels().get(1)));
      Thread.sleep(QUEUED_MS);
      session.guest(1).edit(home -> home.deleteLevel(home.getLevels().get(1)));
      Thread.sleep(QUEUED_MS);
      release.countDown();
      session.awaitCalm();

      for (SessionHarness.Participant participant : session.participants()) {
        participant.edit(home -> {
          assertEquals(Collections.singletonList("ground"), ids(home.getLevels()), participant.name);
          assertEquals(Collections.emptyList(), home.getFurniture(), participant.name);
          assertEquals(Collections.singletonList("ground"), ids(home.getPrint().getPrintedLevels()), participant.name);
        });
      }
      assertAllEqual(session.fingerprints());
    }
  }

  @Test
  void anOperationNamingALevelDeletedMeanwhileIsRefused() throws Exception {
    try (SessionHarness session = SessionHarness.start(2, host -> {
      Level ground = new Level("ground", "Ground", 0, 12, 250);
      host.home.addLevel(ground);
      host.home.addLevel(new Level("upstairs", "Upstairs", 262, 15, 240));
      addPiece(host, "chair", ground);
    })) {
      CountDownLatch release = session.host().hold(home -> {});
      session.guest(1).edit(home -> home.deleteLevel(home.getLevels().get(1)));
      Thread.sleep(QUEUED_MS);
      session.guest(2).edit(home -> {
        Level upstairs = home.getLevels().get(1);
        home.getFurniture().get(0).setLevel(upstairs);
        addPiece(session.guest(2), "stool", upstairs);
      });
      Thread.sleep(QUEUED_MS);
      release.countDown();
      session.awaitCalm();

      for (SessionHarness.Participant participant : session.participants()) {
        participant.edit(home -> {
          assertEquals(Collections.singletonList("ground"), ids(home.getLevels()), participant.name);
          assertEquals(1, home.getFurniture().size(), participant.name);
          assertEquals("chair", home.getFurniture().get(0).getId(), participant.name);
          assertEquals("ground", home.getFurniture().get(0).getLevel().getId(), participant.name);
        });
      }
      assertAllEqual(session.fingerprints());
    }
  }

  @Test
  void aPrintedLevelDeletedMeanwhileIsLeftOut() throws Exception {
    try (SessionHarness session = SessionHarness.start(2, host -> {
      host.home.addLevel(new Level("ground", "Ground", 0, 12, 250));
      host.home.addLevel(new Level("upstairs", "Upstairs", 262, 15, 240));
    })) {
      CountDownLatch release = session.host().hold(home -> {});
      session.guest(1).edit(home -> home.deleteLevel(home.getLevels().get(1)));
      Thread.sleep(QUEUED_MS);
      session.guest(2).edit(home -> home.setPrint(print(home.getLevels())));
      Thread.sleep(QUEUED_MS);
      release.countDown();
      session.awaitCalm();

      for (SessionHarness.Participant participant : session.participants()) {
        participant.edit(home ->
            assertEquals(Collections.singletonList("ground"), ids(home.getPrint().getPrintedLevels()), participant.name));
      }
      assertAllEqual(session.fingerprints());
    }
  }

  @Test
  void levelsApplyBeforeTheObjectsOfTheSameBatch() throws Exception {
    try (SessionHarness session = SessionHarness.start(1, host -> {})) {
      session.guest(1).edit(home -> {
        addPiece(session.guest(1), "chair", null);
        Level level = new Level("ground", "Ground", 0, 12, 250);
        home.addLevel(level);
        home.getFurniture().get(0).setLevel(level);
      });
      session.awaitCalm();

      session.host().edit(home -> assertEquals("ground", home.getFurniture().get(0).getLevel().getId()));
      assertAllEqual(session.fingerprints());
    }
  }

  /** Every synchronized group away from its default value. */
  private static void setEverything(SessionHarness.Participant participant) {
    Home home = participant.home;
    Level ground = new Level("ground", "Ground", 0, 12, 250);
    Level upstairs = new Level("upstairs", "Upstairs", 262, 15, 240);
    home.addLevel(ground);
    home.addLevel(upstairs);
    upstairs.setElevationIndex(3);
    upstairs.setViewable(false);
    upstairs.setBackgroundImage(new BackgroundImage(IMAGE, 500, 0, 0, 500, 0, 30, 40, false));
    upstairs.setProperty("plugin.levelNote", "attic");
    addPiece(participant, "chair", upstairs);
    home.getFurniture().get(0).setProperty("plugin.photo", IMAGE);

    home.setBasePlanLocked(true);
    home.setBackgroundImage(new BackgroundImage(IMAGE, 300, 1, 2, 3, 4, 5, 6, true));
    home.setPrint(new HomePrint(HomePrint.PaperOrientation.LANDSCAPE, 21, 29.7f, 1, 2, 3, 4, true, false,
        Collections.singletonList(upstairs), true, 0.5f, "header", "footer"));
    home.setStoredCameras(Arrays.asList(camera("Kitchen", false), camera("Garden", true)));
    home.setProperty("plugin.homeNote", "shared");

    HomeEnvironment environment = home.getEnvironment();
    environment.setGroundColor(0x112233);
    environment.setGroundTexture(texture("Grass"));
    environment.setBackgroundImageVisibleOnGround3D(true);
    environment.setSkyColor(0x445566);
    environment.setSkyTexture(texture("Clouds"));
    environment.setLightColor(0x778899);
    environment.setCeillingLightColor(0x0a0b0c);
    environment.setWallsAlpha(0.5f);
    environment.setDrawingMode(HomeEnvironment.DrawingMode.OUTLINE);
    environment.setSubpartSizeUnderLight(12);
    environment.setObserverCameraElevationAdjusted(false);
    environment.setVideoCameraPath(Arrays.asList(camera("Start", false), camera("End", false)));
    environment.setProperty("plugin.environmentNote", "sunny");

    Compass compass = home.getCompass();
    compass.setX(150);
    compass.setY(-70);
    compass.setDiameter(80);
    compass.setVisible(false);
    compass.setNorthDirection(1.25f);
    compass.setLatitude(0.6f);
    compass.setLongitude(2.4f);
    compass.setTimeZone("Asia/Tokyo");
  }

  private static void assertEverything(SessionHarness.Participant participant) throws Exception {
    String name = participant.name;
    participant.edit(home -> {
      List<Level> levels = home.getLevels();
      assertEquals(2, levels.size(), name);
      Level upstairs = levels.get(1);
      assertEquals("upstairs", upstairs.getId(), name);
      assertEquals("Upstairs", upstairs.getName(), name);
      assertEquals(262, upstairs.getElevation(), name);
      assertEquals(15, upstairs.getFloorThickness(), name);
      assertEquals(240, upstairs.getHeight(), name);
      assertEquals(3, upstairs.getElevationIndex(), name);
      assertFalse(upstairs.isViewable(), name);
      assertEquals(30, upstairs.getBackgroundImage().getXOrigin(), name);
      assertArrayEquals(digest(IMAGE), digest(upstairs.getBackgroundImage().getImage()), name);
      assertEquals("attic", upstairs.getProperty("plugin.levelNote"), name);
      HomePieceOfFurniture chair = home.getFurniture().get(0);
      assertEquals(upstairs, chair.getLevel(), name);
      assertArrayEquals(digest(IMAGE), digest(chair.getContentProperty("plugin.photo")), name);

      assertTrue(home.isBasePlanLocked(), name);
      assertEquals(6, home.getBackgroundImage().getYOrigin(), name);
      assertTrue(home.getBackgroundImage().isVisible(), name);
      HomePrint print = home.getPrint();
      assertEquals(HomePrint.PaperOrientation.LANDSCAPE, print.getPaperOrientation(), name);
      assertEquals(4, print.getPaperRightMargin(), name);
      assertEquals(Collections.singletonList(upstairs), print.getPrintedLevels(), name);
      assertEquals(0.5f, print.getPlanScale(), name);
      assertEquals("footer", print.getFooterFormat(), name);
      assertEquals(Arrays.asList("Kitchen", "Garden"), names(home.getStoredCameras()), name);
      assertTrue(home.getStoredCameras().get(1) instanceof ObserverCamera, name);
      assertEquals(Camera.Lens.FISHEYE, home.getStoredCameras().get(0).getLens(), name);
      assertEquals("shared", home.getProperty("plugin.homeNote"), name);

      HomeEnvironment environment = home.getEnvironment();
      assertEquals(0x112233, environment.getGroundColor(), name);
      assertEquals("Grass", environment.getGroundTexture().getName(), name);
      assertArrayEquals(digest(TEXTURE), digest(environment.getGroundTexture().getImage()), name);
      assertArrayEquals(digest(TEXTURE), digest(environment.getSkyTexture().getImage()), name);
      assertTrue(environment.isBackgroundImageVisibleOnGround3D(), name);
      assertEquals(0x445566, environment.getSkyColor(), name);
      assertEquals("Clouds", environment.getSkyTexture().getName(), name);
      assertEquals(0x778899, environment.getLightColor(), name);
      assertEquals(0x0a0b0c, environment.getCeillingLightColor(), name);
      assertEquals(0.5f, environment.getWallsAlpha(), name);
      assertEquals(HomeEnvironment.DrawingMode.OUTLINE, environment.getDrawingMode(), name);
      assertEquals(12, environment.getSubpartSizeUnderLight(), name);
      assertFalse(environment.isObserverCameraElevationAdjusted(), name);
      assertEquals(Arrays.asList("Start", "End"), names(environment.getVideoCameraPath()), name);
      assertEquals("sunny", environment.getProperty("plugin.environmentNote"), name);

      Compass compass = home.getCompass();
      assertEquals(150, compass.getX(), name);
      assertEquals(-70, compass.getY(), name);
      assertEquals(80, compass.getDiameter(), name);
      assertFalse(compass.isVisible(), name);
      assertEquals(1.25f, compass.getNorthDirection(), name);
      assertEquals(0.6f, compass.getLatitude(), name);
      assertEquals(2.4f, compass.getLongitude(), name);
      assertEquals("Asia/Tokyo", compass.getTimeZone(), name);
    });
  }

  /** Adding a piece puts it at the selected level: its level is set after. */
  private static void addPiece(SessionHarness.Participant participant, String id, Level level) {
    HomePieceOfFurniture piece = new HomePieceOfFurniture(id,
        participant.preferences.getFurnitureCatalog().getPieceOfFurnitureWithId(CHAIR));
    participant.home.addPieceOfFurniture(piece);
    piece.setLevel(level);
  }

  private static HomePrint print(List<Level> levels) {
    return new HomePrint(null, 21, 29.7f, 1, 1, 1, 1, true, true, levels, false, null, null, null);
  }

  private static List<String> ids(List<Level> levels) {
    return levels.stream().map(Level::getId).collect(Collectors.toList());
  }

  private static Camera camera(String name, boolean observer) {
    Camera camera = observer ? new ObserverCamera(10, 20, 170, 1, 0.2f, 1.1f) : new Camera(10, 20, 500, 1, 0.5f, 0.9f);
    camera.setName(name);
    camera.setTime(1_700_000_000_000L);
    camera.setLens(observer ? Camera.Lens.SPHERICAL : Camera.Lens.FISHEYE);
    camera.setRenderer("SunFlow");
    return camera;
  }

  private static HomeTexture texture(String name) {
    return new HomeTexture(new CatalogTexture("test#" + name, name, TEXTURE, 100, 120, "tester"), 5, 6, 0.3f, 1.5f,
        true, false);
  }

  private static List<String> names(List<Camera> cameras) {
    return cameras.stream().map(Camera::getName).collect(Collectors.toList());
  }

  /** A content made of random bytes in a temporary file. */
  private static Content file(String prefix, int seed) {
    try {
      Path file = Files.createTempFile(prefix, ".png");
      byte[] bytes = new byte[500];
      new Random(seed).nextBytes(bytes);
      Files.write(file, bytes);
      return new URLContent(file.toUri().toURL());
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static byte[] digest(Content content) {
    return ContentDigestManager.getInstance().getContentDigest(content);
  }

  private static void assertAllEqual(List<String> fingerprints) {
    assertEquals(Collections.nCopies(fingerprints.size(), fingerprints.get(0)), fingerprints);
  }
}
