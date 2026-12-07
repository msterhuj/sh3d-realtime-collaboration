package sh3drealtime.sync;

import com.eteks.sweethome3d.model.BackgroundImage;
import com.eteks.sweethome3d.model.Baseboard;
import com.eteks.sweethome3d.model.BoxBounds;
import com.eteks.sweethome3d.model.Camera;
import com.eteks.sweethome3d.model.CatalogTexture;
import com.eteks.sweethome3d.model.CollectionListener;
import com.eteks.sweethome3d.model.Compass;
import com.eteks.sweethome3d.model.Content;
import com.eteks.sweethome3d.model.DimensionLine;
import com.eteks.sweethome3d.model.DoorOrWindow;
import com.eteks.sweethome3d.model.Home;
import com.eteks.sweethome3d.model.HomeDoorOrWindow;
import com.eteks.sweethome3d.model.HomeEnvironment;
import com.eteks.sweethome3d.model.HomeFurnitureGroup;
import com.eteks.sweethome3d.model.HomeLight;
import com.eteks.sweethome3d.model.HomeMaterial;
import com.eteks.sweethome3d.model.HomeObject;
import com.eteks.sweethome3d.model.HomePieceOfFurniture;
import com.eteks.sweethome3d.model.HomePrint;
import com.eteks.sweethome3d.model.HomeShelfUnit;
import com.eteks.sweethome3d.model.HomeTexture;
import com.eteks.sweethome3d.model.Label;
import com.eteks.sweethome3d.model.Level;
import com.eteks.sweethome3d.model.Light;
import com.eteks.sweethome3d.model.LightSource;
import com.eteks.sweethome3d.model.ObserverCamera;
import com.eteks.sweethome3d.model.PieceOfFurniture;
import com.eteks.sweethome3d.model.Polyline;
import com.eteks.sweethome3d.model.Room;
import com.eteks.sweethome3d.model.Sash;
import com.eteks.sweethome3d.model.ShelfUnit;
import com.eteks.sweethome3d.model.TextStyle;
import com.eteks.sweethome3d.model.TextureImage;
import com.eteks.sweethome3d.model.Transformation;
import com.eteks.sweethome3d.model.UserPreferences;
import com.eteks.sweethome3d.model.Wall;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.lang.reflect.Array;
import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Predicate;
import sh3drealtime.content.SharedContent;

/**
 * The synchronized model as data (.scratch/sync-temps-reel/table-proprietes.md). It alone drives the codec,
 * creation, comparison, application and fingerprint.
 */
final class PropertyTable {
  /** Prefix of the home properties this plug-in writes. */
  static final String PLUGIN_KEY_PREFIX = "sh3drealtime.";
  /** A received value the receiver cannot use, as an unknown wall pattern: its property is left as is. */
  static final Object IGNORED = new Object();
  /** The index of {@link #CONTAINER} in the groups of furniture. */
  static final int CONTAINER_GROUP = 0;
  /**
   * First group of every piece of furniture: the id of its group, null at the top of the home, and its index there.
   * {@code SyncedHome} reads and writes it, from a table of the home's furniture.
   */
  static final Group CONTAINER = group("container",
      property("parent", Type.PIECE, null, null), property("index", Type.INT, null, null));

  private PropertyTable() {}

