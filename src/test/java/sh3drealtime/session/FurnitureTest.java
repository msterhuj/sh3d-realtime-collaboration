package sh3drealtime.session;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static sh3drealtime.session.SessionHarness.CHAIR;

import com.eteks.sweethome3d.io.ContentDigestManager;
import com.eteks.sweethome3d.model.BoxBounds;
import com.eteks.sweethome3d.model.CatalogDoorOrWindow;
import com.eteks.sweethome3d.model.CatalogLight;
import com.eteks.sweethome3d.model.CatalogPieceOfFurniture;
import com.eteks.sweethome3d.model.CatalogShelfUnit;
import com.eteks.sweethome3d.model.CatalogTexture;
import com.eteks.sweethome3d.model.Content;
import com.eteks.sweethome3d.model.HomeDoorOrWindow;
import com.eteks.sweethome3d.model.HomeLight;
import com.eteks.sweethome3d.model.HomeMaterial;
import com.eteks.sweethome3d.model.HomePieceOfFurniture;
import com.eteks.sweethome3d.model.HomeShelfUnit;
import com.eteks.sweethome3d.model.HomeTexture;
import com.eteks.sweethome3d.model.Level;
import com.eteks.sweethome3d.model.LightSource;
import com.eteks.sweethome3d.model.PieceOfFurniture;
import com.eteks.sweethome3d.model.Sash;
import com.eteks.sweethome3d.model.TextStyle;
import com.eteks.sweethome3d.model.Transformation;
import java.beans.PropertyChangeEvent;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import org.junit.jupiter.api.Test;

class FurnitureTest {
  /** Long enough for a participant's next flush to reach a held executor's queue. */
  private static final long QUEUED_MS = 150;
  private static final Content ICON = SessionHarness.randomContent("icon", 11);
  private static final Content PLAN_ICON = SessionHarness.randomContent("planIcon", 12);
  private static final Content TEXTURE = SessionHarness.randomContent("wood", 13);
  private static final List<String> IDS = Arrays.asList("table", "door", "lamp", "shelf");
  private static final float[][] ROTATION = {{0, 0, 1}, {0, 1, 0}, {-1, 0, 0}};
  private static final float[][] MATRIX = {{1, 0, 0, 1}, {0, 1, 0, 2}, {0, 0, 1, 3}};

  @Test
  void everyGroupOfEveryClassReachesAGuestWhoJoins() throws Exception {
    try (SessionHarness session = SessionHarness.start(1, host -> {
      Level upstairs = new Level("upstairs", "Upstairs", 262, 15, 240);
      host.home.addLevel(upstairs);
      for (HomePieceOfFurniture piece : newPieces(host)) {
        setEverything(piece);
        host.home.addPieceOfFurniture(piece);
        piece.setLevel(upstairs);
      }
    })) {
      assertEverything(session.guest(1));
      assertAllEqual(session.fingerprints());
    }
  }

  @Test
  void everyGroupOfEveryClassAGuestChangesReachesEveryone() throws Exception {
    try (SessionHarness session = SessionHarness.start(2, host -> {})) {
      SessionHarness.Participant guest = session.guest(1);
      guest.edit(home -> {
        home.addLevel(new Level("upstairs", "Upstairs", 262, 15, 240));
        for (HomePieceOfFurniture piece : newPieces(guest)) {
          home.addPieceOfFurniture(piece);
        }
      });
      session.awaitCalm();
      guest.edit(home -> {
        for (HomePieceOfFurniture piece : home.getFurniture()) {
          setEverything(piece);
          piece.setLevel(home.getLevels().get(0));
        }
      });
      session.awaitCalm();

      for (SessionHarness.Participant participant : session.participants()) {
        assertEverything(participant);
      }
      assertAllEqual(session.fingerprints());
    }
  }

  @Test
  void aPieceThatCannotBeResizedTexturedOrTiltedKeepsItsSizeAndColor() throws Exception {
    try (SessionHarness session = SessionHarness.start(1, host ->
        host.home.addPieceOfFurniture(new HomePieceOfFurniture("rigid", rigid(host))))) {
      session.guest(1).edit(home -> home.addPieceOfFurniture(new HomePieceOfFurniture("rigid2", rigid(session.guest(1)))));
      session.awaitCalm();

      for (SessionHarness.Participant participant : session.participants()) {
        for (String id : Arrays.asList("rigid", "rigid2")) {
          HomePieceOfFurniture piece = participant.piece(id);
          assertFalse(piece.isResizable(), participant.name);
          assertFalse(piece.isTexturable(), participant.name);
          assertFalse(piece.isHorizontallyRotatable(), participant.name);
          assertEquals(33, piece.getWidth(), participant.name);
          assertEquals(44, piece.getDepth(), participant.name);
          assertEquals(55, piece.getHeight(), participant.name);
          assertEquals(0x00ff00, piece.getColor(), participant.name);
        }
      }
      assertAllEqual(session.fingerprints());
    }
  }