  enum Kind {
    HOME(Home.class,
        group("basePlanLocked", property("basePlanLocked", Type.BOOLEAN, Home::isBasePlanLocked, Home::setBasePlanLocked)),
        group("backgroundImage",
            property("backgroundImage", Type.BACKGROUND_IMAGE, Home::getBackgroundImage, Home::setBackgroundImage)),
        group("print", property("print", Type.PRINT, Home::getPrint, Home::setPrint)),
        group("storedCameras", property("storedCameras", Type.CAMERAS, Home::getStoredCameras, Home::setStoredCameras))) {
      @Override
      Object fixed(Home home) {
        return home;
      }
    },
    ENVIRONMENT(HomeEnvironment.class,
        group("ground",
            property("groundColor", Type.INT, HomeEnvironment::getGroundColor, HomeEnvironment::setGroundColor),
            property("groundTexture", Type.TEXTURE, HomeEnvironment::getGroundTexture, HomeEnvironment::setGroundTexture)),
        group("backgroundImageVisibleOnGround3D",
            property("backgroundImageVisibleOnGround3D", Type.BOOLEAN,
                HomeEnvironment::isBackgroundImageVisibleOnGround3D, HomeEnvironment::setBackgroundImageVisibleOnGround3D)),
        group("sky",
            property("skyColor", Type.INT, HomeEnvironment::getSkyColor, HomeEnvironment::setSkyColor),
            property("skyTexture", Type.TEXTURE, HomeEnvironment::getSkyTexture, HomeEnvironment::setSkyTexture)),
        group("lightColor", property("lightColor", Type.INT, HomeEnvironment::getLightColor, HomeEnvironment::setLightColor)),
        group("ceilingLightColor", property("ceilingLightColor", Type.INT,
            HomeEnvironment::getCeillingLightColor, HomeEnvironment::setCeillingLightColor)),
        group("wallsAlpha", property("wallsAlpha", Type.FLOAT, HomeEnvironment::getWallsAlpha, HomeEnvironment::setWallsAlpha)),
        group("drawingMode", property("drawingMode", Type.STRING, (HomeEnvironment e) -> e.getDrawingMode().name(),
            (HomeEnvironment e, String v) -> e.setDrawingMode(HomeEnvironment.DrawingMode.valueOf(v)))),
        group("subpartSizeUnderLight", property("subpartSizeUnderLight", Type.FLOAT,
            HomeEnvironment::getSubpartSizeUnderLight, HomeEnvironment::setSubpartSizeUnderLight)),
        group("observerCameraElevationAdjusted", property("observerCameraElevationAdjusted", Type.BOOLEAN,
            HomeEnvironment::isObserverCameraElevationAdjusted, HomeEnvironment::setObserverCameraElevationAdjusted)),
        group("videoCameraPath", property("videoCameraPath", Type.CAMERAS,
            HomeEnvironment::getVideoCameraPath, HomeEnvironment::setVideoCameraPath))) {
      @Override
      Object fixed(Home home) {
        return home.getEnvironment();
      }
    },
    COMPASS(Compass.class,
        group("position",
            property("x", Type.FLOAT, Compass::getX, Compass::setX),
            property("y", Type.FLOAT, Compass::getY, Compass::setY)),
        group("diameter", property("diameter", Type.FLOAT, Compass::getDiameter, Compass::setDiameter)),
        group("visible", property("visible", Type.BOOLEAN, Compass::isVisible, Compass::setVisible)),
        group("northDirection", property("northDirection", Type.FLOAT, Compass::getNorthDirection, Compass::setNorthDirection)),
        group("geolocation",
            property("latitude", Type.FLOAT, Compass::getLatitude, Compass::setLatitude),
            property("longitude", Type.FLOAT, Compass::getLongitude, Compass::setLongitude),
            property("timeZone", Type.STRING, Compass::getTimeZone, Compass::setTimeZone))) {
      @Override
      Object fixed(Home home) {
        return home.getCompass();
      }
    },
    LEVEL(Level.class,
        new Property[] {
            property("name", Type.STRING, Level::getName, null),
            property("elevation", Type.FLOAT, Level::getElevation, null),
            property("floorThickness", Type.FLOAT, Level::getFloorThickness, null),
            property("height", Type.FLOAT, Level::getHeight, null)},
        group("name", property("name", Type.STRING, Level::getName, Level::setName)),
        group("elevation", property("elevation", Type.FLOAT, Level::getElevation, Level::setElevation)),
        group("elevationIndex", property("elevationIndex", Type.INT, Level::getElevationIndex, Level::setElevationIndex)),
        group("floorThickness", property("floorThickness", Type.FLOAT, Level::getFloorThickness, Level::setFloorThickness)),
        group("height", property("height", Type.FLOAT, Level::getHeight, Level::setHeight)),
        group("backgroundImage",
            property("backgroundImage", Type.BACKGROUND_IMAGE, Level::getBackgroundImage, Level::setBackgroundImage)),
        group("viewable", property("viewable", Type.BOOLEAN, Level::isViewable, Level::setViewable))) {
      @Override
      HomeObject create(String id, Object[] creation, Object[][] groups, UserPreferences preferences) {
        return new Level(id, (String) creation[0], (Float) creation[1], (Float) creation[2], (Float) creation[3]);
      }

      @Override
      List<Level> objects(Home home) {
        return home.getLevels();
      }

      /** Levels are kept sorted by elevation: the index is ignored. */
      @Override
      void add(Home home, HomeObject object, int index) {
        home.addLevel((Level) object);
      }

      @Override
      void remove(Home home, HomeObject object) {
        home.deleteLevel((Level) object);
      }

      @Override
      Runnable listen(Home home, CollectionListener<HomeObject> listener) {
        CollectionListener<Level> levelsListener = cast(listener);
        home.addLevelsListener(levelsListener);
        return () -> home.removeLevelsListener(levelsListener);
      }
    },
    WALL(Wall.class,
        new Property[] {
            property("xStart", Type.FLOAT, Wall::getXStart, null),
            property("yStart", Type.FLOAT, Wall::getYStart, null),
            property("xEnd", Type.FLOAT, Wall::getXEnd, null),
            property("yEnd", Type.FLOAT, Wall::getYEnd, null),
            property("thickness", Type.FLOAT, Wall::getThickness, null),
            property("height", Type.NULLABLE_FLOAT, Wall::getHeight, null)},
        group("start",
            property("xStart", Type.FLOAT, Wall::getXStart, Wall::setXStart),
            property("yStart", Type.FLOAT, Wall::getYStart, Wall::setYStart),
            property("wallAtStart", Type.WALL, Wall::getWallAtStart, Wall::setWallAtStart)),
        group("end",
            property("xEnd", Type.FLOAT, Wall::getXEnd, Wall::setXEnd),
            property("yEnd", Type.FLOAT, Wall::getYEnd, Wall::setYEnd),
            property("wallAtEnd", Type.WALL, Wall::getWallAtEnd, Wall::setWallAtEnd)),
        group("arcExtent", property("arcExtent", Type.NULLABLE_FLOAT, Wall::getArcExtent, Wall::setArcExtent)),
        group("thickness", property("thickness", Type.FLOAT, Wall::getThickness, Wall::setThickness)),
        group("height",
            property("height", Type.NULLABLE_FLOAT, Wall::getHeight, Wall::setHeight),
            property("heightAtEnd", Type.NULLABLE_FLOAT, Wall::getHeightAtEnd, Wall::setHeightAtEnd)),
        group("leftSide",
            property("leftSideColor", Type.NULLABLE_INT, Wall::getLeftSideColor, Wall::setLeftSideColor),
            property("leftSideTexture", Type.TEXTURE, Wall::getLeftSideTexture, Wall::setLeftSideTexture)),
        group("leftSideShininess",
            property("leftSideShininess", Type.FLOAT, Wall::getLeftSideShininess, Wall::setLeftSideShininess)),
        group("leftSideBaseboard",
            property("leftSideBaseboard", Type.BASEBOARD, Wall::getLeftSideBaseboard, Wall::setLeftSideBaseboard)),
        group("rightSide",
            property("rightSideColor", Type.NULLABLE_INT, Wall::getRightSideColor, Wall::setRightSideColor),
            property("rightSideTexture", Type.TEXTURE, Wall::getRightSideTexture, Wall::setRightSideTexture)),
        group("rightSideShininess",
            property("rightSideShininess", Type.FLOAT, Wall::getRightSideShininess, Wall::setRightSideShininess)),
        group("rightSideBaseboard",
            property("rightSideBaseboard", Type.BASEBOARD, Wall::getRightSideBaseboard, Wall::setRightSideBaseboard)),
        group("pattern", property("pattern", Type.PATTERN, Wall::getPattern, Wall::setPattern)),
        group("topColor", property("topColor", Type.NULLABLE_INT, Wall::getTopColor, Wall::setTopColor)),
        group("level", property("level", Type.LEVEL, Wall::getLevel, Wall::setLevel))) {
      @Override
      HomeObject create(String id, Object[] creation, Object[][] groups, UserPreferences preferences) {
        Float height = (Float) creation[5];
        return new Wall(id, (Float) creation[0], (Float) creation[1], (Float) creation[2], (Float) creation[3],
            (Float) creation[4], height == null ? 0 : height);
      }

      @Override
      List<Wall> objects(Home home) {
        return new ArrayList<>(home.getWalls());
      }

      /** Added last: SH3D takes no index. */
      @Override
      void add(Home home, HomeObject object, int index) {
        home.addWall((Wall) object);
      }

      @Override
      void remove(Home home, HomeObject object) {
        home.deleteWall((Wall) object);
      }

      @Override
      Runnable listen(Home home, CollectionListener<HomeObject> listener) {
        CollectionListener<Wall> wallsListener = cast(listener);
        home.addWallsListener(wallsListener);
        return () -> home.removeWallsListener(wallsListener);
      }
    },
    ROOM(Room.class,
        new Property[] {property("points", Type.POINTS, Room::getPoints, null)},
        group("points", property("points", Type.POINTS, Room::getPoints, Room::setPoints)),
        group("name", property("name", Type.STRING, Room::getName, Room::setName)),
        group("namePosition",
            property("nameXOffset", Type.FLOAT, Room::getNameXOffset, Room::setNameXOffset),
            property("nameYOffset", Type.FLOAT, Room::getNameYOffset, Room::setNameYOffset)),
        group("nameStyle", property("nameStyle", Type.TEXT_STYLE, Room::getNameStyle, Room::setNameStyle)),
        group("nameAngle", property("nameAngle", Type.FLOAT, Room::getNameAngle, Room::setNameAngle)),
        group("areaVisible", property("areaVisible", Type.BOOLEAN, Room::isAreaVisible, Room::setAreaVisible)),
        group("areaPosition",
            property("areaXOffset", Type.FLOAT, Room::getAreaXOffset, Room::setAreaXOffset),
            property("areaYOffset", Type.FLOAT, Room::getAreaYOffset, Room::setAreaYOffset)),
        group("areaStyle", property("areaStyle", Type.TEXT_STYLE, Room::getAreaStyle, Room::setAreaStyle)),
        group("areaAngle", property("areaAngle", Type.FLOAT, Room::getAreaAngle, Room::setAreaAngle)),
        group("floorVisible", property("floorVisible", Type.BOOLEAN, Room::isFloorVisible, Room::setFloorVisible)),
        group("floor",
            property("floorColor", Type.NULLABLE_INT, Room::getFloorColor, Room::setFloorColor),
            property("floorTexture", Type.TEXTURE, Room::getFloorTexture, Room::setFloorTexture)),
        group("floorShininess",
            property("floorShininess", Type.FLOAT, Room::getFloorShininess, Room::setFloorShininess)),
        group("ceilingVisible",
            property("ceilingVisible", Type.BOOLEAN, Room::isCeilingVisible, Room::setCeilingVisible)),
        group("ceiling",
            property("ceilingColor", Type.NULLABLE_INT, Room::getCeilingColor, Room::setCeilingColor),
            property("ceilingTexture", Type.TEXTURE, Room::getCeilingTexture, Room::setCeilingTexture)),
        group("ceilingShininess",
            property("ceilingShininess", Type.FLOAT, Room::getCeilingShininess, Room::setCeilingShininess)),
        group("ceilingFlat", property("ceilingFlat", Type.BOOLEAN, Room::isCeilingFlat, Room::setCeilingFlat)),
        group("level", property("level", Type.LEVEL, Room::getLevel, Room::setLevel))) {
      @Override
      HomeObject create(String id, Object[] creation, Object[][] groups, UserPreferences preferences) {
        return new Room(id, (float[][]) creation[0]);
      }

      @Override
      List<Room> objects(Home home) {
        return home.getRooms();
      }

      /** At the index: rooms are drawn in collection order. */
      @Override
      void add(Home home, HomeObject object, int index) {
        home.addRoom((Room) object, index);
      }

      @Override
      void remove(Home home, HomeObject object) {
        home.deleteRoom((Room) object);
      }

      @Override
      Runnable listen(Home home, CollectionListener<HomeObject> listener) {
        CollectionListener<Room> roomsListener = cast(listener);
        home.addRoomsListener(roomsListener);
        return () -> home.removeRoomsListener(roomsListener);
      }
    },
    POLYLINE(Polyline.class,
        new Property[] {property("points", Type.POINTS, Polyline::getPoints, null)},
        group("points", property("points", Type.POINTS, Polyline::getPoints, Polyline::setPoints)),
        group("thickness", property("thickness", Type.FLOAT, Polyline::getThickness, Polyline::setThickness)),
        group("capStyle", property("capStyle", Type.STRING, (Polyline p) -> p.getCapStyle().name(),
            (Polyline p, String v) -> p.setCapStyle(Polyline.CapStyle.valueOf(v)))),
        group("joinStyle", property("joinStyle", Type.STRING, (Polyline p) -> p.getJoinStyle().name(),
            (Polyline p, String v) -> p.setJoinStyle(Polyline.JoinStyle.valueOf(v)))),
        group("startArrowStyle", property("startArrowStyle", Type.STRING, (Polyline p) -> p.getStartArrowStyle().name(),
            (Polyline p, String v) -> p.setStartArrowStyle(Polyline.ArrowStyle.valueOf(v)))),
        group("endArrowStyle", property("endArrowStyle", Type.STRING, (Polyline p) -> p.getEndArrowStyle().name(),
            (Polyline p, String v) -> p.setEndArrowStyle(Polyline.ArrowStyle.valueOf(v)))),
        group("dash",
            property("dashStyle", Type.STRING, (Polyline p) -> p.getDashStyle().name(),
                (Polyline p, String v) -> p.setDashStyle(Polyline.DashStyle.valueOf(v))),
            // A predefined style gives its own pattern; a customized one may have none yet.
            property("dashPattern", Type.FLOATS, Polyline::getDashPattern, (Polyline p, float[] v) -> {
              if (p.getDashStyle() == Polyline.DashStyle.CUSTOMIZED && v != null) {
                p.setDashPattern(v);
              }
            })),
        group("dashOffset", property("dashOffset", Type.FLOAT, Polyline::getDashOffset, Polyline::setDashOffset)),
        group("closedPath", property("closedPath", Type.BOOLEAN, Polyline::isClosedPath, Polyline::setClosedPath)),
        group("color", property("color", Type.INT, Polyline::getColor, Polyline::setColor)),
        // setVisibleIn3D resets the elevation without event; setElevation is ignored while not visible in 3D.
        group("3D",
            property("visibleIn3D", Type.BOOLEAN, Polyline::isVisibleIn3D, Polyline::setVisibleIn3D),
            property("elevation", Type.FLOAT, Polyline::getElevation, Polyline::setElevation)),
        group("level", property("level", Type.LEVEL, Polyline::getLevel, Polyline::setLevel))) {
      @Override
      HomeObject create(String id, Object[] creation, Object[][] groups, UserPreferences preferences) {
        return new Polyline(id, (float[][]) creation[0]);
      }

      @Override
      List<Polyline> objects(Home home) {
        return home.getPolylines();
      }

      @Override
      void add(Home home, HomeObject object, int index) {
        home.addPolyline((Polyline) object, index);
      }

      @Override
      void remove(Home home, HomeObject object) {
        home.deletePolyline((Polyline) object);
      }

      @Override
      Runnable listen(Home home, CollectionListener<HomeObject> listener) {
        CollectionListener<Polyline> polylinesListener = cast(listener);
        home.addPolylinesListener(polylinesListener);
        return () -> home.removePolylinesListener(polylinesListener);
      }
    },
    DIMENSION_LINE(DimensionLine.class,
        new Property[] {
            property("xStart", Type.FLOAT, DimensionLine::getXStart, null),
            property("yStart", Type.FLOAT, DimensionLine::getYStart, null),
            property("elevationStart", Type.FLOAT, DimensionLine::getElevationStart, null),
            property("xEnd", Type.FLOAT, DimensionLine::getXEnd, null),
            property("yEnd", Type.FLOAT, DimensionLine::getYEnd, null),
            property("elevationEnd", Type.FLOAT, DimensionLine::getElevationEnd, null),
            property("offset", Type.FLOAT, DimensionLine::getOffset, null)},
        group("start",
            property("xStart", Type.FLOAT, DimensionLine::getXStart, DimensionLine::setXStart),
            property("yStart", Type.FLOAT, DimensionLine::getYStart, DimensionLine::setYStart),
            property("elevationStart", Type.FLOAT, DimensionLine::getElevationStart, DimensionLine::setElevationStart)),
        group("end",
            property("xEnd", Type.FLOAT, DimensionLine::getXEnd, DimensionLine::setXEnd),
            property("yEnd", Type.FLOAT, DimensionLine::getYEnd, DimensionLine::setYEnd),
            property("elevationEnd", Type.FLOAT, DimensionLine::getElevationEnd, DimensionLine::setElevationEnd)),
        group("offset", property("offset", Type.FLOAT, DimensionLine::getOffset, DimensionLine::setOffset)),
        group("endMarkSize",
            property("endMarkSize", Type.FLOAT, DimensionLine::getEndMarkSize, DimensionLine::setEndMarkSize)),
        group("pitch", property("pitch", Type.FLOAT, DimensionLine::getPitch, DimensionLine::setPitch)),
        group("lengthStyle",
            property("lengthStyle", Type.TEXT_STYLE, DimensionLine::getLengthStyle, DimensionLine::setLengthStyle)),
        group("color", property("color", Type.NULLABLE_INT, DimensionLine::getColor, DimensionLine::setColor)),
        group("visibleIn3D",
            property("visibleIn3D", Type.BOOLEAN, DimensionLine::isVisibleIn3D, DimensionLine::setVisibleIn3D)),
        group("level", property("level", Type.LEVEL, DimensionLine::getLevel, DimensionLine::setLevel))) {
      @Override
      HomeObject create(String id, Object[] creation, Object[][] groups, UserPreferences preferences) {
        return new DimensionLine(id, (Float) creation[0], (Float) creation[1], (Float) creation[2],
            (Float) creation[3], (Float) creation[4], (Float) creation[5], (Float) creation[6]);
      }

      @Override
      List<DimensionLine> objects(Home home) {
        return new ArrayList<>(home.getDimensionLines());
      }

      /** Added last: SH3D takes no index. */
      @Override
      void add(Home home, HomeObject object, int index) {
        home.addDimensionLine((DimensionLine) object);
      }

      @Override
      void remove(Home home, HomeObject object) {
        home.deleteDimensionLine((DimensionLine) object);
      }

      @Override
      Runnable listen(Home home, CollectionListener<HomeObject> listener) {
        CollectionListener<DimensionLine> dimensionLinesListener = cast(listener);
        home.addDimensionLinesListener(dimensionLinesListener);
        return () -> home.removeDimensionLinesListener(dimensionLinesListener);
      }
    },
    LABEL(Label.class,
        new Property[] {
            property("text", Type.STRING, Label::getText, null),
            property("x", Type.FLOAT, Label::getX, null),
            property("y", Type.FLOAT, Label::getY, null)},
        group("text", property("text", Type.STRING, Label::getText, Label::setText)),
        group("position",
            property("x", Type.FLOAT, Label::getX, Label::setX),
            property("y", Type.FLOAT, Label::getY, Label::setY)),
        group("elevation", property("elevation", Type.FLOAT, Label::getElevation, Label::setElevation)),
        group("style", property("style", Type.TEXT_STYLE, Label::getStyle, Label::setStyle)),
        group("color", property("color", Type.NULLABLE_INT, Label::getColor, Label::setColor)),
        group("outlineColor",
            property("outlineColor", Type.NULLABLE_INT, Label::getOutlineColor, Label::setOutlineColor)),
        group("angle", property("angle", Type.FLOAT, Label::getAngle, Label::setAngle)),
        group("pitch", property("pitch", Type.NULLABLE_FLOAT, Label::getPitch, Label::setPitch)),
        group("level", property("level", Type.LEVEL, Label::getLevel, Label::setLevel))) {
      @Override
      HomeObject create(String id, Object[] creation, Object[][] groups, UserPreferences preferences) {
        return new Label(id, (String) creation[0], (Float) creation[1], (Float) creation[2]);
      }

      @Override
      List<Label> objects(Home home) {
        return new ArrayList<>(home.getLabels());
      }

      /** Added last: SH3D takes no index. */
      @Override
      void add(Home home, HomeObject object, int index) {
        home.addLabel((Label) object);
      }

      @Override
      void remove(Home home, HomeObject object) {
        home.deleteLabel((Label) object);
      }

      @Override
      Runnable listen(Home home, CollectionListener<HomeObject> listener) {
        CollectionListener<Label> labelsListener = cast(listener);
        home.addLabelsListener(labelsListener);
        return () -> home.removeLabelsListener(labelsListener);
      }
    },
    PIECE_OF_FURNITURE(null, HomePieceOfFurniture.class, PieceOfFurniture.class, HomePieceOfFurniture::new) {
      @Override
      List<HomePieceOfFurniture> objects(Home home) {
        return home.getFurniture();
      }

      @Override
      void add(Home home, HomeObject object, int index) {
        home.addPieceOfFurniture((HomePieceOfFurniture) object, index);
      }

      @Override
      void remove(Home home, HomeObject object) {
        home.deletePieceOfFurniture((HomePieceOfFurniture) object);
      }

      @Override
      Runnable listen(Home home, CollectionListener<HomeObject> listener) {
        CollectionListener<HomePieceOfFurniture> furnitureListener = cast(listener);
        home.addFurnitureListener(furnitureListener);
        return () -> home.removeFurnitureListener(furnitureListener);
      }
    },
    DOOR_OR_WINDOW(PIECE_OF_FURNITURE, HomeDoorOrWindow.class, DoorOrWindow.class,
        (id, piece) -> new HomeDoorOrWindow(id, (DoorOrWindow) piece),
        group("wallInsertion",
            property("wallThickness", Type.FLOAT, HomeDoorOrWindow::getWallThickness, HomeDoorOrWindow::setWallThickness),
            property("wallDistance", Type.FLOAT, HomeDoorOrWindow::getWallDistance, HomeDoorOrWindow::setWallDistance),
            property("wallWidth", Type.FLOAT, HomeDoorOrWindow::getWallWidth, HomeDoorOrWindow::setWallWidth),
            property("wallLeft", Type.FLOAT, HomeDoorOrWindow::getWallLeft, HomeDoorOrWindow::setWallLeft),
            property("wallHeight", Type.FLOAT, HomeDoorOrWindow::getWallHeight, HomeDoorOrWindow::setWallHeight),
            property("wallTop", Type.FLOAT, HomeDoorOrWindow::getWallTop, HomeDoorOrWindow::setWallTop)),
        group("sashes", property("sashes", Type.SASHES, HomeDoorOrWindow::getSashes, HomeDoorOrWindow::setSashes)),
        group("cutOutShape",
            property("cutOutShape", Type.STRING, HomeDoorOrWindow::getCutOutShape, HomeDoorOrWindow::setCutOutShape)),
        group("wallCutOutOnBothSides", property("wallCutOutOnBothSides", Type.BOOLEAN,
            HomeDoorOrWindow::isWallCutOutOnBothSides, HomeDoorOrWindow::setWallCutOutOnBothSides)),
        group("widthDepthDeformable", property("widthDepthDeformable", Type.BOOLEAN,
            HomeDoorOrWindow::isWidthDepthDeformable, HomeDoorOrWindow::setWidthDepthDeformable)),
        resetByOthers("boundToWall",
            property("boundToWall", Type.BOOLEAN, HomeDoorOrWindow::isBoundToWall, HomeDoorOrWindow::setBoundToWall))),
    LIGHT(PIECE_OF_FURNITURE, HomeLight.class, Light.class, (id, piece) -> new HomeLight(id, (Light) piece),
        group("power", property("power", Type.FLOAT, HomeLight::getPower, HomeLight::setPower)),
        group("lightSources",
            property("lightSources", Type.LIGHT_SOURCES, HomeLight::getLightSources, HomeLight::setLightSources)),
        group("lightSourceMaterialNames", property("lightSourceMaterialNames", Type.STRINGS,
            HomeLight::getLightSourceMaterialNames, HomeLight::setLightSourceMaterialNames))),
    SHELF_UNIT(PIECE_OF_FURNITURE, HomeShelfUnit.class, ShelfUnit.class,
        (id, piece) -> new HomeShelfUnit(id, (ShelfUnit) piece),
        group("shelves",
            property("shelfElevations", Type.FLOATS, HomeShelfUnit::getShelfElevations, HomeShelfUnit::setShelfElevations),
            property("shelfBoxes", Type.BOXES, HomeShelfUnit::getShelfBoxes, HomeShelfUnit::setShelfBoxes))),
    /** Its other values derive from its children, or SH3D relays them to its children. */
    FURNITURE_GROUP(PIECE_OF_FURNITURE, HomeFurnitureGroup.class,
        new Property[] {property("children", Type.PIECES, (HomeFurnitureGroup group) ->
            group.getFurniture().stream().map(HomeObject::getId).toArray(String[]::new), null)},
        furnitureGroupGroups()) {
      /** {@code creation} holds the children themselves, as {@code SyncedHome} found them. */
      @Override
      @SuppressWarnings("unchecked")
      HomeObject create(String id, Object[] creation, Object[][] groups, UserPreferences preferences) {
        HomeFurnitureGroup group = new HomeFurnitureGroup(id, (List<HomePieceOfFurniture>) creation[0],
            (Float) value(groups, "angle"), (Boolean) value(groups, "modelMirrored"), (String) value(groups, "name"));
        // Copied from the first child by SH3D: the group's own come with its creation.
        for (String key : new ArrayList<>(group.getPropertyNames())) {
          group.setProperty(key, null);
        }
        return group;
      }
    };

    final Class<?> type;
    /** The kind whose home collection holds this kind's objects, and gives their index: furniture for its subclasses. */
    final Kind collection;
    /** Furniture only: the interface of the piece its constructor takes, and that constructor. */
    private final Class<?> piece;
    private final BiFunction<String, PieceOfFurniture, HomePieceOfFurniture> constructor;
    /**
     * A fixed kind has one object per home, never created nor deleted, whose id is the kind's name. The home has no
     * global listener: fixed objects are compared at every collection instead.
     */
    final boolean fixed;
    final Property[] creation;
    final List<Group> groups;

    Kind(Class<?> type, Group... groups) {
      this(type, true, new Property[0], groups);
    }

    Kind(Class<?> type, Property[] creation, Group... groups) {
      this(type, false, creation, groups);
    }

    /** Furniture: {@code collection} null for the furniture itself; {@code groups} follow the furniture's. */
    Kind(Kind collection, Class<?> type, Class<? extends PieceOfFurniture> piece,
        BiFunction<String, PieceOfFurniture, HomePieceOfFurniture> constructor, Group... groups) {
      this(collection, type, false, furnitureCreation(), furnitureGroups(groups), piece, constructor);
    }

    Kind(Class<?> type, boolean fixed, Property[] creation, Group... groups) {
      this(null, type, fixed, creation, groups, null, null);
    }