  @Test
  void theSendersSizeInPlanOverwritesTheOneComputedFromASizeAppliedInTheSameRun() throws Exception {
    try (SessionHarness session = SessionHarness.start(1, host -> {
      HomePieceOfFurniture chair = new HomePieceOfFurniture("chair", host.newPiece(CHAIR));
      host.home.addPieceOfFurniture(chair);
      // As SH3D's PlanController does, from the 3D model, which here gives another result than the sender's.
      chair.addPropertyChangeListener(event -> {
        if (Arrays.asList("WIDTH", "MODEL_MIRRORED", "PITCH").contains(event.getPropertyName())) {
          chair.setWidthInPlan(chair.getWidth() * 3);
        }
      });
    })) {
      CountDownLatch release = session.host().hold(home -> {});
      session.guest(1).edit(home -> home.getFurniture().get(0).setWidthInPlan(500));
      Thread.sleep(QUEUED_MS);
      session.guest(1).edit(home -> {
        HomePieceOfFurniture chair = home.getFurniture().get(0);
        chair.setWidth(200);
        chair.setModelMirrored(true);
      });
      Thread.sleep(QUEUED_MS);
      release.countDown();
      session.awaitCalm();

      for (SessionHarness.Participant participant : session.participants()) {
        HomePieceOfFurniture chair = participant.piece("chair");
        assertEquals(200, chair.getWidth(), participant.name);
        assertEquals(500, chair.getWidthInPlan(), participant.name);
      }
      assertAllEqual(session.fingerprints());
    }
  }

  @Test
  void aDoorMovedAndBoundToAWallAgainStaysBoundEverywhere() throws Exception {
    try (SessionHarness session = SessionHarness.start(2, FurnitureTest::addBoundDoor)) {
      // As PlanController.adjustPieceOfFurnitureOnWallAt does: setX resets the binding without an event.
      session.guest(1).edit(home -> {
        HomeDoorOrWindow door = (HomeDoorOrWindow) home.getFurniture().get(0);
        door.setX(400);
        door.setBoundToWall(true);
      });
      session.awaitCalm();

      for (SessionHarness.Participant participant : session.participants()) {
        HomeDoorOrWindow door = (HomeDoorOrWindow) participant.piece("door");
        assertEquals(400, door.getX(), participant.name);
        assertTrue(door.isBoundToWall(), participant.name);
      }
      assertAllEqual(session.fingerprints());
    }
  }

  @Test
  void aDoorUnboundByAMoveWithoutEventIsUnboundEverywhere() throws Exception {
    try (SessionHarness session = SessionHarness.start(2, FurnitureTest::addBoundDoor)) {
      session.guest(1).edit(home -> home.getFurniture().get(0).setY(400));
      session.awaitCalm();

      for (SessionHarness.Participant participant : session.participants()) {
        HomeDoorOrWindow door = (HomeDoorOrWindow) participant.piece("door");
        assertEquals(400, door.getY(), participant.name);
        assertFalse(door.isBoundToWall(), participant.name);
      }
      assertAllEqual(session.fingerprints());
    }
  }

  @Test
  void deformationsReachEveryoneThoughSh3dAnnouncesThemAsMaterials() throws Exception {
    try (SessionHarness session = SessionHarness.start(1, host -> host.home.addPieceOfFurniture(
        new HomePieceOfFurniture("chair", host.newPiece(CHAIR))))) {
      String[] announced = new String[1];
      session.guest(1).edit(home -> {
        HomePieceOfFurniture chair = home.getFurniture().get(0);
        chair.addPropertyChangeListener((PropertyChangeEvent event) -> announced[0] = event.getPropertyName());
        chair.setModelTransformations(new Transformation[] {new Transformation("hand", MATRIX)});
      });
      session.awaitCalm();

      assertEquals("MODEL_MATERIALS", announced[0]);
      Transformation received = session.host().piece("chair").getModelTransformations()[0];
      assertEquals("hand", received.getName());
      assertArrayEquals(MATRIX, received.getMatrix());
      assertAllEqual(session.fingerprints());
    }
  }