    Kind(Kind collection, Class<?> type, Property[] creation, Group... groups) {
      this(collection, type, false, creation, groups, null, null);
    }

    private Kind(Kind collection, Class<?> type, boolean fixed, Property[] creation, Group[] groups, Class<?> piece,
        BiFunction<String, PieceOfFurniture, HomePieceOfFurniture> constructor) {
      this.collection = collection == null ? this : collection;
      this.type = type;
      this.fixed = fixed;
      this.creation = creation;
      this.groups = Arrays.asList(groups);
      this.piece = piece;
      this.constructor = constructor;
    }

    /** The object of a fixed kind in {@code home}. */
    Object fixed(Home home) {
      throw new UnsupportedOperationException(name());
    }

    /**
     * Builds an object from its creation fields, before its groups are written.
     *
     * @param groups the model values of its groups, which a piece of furniture is also built with: those of a group
     *     its condition excludes can only be set by its constructor
     */
    HomeObject create(String id, Object[] creation, Object[][] groups, UserPreferences preferences) {
      if (constructor == null) {
        throw new UnsupportedOperationException(name());
      }
      Map<String, Object> values = new HashMap<>();
      for (int i = 0; i < creation.length; i++) {
        values.put(this.creation[i].name, creation[i]);
      }
      for (int g = 0; g < groups.length; g++) {
        for (int i = 0; i < groups[g].length; i++) {
          values.put(this.groups.get(g).properties[i].name, groups[g][i]);
        }
      }
      HomePieceOfFurniture object = constructor.apply(id, pieceOfFurniture(piece, values));
      for (int i = 0; i < creation.length; i++) {
        if (this.creation[i].setter != null) {
          this.creation[i].setter.accept(object, creation[i]);
        }
      }
      return object;
    }

    /** The objects of this kind in the home, in collection order. */
    List<?> objects(Home home) {
      return Collections.singletonList(fixed(home));
    }

    /** Adds at {@code index}, already within bounds. */
    void add(Home home, HomeObject object, int index) {
      throw new UnsupportedOperationException(name());
    }

    void remove(Home home, HomeObject object) {
      throw new UnsupportedOperationException(name());
    }

    /** Registers {@code listener} for additions and deletions of this kind; returns its unregistration. */
    Runnable listen(Home home, CollectionListener<HomeObject> listener) {
      throw new UnsupportedOperationException(name());
    }

    Object[] readCreation(Object object) {
      return read(creation, object);
    }

    /** True for the kinds of furniture, whose first group is {@link #CONTAINER}. */
    boolean isFurniture() {
      return collection == PIECE_OF_FURNITURE;
    }

    /** The model value of the group property named {@code name}. */
    Object value(Object[][] groups, String name) {
      for (int g = 0; g < groups.length; g++) {
        for (int i = 0; i < groups[g].length; i++) {
          if (this.groups.get(g).properties[i].name.equals(name)) {
            return groups[g][i];
          }
        }
      }
      throw new IllegalArgumentException(name);
    }

    static Kind of(Object object) {
      for (Kind kind : values()) {
        if (kind.type == object.getClass()) {
          return kind;
        }
      }
      throw new IllegalArgumentException("Not synchronized: " + object.getClass().getName());
    }
  }

  /** Properties applied together, in table order; the unit of last-writer-wins. */
  static final class Group {
    final String name;
    final Property[] properties;
    /** Whether the object accepts the group's setters; when it does not, they are skipped. */
    private final Predicate<Object> condition;
    /**
     * SH3D resets it without event when another group is written: it is written again with its latest value after
     * the object's other groups.
     */
    final boolean resetByOthers;

    Group(String name, Predicate<Object> condition, boolean resetByOthers, Property[] properties) {
      this.name = name;
      this.condition = condition;
      this.resetByOthers = resetByOthers;
      this.properties = properties;
    }

    /** The values of the group as sent and compared. */
    Object[] read(Object object) {
      return PropertyTable.read(properties, object);
    }

    /** The model values of {@code values}, all resolved before anything is written. */
    Object[] resolve(Home home, UserPreferences preferences, Object[] values) throws UnknownReference {
      Object[] model = new Object[properties.length];
      for (int i = 0; i < properties.length; i++) {
        model[i] = properties[i].type.model(home, preferences, values[i]);
      }
      return model;
    }

    void write(Object object, Object[] model) {
      if (!condition.test(object)) {
        return;
      }
      for (int i = 0; i < properties.length; i++) {
        if (model[i] != IGNORED) {
          properties[i].setter.accept(object, model[i]);
        }
      }
    }

    /** True if it names a wall, which may be created later in the same run. */
    boolean namesWall() {
      return Arrays.stream(properties).anyMatch(property -> property.type == Type.WALL);
    }
  }

  static final class Property {
    final String name;
    final Type type;
    final Function<Object, Object> getter;
    final BiConsumer<Object, Object> setter;

    private Property(String name, Type type, Function<Object, Object> getter, BiConsumer<Object, Object> setter) {
      this.name = name;
      this.type = type;
      this.getter = getter;
      this.setter = setter;
    }
  }

  /** A level the receiver does not know: the operation that names it is refused. */
  static final class UnknownReference extends Exception {
    UnknownReference(String id) {
      super(id);
    }
  }

  /**
   * How a property travels. Its wire value, also the compared and fingerprinted one, is the model value itself for
   * plain types, a {@link SharedContent} for a content, an id for a level or a wall, a name for a wall pattern, the
   * array of its fields' wire values for a value object, and of its elements' for an array, so that the contents it
   * holds are found and resolved like any other.
   */
  enum Type {
    FLOAT {
      @Override
      void write(DataOutputStream out, Object value) throws IOException {
        out.writeFloat((Float) value);
      }

      @Override
      Object read(DataInputStream in) throws IOException {
        return in.readFloat();
      }
    },
    INT {
      @Override
      void write(DataOutputStream out, Object value) throws IOException {
        out.writeInt((Integer) value);
      }

      @Override
      Object read(DataInputStream in) throws IOException {
        return in.readInt();
      }
    },
    LONG {
      @Override
      void write(DataOutputStream out, Object value) throws IOException {
        out.writeLong((Long) value);
      }

      @Override
      Object read(DataInputStream in) throws IOException {
        return in.readLong();
      }
    },
    /** A nullable {@link BigDecimal}, written as its string. */
    DECIMAL {
      @Override
      void write(DataOutputStream out, Object value) throws IOException {
        writeString(out, value == null ? null : value.toString());
      }

      @Override
      Object read(DataInputStream in) throws IOException {
        String value = readString(in);
        try {
          return value == null ? null : new BigDecimal(value);
        } catch (NumberFormatException e) {
          throw new IOException("Invalid decimal " + value, e);
        }
      }
    },
    BOOLEAN {
      @Override
      void write(DataOutputStream out, Object value) throws IOException {
        out.writeBoolean((Boolean) value);
      }

      @Override
      Object read(DataInputStream in) throws IOException {
        return in.readBoolean();
      }
    },
    /** Nullable. */
    STRING {
      @Override
      void write(DataOutputStream out, Object value) throws IOException {
        writeString(out, (String) value);
      }

      @Override
      Object read(DataInputStream in) throws IOException {
        return readString(in);
      }
    },
    NULLABLE_FLOAT {
      @Override
      void write(DataOutputStream out, Object value) throws IOException {
        out.writeBoolean(value != null);
        if (value != null) {
          out.writeFloat((Float) value);
        }
      }

      @Override
      Object read(DataInputStream in) throws IOException {
        return in.readBoolean() ? (Object) in.readFloat() : null;
      }
    },
    NULLABLE_INT {
      @Override
      void write(DataOutputStream out, Object value) throws IOException {
        out.writeBoolean(value != null);
        if (value != null) {
          out.writeInt((Integer) value);
        }
      }

      @Override
      Object read(DataInputStream in) throws IOException {
        return in.readBoolean() ? (Object) in.readInt() : null;
      }
    },
    NULLABLE_LONG {
      @Override
      void write(DataOutputStream out, Object value) throws IOException {
        out.writeBoolean(value != null);
        if (value != null) {
          out.writeLong((Long) value);
        }
      }

      @Override
      Object read(DataInputStream in) throws IOException {
        return in.readBoolean() ? (Object) in.readLong() : null;
      }
    },
    /** Points of a room or a polyline, each [x, y]. */
    POINTS {
      @Override
      void write(DataOutputStream out, Object value) throws IOException {
        float[][] points = (float[][]) value;
        out.writeInt(points.length);
        for (float[] point : points) {
          out.writeFloat(point[0]);
          out.writeFloat(point[1]);
        }
      }

      @Override
      Object read(DataInputStream in) throws IOException {
        float[][] points = new float[readCount(in)][];
        for (int i = 0; i < points.length; i++) {
          points[i] = new float[] {in.readFloat(), in.readFloat()};
        }
        return points;
      }
    },
    /** Nullable. */
    FLOATS {
      @Override
      void write(DataOutputStream out, Object value) throws IOException {
        float[] floats = (float[]) value;
        out.writeInt(floats == null ? -1 : floats.length);
        for (int i = 0; floats != null && i < floats.length; i++) {
          out.writeFloat(floats[i]);
        }
      }

      @Override
      Object read(DataInputStream in) throws IOException {
        int count = readCount(in);
        if (count < 0) {
          return null;
        }
        float[] floats = new float[count];
        for (int i = 0; i < count; i++) {
          floats[i] = in.readFloat();
        }
        return floats;
      }
    },
    /** Nullable; its getter gives {@code SharedContent.of(content, catalogId)}, its setter gets the content. */
    CONTENT {
      @Override
      Object model(Home home, Object wire) {
        return SharedContent.content(wire);
      }

      @Override
      void write(DataOutputStream out, Object value) throws IOException {
        out.writeBoolean(value != null);
        if (value != null) {
          out.write(((SharedContent) value).sha1);
        }
      }

      @Override
      Object read(DataInputStream in) throws IOException {
        if (!in.readBoolean()) {
          return null;
        }
        byte[] sha1 = new byte[20];
        in.readFully(sha1);
        return SharedContent.received(sha1);
      }
    },
    /** A level by id; an unknown one is refused. */
    LEVEL {
      @Override
      Object wire(Object model) {
        return model == null ? null : ((Level) model).getId();
      }

      @Override
      void addReferences(Object wire, Set<String> ids) {
        if (wire != null) {
          ids.add((String) wire);
        }
      }

      @Override
      Object model(Home home, Object wire) throws UnknownReference {
        if (wire == null) {
          return null;
        }
        Level level = level(home, (String) wire);
        if (level == null) {
          throw new UnknownReference((String) wire);
        }
        return level;
      }

      @Override
      void write(DataOutputStream out, Object value) throws IOException {
        writeString(out, (String) value);
      }

      @Override
      Object read(DataInputStream in) throws IOException {
        return readString(in);
      }
    },
    /** A wall by id; an unknown one is null. */
    WALL {
      @Override
      Object wire(Object model) {
        return model == null ? null : ((Wall) model).getId();
      }

      @Override
      void addReferences(Object wire, Set<String> ids) {
        LEVEL.addReferences(wire, ids);
      }

      @Override
      Object model(Home home, Object wire) {
        // ponytail: linear lookup per joint; index walls by id if joining homes of thousands of walls gets slow.
        for (Wall wall : home.getWalls()) {
          if (wall.getId().equals(wire)) {
            return wall;
          }
        }
        return null;
      }

      @Override
      void write(DataOutputStream out, Object value) throws IOException {
        writeString(out, (String) value);
      }

      @Override
      Object read(DataInputStream in) throws IOException {
        return readString(in);
      }
    },
    /** A piece of furniture by id, as a furniture group; {@code SyncedHome} resolves it. */
    PIECE {
      @Override
      void addReferences(Object wire, Set<String> ids) {
        LEVEL.addReferences(wire, ids);
      }

      @Override
      void write(DataOutputStream out, Object value) throws IOException {
        writeString(out, (String) value);
      }

      @Override
      Object read(DataInputStream in) throws IOException {
        return readString(in);
      }
    },
    /** A wall pattern by name in the local patterns catalog; an unknown one is ignored, as SH3D reading a file. */
    PATTERN {
      @Override
      Object wire(Object model) {
        return model == null ? null : ((TextureImage) model).getName();
      }

      @Override
      Object model(Home home, UserPreferences preferences, Object wire) {
        if (wire == null) {
          return null;
        }
        for (TextureImage pattern : preferences.getPatternsCatalog().getPatterns()) {
          if (pattern.getName().equals(wire)) {
            return pattern;
          }
        }
        return IGNORED;
      }

      @Override
      void write(DataOutputStream out, Object value) throws IOException {
        writeString(out, (String) value);
      }

      @Override
      Object read(DataInputStream in) throws IOException {
        return readString(in);
      }
    },
    /** A nullable list of levels by id; an unknown one is left out. */
    LEVELS {
      @Override
      Object wire(Object model) {
        return model == null ? null : ((List<?>) model).stream().map(level -> ((Level) level).getId()).toArray();
      }

      @Override
      void addReferences(Object wire, Set<String> ids) {
        for (Object id : wire == null ? new Object[0] : (Object[]) wire) {
          LEVEL.addReferences(id, ids);
        }
      }

      @Override
      Object model(Home home, Object wire) {
        if (wire == null) {
          return null;
        }
        List<Level> levels = new ArrayList<>();
        for (Object id : (Object[]) wire) {
          Level level = level(home, (String) id);
          if (level != null) {
            levels.add(level);
          }
        }
        return levels;
      }

      @Override
      void write(DataOutputStream out, Object value) throws IOException {
        Object[] ids = (Object[]) value;
        out.writeInt(ids == null ? -1 : ids.length);
        for (Object id : ids == null ? new Object[0] : ids) {
          writeString(out, (String) id);
        }
      }

      @Override
      Object read(DataInputStream in) throws IOException {
        int count = readCount(in);
        if (count < 0) {
          return null;
        }
        Object[] ids = new Object[count];
        for (int i = 0; i < count; i++) {
          ids[i] = readString(in);
        }
        return ids;
      }
    },
    BACKGROUND_IMAGE(CONTENT, FLOAT, FLOAT, FLOAT, FLOAT, FLOAT, FLOAT, FLOAT, BOOLEAN) {
      @Override
      Object[] fields(Object model) {
        BackgroundImage image = (BackgroundImage) model;
        return new Object[] {SharedContent.of(image.getImage(), null), image.getScaleDistance(),
            image.getScaleDistanceXStart(), image.getScaleDistanceYStart(), image.getScaleDistanceXEnd(),
            image.getScaleDistanceYEnd(), image.getXOrigin(), image.getYOrigin(), image.isVisible()};
      }

      @Override
      Object build(Home home, Object[] f) {
        return new BackgroundImage(SharedContent.content(f[0]), (Float) f[1], (Float) f[2], (Float) f[3],
            (Float) f[4], (Float) f[5], (Float) f[6], (Float) f[7], (Boolean) f[8]);
      }
    },
    TEXTURE(STRING, STRING, STRING, CONTENT, FLOAT, FLOAT, FLOAT, FLOAT, FLOAT, FLOAT, BOOLEAN, BOOLEAN) {
      @Override
      Object[] fields(Object model) {
        HomeTexture texture = (HomeTexture) model;
        return new Object[] {texture.getCatalogId(), texture.getName(), texture.getCreator(),
            SharedContent.of(texture.getImage(), texture.getCatalogId()), texture.getWidth(), texture.getHeight(),
            texture.getXOffset(), texture.getYOffset(), texture.getAngle(), texture.getScale(),
            texture.isFittingArea(), texture.isLeftToRightOriented()};
      }

      @Override
      Object build(Home home, Object[] f) {
        CatalogTexture image = new CatalogTexture((String) f[0], (String) f[1], SharedContent.content(f[3]),
            (Float) f[4], (Float) f[5], (String) f[2]);
        return new HomeTexture(image, (Float) f[6], (Float) f[7], (Float) f[8], (Float) f[9], (Boolean) f[10],
            (Boolean) f[11]);
      }
    },
    TEXT_STYLE(STRING, FLOAT, BOOLEAN, BOOLEAN, STRING) {
      @Override
      Object[] fields(Object model) {
        TextStyle style = (TextStyle) model;
        return new Object[] {style.getFontName(), style.getFontSize(), style.isBold(), style.isItalic(),
            style.getAlignment().name()};
      }

      @Override
      Object build(Home home, Object[] f) {
        return new TextStyle((String) f[0], (Float) f[1], (Boolean) f[2], (Boolean) f[3],
            TextStyle.Alignment.valueOf((String) f[4]));
      }
    },
    BASEBOARD(FLOAT, FLOAT, NULLABLE_INT, TEXTURE) {
      @Override
      Object[] fields(Object model) {
        Baseboard baseboard = (Baseboard) model;
        return new Object[] {baseboard.getThickness(), baseboard.getHeight(), baseboard.getColor(),
            TEXTURE.wire(baseboard.getTexture())};
      }

      @Override
      Object build(Home home, Object[] f) throws UnknownReference {
        return Baseboard.getInstance((Float) f[0], (Float) f[1], (Integer) f[2],
            (HomeTexture) TEXTURE.model(home, f[3]));
      }
    },
    /** Its plan scale travels as a nullable string. */
    PRINT(STRING, FLOAT, FLOAT, FLOAT, FLOAT, FLOAT, FLOAT, BOOLEAN, BOOLEAN, LEVELS, BOOLEAN, STRING, STRING, STRING) {
      @Override
      Object[] fields(Object model) {
        HomePrint print = (HomePrint) model;
        return new Object[] {print.getPaperOrientation() == null ? null : print.getPaperOrientation().name(),
            print.getPaperWidth(), print.getPaperHeight(), print.getPaperTopMargin(), print.getPaperLeftMargin(),
            print.getPaperBottomMargin(), print.getPaperRightMargin(), print.isFurniturePrinted(),
            print.isPlanPrinted(), LEVELS.wire(print.getPrintedLevels()), print.isView3DPrinted(),
            print.getPlanScale() == null ? null : print.getPlanScale().toString(), print.getHeaderFormat(),
            print.getFooterFormat()};
      }

      @Override
      @SuppressWarnings("unchecked")
      Object build(Home home, Object[] f) throws UnknownReference {
        return new HomePrint(f[0] == null ? null : HomePrint.PaperOrientation.valueOf((String) f[0]), (Float) f[1],
            (Float) f[2], (Float) f[3], (Float) f[4], (Float) f[5], (Float) f[6], (Boolean) f[7], (Boolean) f[8],
            (List<Level>) LEVELS.model(home, f[9]), (Boolean) f[10], f[11] == null ? null : Float.valueOf((String) f[11]),
            (String) f[12], (String) f[13]);
      }
    },
    CAMERA(BOOLEAN, STRING, STRING, FLOAT, FLOAT, FLOAT, FLOAT, FLOAT, FLOAT, LONG, STRING, STRING) {
      @Override
      Object[] fields(Object model) {
        Camera camera = (Camera) model;
        return new Object[] {camera instanceof ObserverCamera, camera.getId(), camera.getName(), camera.getX(),
            camera.getY(), camera.getZ(), camera.getYaw(), camera.getPitch(), camera.getFieldOfView(), camera.getTime(),
            camera.getLens().name(), camera.getRenderer()};
      }

      @Override
      Object build(Home home, Object[] f) {
        Camera camera = (Boolean) f[0]
            ? new ObserverCamera((String) f[1], (Float) f[3], (Float) f[4], (Float) f[5], (Float) f[6], (Float) f[7],
                (Float) f[8])
            : new Camera((String) f[1], (Float) f[3], (Float) f[4], (Float) f[5], (Float) f[6], (Float) f[7],
                (Float) f[8]);
        camera.setName((String) f[2]);
        camera.setTime((Long) f[9]);
        camera.setLens(Camera.Lens.valueOf((String) f[10]));
        camera.setRenderer((String) f[11]);
        return camera;
      }
    },
    /** A list of cameras, never null. */
    CAMERAS {
      @Override
      Object wire(Object model) {
        return ((List<?>) model).stream().map(CAMERA::wire).toArray();
      }

      @Override
      void addReferences(Object wire, Set<String> ids) {
        for (Object camera : (Object[]) wire) {
          CAMERA.addReferences(camera, ids);
        }
      }

      @Override
      Object model(Home home, Object wire) throws UnknownReference {
        List<Camera> cameras = new ArrayList<>();
        for (Object camera : (Object[]) wire) {
          cameras.add((Camera) CAMERA.model(home, camera));
        }
        return cameras;
      }

      @Override
      void write(DataOutputStream out, Object value) throws IOException {
        Object[] cameras = (Object[]) value;
        out.writeInt(cameras.length);
        for (Object camera : cameras) {
          CAMERA.write(out, camera);
        }
      }

      @Override
      Object read(DataInputStream in) throws IOException {
        Object[] cameras = new Object[readCount(in)];
        for (int i = 0; i < cameras.length; i++) {
          cameras[i] = CAMERA.read(in);
        }
        return cameras;
      }
    },
    MATERIAL(STRING, STRING, NULLABLE_INT, TEXTURE, NULLABLE_FLOAT) {
      @Override
      Object[] fields(Object model) {
        HomeMaterial material = (HomeMaterial) model;
        return new Object[] {material.getName(), material.getKey(), material.getColor(),
            TEXTURE.wire(material.getTexture()), material.getShininess()};
      }

      @Override
      Object build(Home home, Object[] f) throws UnknownReference {
        return new HomeMaterial((String) f[0], (String) f[1], (Integer) f[2], (HomeTexture) TEXTURE.model(home, f[3]),
            (Float) f[4]);
      }
    },
    SASH(FLOAT, FLOAT, FLOAT, FLOAT, FLOAT) {
      @Override
      Object[] fields(Object model) {
        Sash sash = (Sash) model;
        return new Object[] {sash.getXAxis(), sash.getYAxis(), sash.getWidth(), sash.getStartAngle(),
            sash.getEndAngle()};
      }

      @Override
      Object build(Home home, Object[] f) {
        return new Sash((Float) f[0], (Float) f[1], (Float) f[2], (Float) f[3], (Float) f[4]);
      }
    },
    LIGHT_SOURCE(FLOAT, FLOAT, FLOAT, INT, NULLABLE_FLOAT) {
      @Override
      Object[] fields(Object model) {
        LightSource source = (LightSource) model;
        return new Object[] {source.getX(), source.getY(), source.getZ(), source.getColor(), source.getDiameter()};
      }

      @Override
      Object build(Home home, Object[] f) {
        return new LightSource((Float) f[0], (Float) f[1], (Float) f[2], (Integer) f[3], (Float) f[4]);
      }
    },
    BOX(FLOAT, FLOAT, FLOAT, FLOAT, FLOAT, FLOAT) {
      @Override
      Object[] fields(Object model) {
        BoxBounds box = (BoxBounds) model;
        return new Object[] {box.getXLower(), box.getYLower(), box.getZLower(), box.getXUpper(), box.getYUpper(),
            box.getZUpper()};
      }

      @Override
      Object build(Home home, Object[] f) {
        return new BoxBounds((Float) f[0], (Float) f[1], (Float) f[2], (Float) f[3], (Float) f[4], (Float) f[5]);
      }
    },
    FLOAT_MATRIX(FLOATS, float[][].class),
    TRANSFORMATION(STRING, FLOAT_MATRIX) {
      @Override
      Object[] fields(Object model) {
        Transformation transformation = (Transformation) model;
        return new Object[] {transformation.getName(), FLOAT_MATRIX.wire(transformation.getMatrix())};
      }

      @Override
      Object build(Home home, Object[] f) throws UnknownReference {
        return new Transformation((String) f[0], (float[][]) FLOAT_MATRIX.model(home, f[1]));
      }
    },
    STRINGS(STRING, String[].class),
    PIECES(PIECE, String[].class),
    MATERIALS(MATERIAL, HomeMaterial[].class),
    SASHES(SASH, Sash[].class),
    LIGHT_SOURCES(LIGHT_SOURCE, LightSource[].class),
    BOXES(BOX, BoxBounds[].class),
    TRANSFORMATIONS(TRANSFORMATION, Transformation[].class),
    /** A custom property: a String, a {@link SharedContent}, or null when absent. */
    CUSTOM {
      @Override
      void write(DataOutputStream out, Object value) throws IOException {
        out.writeBoolean(value instanceof SharedContent);
        if (value instanceof SharedContent) {
          CONTENT.write(out, value);
        } else {
          writeString(out, (String) value);
        }
      }

      @Override
      Object read(DataInputStream in) throws IOException {
        return in.readBoolean() ? CONTENT.read(in) : readString(in);
      }
    };