  /** A piece of each class, with creation fields away from SH3D's defaults. */
  private static List<HomePieceOfFurniture> newPieces(SessionHarness.Participant participant) {
    Content model = participant.preferences.getFurnitureCatalog().getPieceOfFurnitureWithId(CHAIR).getModel();
    HomePieceOfFurniture table = new HomePieceOfFurniture("table", new CatalogPieceOfFurniture("x#table", "Table",
        null, null, null, null, null, null, null, null, model, 80, 60, 70, 0, 0.75f, true, null, ROTATION, 0, 1234L,
        null, true, true, true, true, null, null, null, null, null));
    HomeDoorOrWindow door = new HomeDoorOrWindow("door", new CatalogDoorOrWindow("x#door", "Door", null, null, null,
        null, null, null, null, null, model, 90, 20, 210, 0, 0.5f, true, null, 0.4f, 0.1f, true, true, new Sash[0],
        ROTATION, 0, 2345L, null, true, true, true, null, null, null, null, null));
    HomeLight lamp = new HomeLight("lamp", new CatalogLight("x#lamp", "Lamp", null, null, null, null, null, null, null,
        null, model, 30, 30, 50, 0, 0.6f, true, new LightSource[0], null, null, ROTATION, 0, 3456L, null, true, true,
        true, true, null, null, null, null, null));
    HomeShelfUnit shelf = new HomeShelfUnit("shelf", new CatalogShelfUnit("x#shelf", "Shelf", null, null, null, null,
        null, null, null, null, model, 100, 40, 180, 0, 0.9f, new float[0], new BoxBounds[0], true, null, ROTATION, 0,
        4567L, null, true, true, true, true, null, null, null, null, null));
    List<HomePieceOfFurniture> pieces = Arrays.asList(table, door, lamp, shelf);
    for (HomePieceOfFurniture piece : pieces) {
      piece.setModelCenteredAtOrigin(false);
    }
    return pieces;
  }

  private static CatalogPieceOfFurniture rigid(SessionHarness.Participant participant) {
    return new CatalogPieceOfFurniture("x#rigid", "Rigid", null, null, null, null, null, null, null, null,
        participant.preferences.getFurnitureCatalog().getPieceOfFurnitureWithId(CHAIR).getModel(), 33, 44, 55, 0, 0,
        true, null, ROTATION, 0, null, null, false, false, false, false, null, null, null, null, null) {
      @Override
      public Integer getColor() {
        return 0x00ff00;
      }
    };
  }

  private static void addBoundDoor(SessionHarness.Participant host) {
    HomeDoorOrWindow door = (HomeDoorOrWindow) newPieces(host).get(1);
    host.home.addPieceOfFurniture(door);
    door.setBoundToWall(true);
  }

  /** Every group away from its default value, the binding to a wall last since moving a door resets it. */
  private static void setEverything(HomePieceOfFurniture piece) {
    piece.setCatalogId("x#custom");
    piece.setName("Desk");
    piece.setNameVisible(true);
    piece.setNameXOffset(5);
    piece.setNameYOffset(-6);
    piece.setNameStyle(new TextStyle("Serif", 18, true, false, TextStyle.Alignment.LEFT));
    piece.setNameAngle(0.5f);
    piece.setDescription("description");
    piece.setInformation("information");
    piece.setCreator("creator");
    piece.setLicense("license");
    piece.setIcon(ICON);
    piece.setPlanIcon(PLAN_ICON);
    piece.setModelRotation(new float[][] {{1, 0, 0}, {0, 0, -1}, {0, 1, 0}});
    piece.setModelFlags(PieceOfFurniture.SHOW_BACK_FACE | PieceOfFurniture.HIDE_EDGE_COLOR_MATERIAL);
    piece.setWidth(111);
    piece.setDepth(66);
    piece.setHeight(77);
    piece.setModelMirrored(true);
    if (piece.isHorizontallyRotatable()) {
      piece.setPitch(0.2f);
      piece.setRoll(0.3f);
    }
    piece.setX(10);
    piece.setY(20);
    piece.setAngle(1);
    piece.setElevation(30);
    piece.setWidthInPlan(112);
    piece.setDepthInPlan(67);
    piece.setHeightInPlan(78);
    piece.setColor(0x123456);
    piece.setTexture(texture());
    piece.setModelMaterials(new HomeMaterial[] {new HomeMaterial("wood", "wood#1", 0xabcdef, texture(), 0.4f)});
    piece.setShininess(0.25f);
    piece.setModelTransformations(new Transformation[] {new Transformation("hand", MATRIX)});
    piece.setStaircaseCutOutShape("M0,0 L1,0 L1,1 Z");
    piece.setVisible(false);
    piece.setMovable(false);
    piece.setPrice(new BigDecimal("12.50"));
    piece.setValueAddedTaxPercentage(new BigDecimal("0.2"));
    piece.setCurrency("EUR");
    if (piece instanceof HomeDoorOrWindow) {
      HomeDoorOrWindow door = (HomeDoorOrWindow) piece;
      door.setWallThickness(0.5f);
      door.setWallDistance(0.15f);
      door.setWallWidth(0.9f);
      door.setWallLeft(0.05f);
      door.setWallHeight(0.95f);
      door.setWallTop(0.02f);
      door.setSashes(new Sash[] {new Sash(0.1f, 0.2f, 0.8f, 0, 1.5f)});
      door.setCutOutShape("M0,0 L1,0 L1,0.5 Z");
      door.setWallCutOutOnBothSides(false);
      door.setWidthDepthDeformable(false);
      door.setBoundToWall(true);
    } else if (piece instanceof HomeLight) {
      HomeLight light = (HomeLight) piece;
      light.setPower(0.8f);
      light.setLightSources(new LightSource[] {new LightSource(0.5f, 0.5f, 0.9f, 0xffeedd, 0.1f)});
      light.setLightSourceMaterialNames(new String[] {"bulb"});
    } else if (piece instanceof HomeShelfUnit) {
      HomeShelfUnit shelf = (HomeShelfUnit) piece;
      shelf.setShelfElevations(new float[] {0.3f, 0.6f});
      shelf.setShelfBoxes(new BoxBounds[] {new BoxBounds(0, 0, 0, 1, 1, 0.3f)});
    }
  }