    /** The types of a value object's fields; empty for other types. */
    private final Type[] fields;
    /** Arrays only: the type of their elements, and their element class. */
    private final Type element;
    private final Class<?> component;

    Type(Type... fields) {
      this.fields = fields;
      this.element = null;
      this.component = null;
    }

    /** A nullable array, whose wire value is the array of its elements' wire values. */
    Type(Type element, Class<?> arrayClass) {
      this.fields = new Type[0];
      this.element = element;
      this.component = arrayClass.getComponentType();
    }

    Object wire(Object model) {
      if (element != null && model != null) {
        Object[] wire = new Object[Array.getLength(model)];
        for (int i = 0; i < wire.length; i++) {
          wire[i] = element.wire(Array.get(model, i));
        }
        return wire;
      }
      return fields.length == 0 || model == null ? model : fields(model);
    }

    Object model(Home home, Object wire) throws UnknownReference {
      if (element != null && wire != null) {
        Object[] elements = (Object[]) wire;
        Object model = Array.newInstance(component, elements.length);
        for (int i = 0; i < elements.length; i++) {
          Array.set(model, i, element.model(home, elements[i]));
        }
        return model;
      }
      return fields.length == 0 || wire == null ? wire : build(home, (Object[]) wire);
    }

    /** Adds to {@code ids} those of the levels, walls and furniture {@code wire}, a value of this type, names. */
    void addReferences(Object wire, Set<String> ids) {
      for (int i = 0; wire != null && i < fields.length; i++) {
        fields[i].addReferences(((Object[]) wire)[i], ids);
      }
      for (Object item : element == null || wire == null ? new Object[0] : (Object[]) wire) {
        element.addReferences(item, ids);
      }
    }

    /** The model value; {@link #IGNORED} when it cannot be resolved locally. */
    Object model(Home home, UserPreferences preferences, Object wire) throws UnknownReference {
      return model(home, wire);
    }

    /** Value objects: nullable, then each field. Arrays: their length, -1 for null, then each element. */
    void write(DataOutputStream out, Object value) throws IOException {
      if (element != null) {
        Object[] elements = (Object[]) value;
        out.writeInt(elements == null ? -1 : elements.length);
        for (int i = 0; elements != null && i < elements.length; i++) {
          element.write(out, elements[i]);
        }
        return;
      }
      out.writeBoolean(value != null);
      for (int i = 0; value != null && i < fields.length; i++) {
        fields[i].write(out, ((Object[]) value)[i]);
      }
    }

    Object read(DataInputStream in) throws IOException {
      if (element != null) {
        int count = readCount(in);
        Object[] elements = count < 0 ? null : new Object[count];
        for (int i = 0; i < count; i++) {
          elements[i] = element.read(in);
        }
        return elements;
      }
      if (!in.readBoolean()) {
        return null;
      }
      Object[] values = new Object[fields.length];
      for (int i = 0; i < fields.length; i++) {
        values[i] = fields[i].read(in);
      }
      return values;
    }

    /** Value objects only: the wire values of its fields. */
    Object[] fields(Object model) {
      throw new UnsupportedOperationException(name());
    }

    /** Value objects only: the model value from its fields' wire values. */
    Object build(Home home, Object[] fields) throws UnknownReference {
      throw new UnsupportedOperationException(name());
    }
  }

  /** Custom properties as sent and compared, by key; for the home, view state and this plug-in's keys excluded. */
  static SortedMap<String, Object> readCustom(Object object) {
    SortedMap<String, Object> properties = new TreeMap<>();
    if (object instanceof Home) {
      Home home = (Home) object;
      for (String key : home.getPropertyNames()) {
        if (isSynchronizedHomeKey(key)) {
          properties.put(key, home.getProperty(key));
        }
      }
    } else {
      HomeObject homeObject = (HomeObject) object;
      for (String key : homeObject.getPropertyNames()) {
        properties.put(key, homeObject.isContentProperty(key)
            ? SharedContent.of(homeObject.getContentProperty(key), null) : homeObject.getProperty(key));
      }
    }
    return properties;
  }

  static void writeCustom(Object object, String key, Object value) {
    if (object instanceof Home) {
      if (isSynchronizedHomeKey(key)) {
        ((Home) object).setProperty(key, (String) value);
      }
    } else {
      ((HomeObject) object).setProperty(key, value instanceof SharedContent ? SharedContent.content(value) : value);
    }
  }

  private static boolean isSynchronizedHomeKey(String key) {
    return !key.startsWith("com.eteks.sweethome3d.") && !key.contains(".detachedView")
        && !key.startsWith(PLUGIN_KEY_PREFIX);
  }

  /** A content's getter gives a {@link SharedContent} while its setter takes the content: their types differ. */
  @SuppressWarnings("unchecked")
  private static <T, V, M> Property property(String name, Type type, Function<T, V> getter, BiConsumer<T, M> setter) {
    return new Property(name, type, (Function<Object, Object>) getter, (BiConsumer<Object, Object>) setter);
  }

  @SuppressWarnings("unchecked")
  private static <T> CollectionListener<T> cast(CollectionListener<HomeObject> listener) {
    return (CollectionListener<T>) (CollectionListener<?>) listener;
  }

  private static Group group(String name, Property... properties) {
    return new Group(name, object -> true, false, properties);
  }

  @SuppressWarnings("unchecked")
  private static Group group(Predicate<HomePieceOfFurniture> condition, String name, Property... properties) {
    return new Group(name, (Predicate<Object>) (Predicate<?>) condition, false, properties);
  }

  private static Group resetByOthers(String name, Property... properties) {
    return new Group(name, object -> true, true, properties);
  }

  private static Property[] furnitureCreation() {
    return new Property[] {
        property("doorOrWindow", Type.BOOLEAN, HomePieceOfFurniture::isDoorOrWindow, null),
        property("resizable", Type.BOOLEAN, HomePieceOfFurniture::isResizable, null),
        property("deformable", Type.BOOLEAN, HomePieceOfFurniture::isDeformable, null),
        property("texturable", Type.BOOLEAN, HomePieceOfFurniture::isTexturable, null),
        property("horizontallyRotatable", Type.BOOLEAN, HomePieceOfFurniture::isHorizontallyRotatable, null),
        property("dropOnTopElevation", Type.FLOAT, HomePieceOfFurniture::getDropOnTopElevation, null),
        property("modelCenteredAtOrigin", Type.BOOLEAN, HomePieceOfFurniture::isModelCenteredAtOrigin,
            HomePieceOfFurniture::setModelCenteredAtOrigin),
        property("modelSize", Type.NULLABLE_LONG, HomePieceOfFurniture::getModelSize, null)};
  }