  private static void assertEverything(SessionHarness.Participant participant) throws Exception {
    participant.edit(home -> {
      for (String id : IDS) {
        String name = participant.name + " " + id;
        HomePieceOfFurniture piece = home.getFurniture().stream().filter(p -> p.getId().equals(id)).findFirst().get();
        assertEquals(IDS.indexOf(id), home.getFurniture().indexOf(piece), name);
        assertEquals("upstairs", piece.getLevel().getId(), name);
        assertTrue(piece.isResizable() && piece.isDeformable() && piece.isTexturable(), name);
        assertEquals(!id.equals("door"), piece.isHorizontallyRotatable(), name);
        assertEquals(id.equals("door"), piece.isDoorOrWindow(), name);
        assertEquals(Arrays.asList(0.75f, 0.5f, 0.6f, 0.9f).get(IDS.indexOf(id)), piece.getDropOnTopElevation(), name);
        assertEquals(Arrays.asList(1234L, 2345L, 3456L, 4567L).get(IDS.indexOf(id)), piece.getModelSize(), name);
        assertFalse(piece.isModelCenteredAtOrigin(), name);
        assertEquals("x#custom", piece.getCatalogId(), name);
        assertEquals("Desk", piece.getName(), name);
        assertTrue(piece.isNameVisible(), name);
        assertEquals(5, piece.getNameXOffset(), name);
        assertEquals(-6, piece.getNameYOffset(), name);
        assertEquals("Serif", piece.getNameStyle().getFontName(), name);
        assertEquals(18, piece.getNameStyle().getFontSize(), name);
        assertTrue(piece.getNameStyle().isBold(), name);
        assertFalse(piece.getNameStyle().isItalic(), name);
        assertEquals(TextStyle.Alignment.LEFT, piece.getNameStyle().getAlignment(), name);
        assertEquals(0.5f, piece.getNameAngle(), name);
        assertEquals("description", piece.getDescription(), name);
        assertEquals("information", piece.getInformation(), name);
        assertEquals("creator", piece.getCreator(), name);
        assertEquals("license", piece.getLicense(), name);
        assertArrayEquals(digest(ICON), digest(piece.getIcon()), name);
        assertArrayEquals(digest(PLAN_ICON), digest(piece.getPlanIcon()), name);
        assertArrayEquals(new float[][] {{1, 0, 0}, {0, 0, -1}, {0, 1, 0}}, piece.getModelRotation(), name);
        assertEquals(PieceOfFurniture.SHOW_BACK_FACE | PieceOfFurniture.HIDE_EDGE_COLOR_MATERIAL,
            piece.getModelFlags(), name);
        assertEquals(111, piece.getWidth(), name);
        assertEquals(66, piece.getDepth(), name);
        assertEquals(77, piece.getHeight(), name);
        assertTrue(piece.isModelMirrored(), name);
        assertEquals(id.equals("door") ? 0 : 0.2f, piece.getPitch(), name);
        assertEquals(id.equals("door") ? 0 : 0.3f, piece.getRoll(), name);
        assertEquals(10, piece.getX(), name);
        assertEquals(20, piece.getY(), name);
        assertEquals(1, piece.getAngle(), name);
        assertEquals(30, piece.getElevation(), name);
        assertEquals(112, piece.getWidthInPlan(), name);
        assertEquals(67, piece.getDepthInPlan(), name);
        assertEquals(78, piece.getHeightInPlan(), name);
        assertEquals(0x123456, piece.getColor(), name);
        assertTexture(piece.getTexture(), name);
        HomeMaterial material = piece.getModelMaterials()[0];
        assertEquals(1, piece.getModelMaterials().length, name);
        assertEquals("wood", material.getName(), name);
        assertEquals("wood#1", material.getKey(), name);
        assertEquals(0xabcdef, material.getColor(), name);
        assertTexture(material.getTexture(), name);
        assertEquals(0.4f, material.getShininess(), name);
        assertEquals(0.25f, piece.getShininess(), name);
        assertEquals("hand", piece.getModelTransformations()[0].getName(), name);
        assertArrayEquals(MATRIX, piece.getModelTransformations()[0].getMatrix(), name);
        assertEquals("M0,0 L1,0 L1,1 Z", piece.getStaircaseCutOutShape(), name);
        assertFalse(piece.isVisible(), name);
        assertFalse(piece.isMovable(), name);
        assertEquals(new BigDecimal("12.50"), piece.getPrice(), name);
        assertEquals(new BigDecimal("0.2"), piece.getValueAddedTaxPercentage(), name);
        assertEquals("EUR", piece.getCurrency(), name);
        if (id.equals("door")) {
          HomeDoorOrWindow door = (HomeDoorOrWindow) piece;
          assertEquals(0.5f, door.getWallThickness(), name);
          assertEquals(0.15f, door.getWallDistance(), name);
          assertEquals(0.9f, door.getWallWidth(), name);
          assertEquals(0.05f, door.getWallLeft(), name);
          assertEquals(0.95f, door.getWallHeight(), name);
          assertEquals(0.02f, door.getWallTop(), name);
          Sash sash = door.getSashes()[0];
          assertEquals(Arrays.asList(0.1f, 0.2f, 0.8f, 0f, 1.5f), Arrays.asList(sash.getXAxis(), sash.getYAxis(),
              sash.getWidth(), sash.getStartAngle(), sash.getEndAngle()), name);
          assertEquals("M0,0 L1,0 L1,0.5 Z", door.getCutOutShape(), name);
          assertFalse(door.isWallCutOutOnBothSides(), name);
          assertFalse(door.isWidthDepthDeformable(), name);
          assertTrue(door.isBoundToWall(), name);
        } else if (id.equals("lamp")) {
          HomeLight light = (HomeLight) piece;
          assertEquals(0.8f, light.getPower(), name);
          LightSource source = light.getLightSources()[0];
          assertEquals(Arrays.asList(0.5f, 0.5f, 0.9f, 0.1f),
              Arrays.asList(source.getX(), source.getY(), source.getZ(), source.getDiameter()), name);
          assertEquals(0xffeedd, source.getColor(), name);
          assertArrayEquals(new String[] {"bulb"}, light.getLightSourceMaterialNames(), name);
        } else if (id.equals("shelf")) {
          HomeShelfUnit shelf = (HomeShelfUnit) piece;
          assertArrayEquals(new float[] {0.3f, 0.6f}, shelf.getShelfElevations(), name);
          BoxBounds box = shelf.getShelfBoxes()[0];
          assertEquals(Arrays.asList(0f, 0f, 0f, 1f, 1f, 0.3f), Arrays.asList(box.getXLower(), box.getYLower(),
              box.getZLower(), box.getXUpper(), box.getYUpper(), box.getZUpper()), name);
        }
      }
    });
  }

  private static void assertTexture(HomeTexture texture, String name) {
    assertEquals("Oak", texture.getName(), name);
    assertEquals("x#oak", texture.getCatalogId(), name);
    assertEquals(0.3f, texture.getAngle(), name);
    assertArrayEquals(digest(TEXTURE), digest(texture.getImage()), name);
  }

  private static HomeTexture texture() {
    return new HomeTexture(new CatalogTexture("x#oak", "Oak", TEXTURE, 100, 120, "tester"), 5, 6, 0.3f, 1.5f, true,
        false);
  }

  private static byte[] digest(Content content) {
    return ContentDigestManager.getInstance().getContentDigest(content);
  }

  private static void assertAllEqual(List<String> fingerprints) {
    assertEquals(Collections.nCopies(fingerprints.size(), fingerprints.get(0)), fingerprints);
  }
}