  /** The groups of every piece of furniture, then {@code more}. */
  private static Group[] furnitureGroups(Group... more) {
    List<Group> groups = new ArrayList<>(Arrays.asList(
        CONTAINER,
        group("level", property("level", Type.LEVEL, HomePieceOfFurniture::getLevel, HomePieceOfFurniture::setLevel)),
        group("catalogId",
            property("catalogId", Type.STRING, HomePieceOfFurniture::getCatalogId, HomePieceOfFurniture::setCatalogId)),
        group("name", property("name", Type.STRING, HomePieceOfFurniture::getName, HomePieceOfFurniture::setName)),
        group("nameVisible", property("nameVisible", Type.BOOLEAN, HomePieceOfFurniture::isNameVisible,
            HomePieceOfFurniture::setNameVisible)),
        group("namePosition",
            property("nameXOffset", Type.FLOAT, HomePieceOfFurniture::getNameXOffset,
                HomePieceOfFurniture::setNameXOffset),
            property("nameYOffset", Type.FLOAT, HomePieceOfFurniture::getNameYOffset,
                HomePieceOfFurniture::setNameYOffset)),
        group("nameStyle", property("nameStyle", Type.TEXT_STYLE, HomePieceOfFurniture::getNameStyle,
            HomePieceOfFurniture::setNameStyle)),
        group("nameAngle",
            property("nameAngle", Type.FLOAT, HomePieceOfFurniture::getNameAngle, HomePieceOfFurniture::setNameAngle)),
        group("description", property("description", Type.STRING, HomePieceOfFurniture::getDescription,
            HomePieceOfFurniture::setDescription)),
        group("information", property("information", Type.STRING, HomePieceOfFurniture::getInformation,
            HomePieceOfFurniture::setInformation)),
        group("creator",
            property("creator", Type.STRING, HomePieceOfFurniture::getCreator, HomePieceOfFurniture::setCreator)),
        group("license",
            property("license", Type.STRING, HomePieceOfFurniture::getLicense, HomePieceOfFurniture::setLicense)),
        group("icon", property("icon", Type.CONTENT,
            (HomePieceOfFurniture piece) -> SharedContent.of(piece.getIcon(), piece.getCatalogId()),
            HomePieceOfFurniture::setIcon)),
        group("planIcon", property("planIcon", Type.CONTENT,
            (HomePieceOfFurniture piece) -> SharedContent.of(piece.getPlanIcon(), piece.getCatalogId()),
            HomePieceOfFurniture::setPlanIcon)),
        group("model",
            property("model", Type.CONTENT,
                (HomePieceOfFurniture piece) -> SharedContent.of(piece.getModel(), piece.getCatalogId()),
                HomePieceOfFurniture::setModel),
            property("modelRotation", Type.FLOAT_MATRIX, HomePieceOfFurniture::getModelRotation,
                HomePieceOfFurniture::setModelRotation)),
        group("modelFlags",
            property("modelFlags", Type.INT, HomePieceOfFurniture::getModelFlags, HomePieceOfFurniture::setModelFlags)),
        group(HomePieceOfFurniture::isResizable, "size",
            property("width", Type.FLOAT, HomePieceOfFurniture::getWidth, HomePieceOfFurniture::setWidth),
            property("depth", Type.FLOAT, HomePieceOfFurniture::getDepth, HomePieceOfFurniture::setDepth),
            property("height", Type.FLOAT, HomePieceOfFurniture::getHeight, HomePieceOfFurniture::setHeight)),
        group(HomePieceOfFurniture::isResizable, "modelMirrored", property("modelMirrored", Type.BOOLEAN,
            HomePieceOfFurniture::isModelMirrored, HomePieceOfFurniture::setModelMirrored)),
        group(HomePieceOfFurniture::isHorizontallyRotatable, "tilt",
            property("pitch", Type.FLOAT, HomePieceOfFurniture::getPitch, HomePieceOfFurniture::setPitch),
            property("roll", Type.FLOAT, HomePieceOfFurniture::getRoll, HomePieceOfFurniture::setRoll)),
        group("position",
            property("x", Type.FLOAT, HomePieceOfFurniture::getX, HomePieceOfFurniture::setX),
            property("y", Type.FLOAT, HomePieceOfFurniture::getY, HomePieceOfFurniture::setY),
            property("angle", Type.FLOAT, HomePieceOfFurniture::getAngle, HomePieceOfFurniture::setAngle)),
        group("elevation",
            property("elevation", Type.FLOAT, HomePieceOfFurniture::getElevation, HomePieceOfFurniture::setElevation)),
        // After size, model, mirror and tilt, from which SH3D's plan controller computes it on the receiver too.
        group("sizeInPlan",
            property("widthInPlan", Type.FLOAT, HomePieceOfFurniture::getWidthInPlan,
                HomePieceOfFurniture::setWidthInPlan),
            property("depthInPlan", Type.FLOAT, HomePieceOfFurniture::getDepthInPlan,
                HomePieceOfFurniture::setDepthInPlan),
            property("heightInPlan", Type.FLOAT, HomePieceOfFurniture::getHeightInPlan,
                HomePieceOfFurniture::setHeightInPlan)),
        group(HomePieceOfFurniture::isTexturable, "appearance",
            property("color", Type.NULLABLE_INT, HomePieceOfFurniture::getColor, HomePieceOfFurniture::setColor),
            property("texture", Type.TEXTURE, HomePieceOfFurniture::getTexture, HomePieceOfFurniture::setTexture),
            property("modelMaterials", Type.MATERIALS, HomePieceOfFurniture::getModelMaterials,
                HomePieceOfFurniture::setModelMaterials)),
        group(HomePieceOfFurniture::isTexturable, "shininess",
            property("shininess", Type.NULLABLE_FLOAT, HomePieceOfFurniture::getShininess, HomePieceOfFurniture::setShininess)),
        group("modelTransformations", property("modelTransformations", Type.TRANSFORMATIONS,
            HomePieceOfFurniture::getModelTransformations, HomePieceOfFurniture::setModelTransformations)),
        group("staircaseCutOutShape", property("staircaseCutOutShape", Type.STRING,
            HomePieceOfFurniture::getStaircaseCutOutShape, HomePieceOfFurniture::setStaircaseCutOutShape)),
        group("visible",
            property("visible", Type.BOOLEAN, HomePieceOfFurniture::isVisible, HomePieceOfFurniture::setVisible)),
        group("movable",
            property("movable", Type.BOOLEAN, HomePieceOfFurniture::isMovable, HomePieceOfFurniture::setMovable)),
        group("price",
            property("price", Type.DECIMAL, HomePieceOfFurniture::getPrice, HomePieceOfFurniture::setPrice)),
        group("valueAddedTaxPercentage", property("valueAddedTaxPercentage", Type.DECIMAL,
            HomePieceOfFurniture::getValueAddedTaxPercentage, HomePieceOfFurniture::setValueAddedTaxPercentage)),
        group("currency",
            property("currency", Type.STRING, HomePieceOfFurniture::getCurrency, HomePieceOfFurniture::setCurrency))));
    groups.addAll(Arrays.asList(more));
    return groups.toArray(new Group[0]);
  }

  /** Those of a piece a group has of its own, in table order: its angle without its location, its price if allowed. */
  private static Group[] furnitureGroupGroups() {
    Map<String, Group> piece = new HashMap<>();
    for (Group group : furnitureGroups()) {
      piece.put(group.name, group);
    }
    List<Group> groups = new ArrayList<>();
    for (String name : Arrays.asList("container", "level", "catalogId", "name", "nameVisible", "namePosition",
        "nameStyle", "nameAngle", "description", "information", "creator", "license")) {
      groups.add(piece.get(name));
    }
    groups.add(group("angle", property("angle", Type.FLOAT, HomeFurnitureGroup::getAngle, HomeFurnitureGroup::setAngle)));
    groups.add(piece.get("modelMirrored"));
    groups.add(piece.get("visible"));
    groups.add(piece.get("movable"));
    // While a child has a price, the group's is their sum and SH3D refuses to set it.
    groups.add(group("price", property("price", Type.DECIMAL,
        (HomeFurnitureGroup group) -> childHasPrice(group) ? null : group.getPrice(),
        (HomeFurnitureGroup group, BigDecimal price) -> {
          if (!childHasPrice(group)) {
            group.setPrice(price);
          }
        })));
    groups.add(piece.get("valueAddedTaxPercentage"));
    groups.add(piece.get("currency"));
    return groups.toArray(new Group[0]);
  }

  private static boolean childHasPrice(HomeFurnitureGroup group) {
    return group.getFurniture().stream().anyMatch(child -> child.getPrice() != null);
  }

  /**
   * The piece of furniture SH3D's constructors take: each getter gives the value of the creation field or group
   * property of the same name, or the zero of its type.
   */
  private static PieceOfFurniture pieceOfFurniture(Class<?> type, Map<String, Object> values) {
    return (PieceOfFurniture) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type},
        (proxy, method, args) -> {
          String name = method.getName().replaceFirst("^(get|is)", "");
          Object value = values.get(Character.toLowerCase(name.charAt(0)) + name.substring(1));
          Class<?> returned = method.getReturnType();
          return value != null || !returned.isPrimitive()
              ? value : Array.get(Array.newInstance(returned, 1), 0);
        });
  }

  private static Object[] read(Property[] properties, Object object) {
    Object[] values = new Object[properties.length];
    for (int i = 0; i < properties.length; i++) {
      values[i] = properties[i].type.wire(properties[i].getter.apply(object));
    }
    return values;
  }

  private static Level level(Home home, String id) {
    for (Level level : home.getLevels()) {
      if (level.getId().equals(id)) {
        return level;
      }
    }
    return null;
  }

  private static void writeString(DataOutputStream out, String value) throws IOException {
    byte[] bytes = value == null ? null : value.getBytes(StandardCharsets.UTF_8);
    out.writeInt(bytes == null ? -1 : bytes.length);
    if (bytes != null) {
      out.write(bytes);
    }
  }

  private static String readString(DataInputStream in) throws IOException {
    int length = readCount(in);
    if (length < 0) {
      return null;
    }
    byte[] bytes = new byte[length];
    in.readFully(bytes);
    return new String(bytes, StandardCharsets.UTF_8);
  }

  /** A count or length, -1 for null, never more than the bytes left. */
  private static int readCount(DataInputStream in) throws IOException {
    int count = in.readInt();
    if (count < -1 || count > in.available()) {
      throw new IOException("Invalid length " + count);
    }
    return count;
  }
}
