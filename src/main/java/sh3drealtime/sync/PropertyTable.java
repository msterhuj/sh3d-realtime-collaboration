package sh3drealtime.sync;

import com.eteks.sweethome3d.model.BackgroundImage;
import com.eteks.sweethome3d.model.Baseboard;
import com.eteks.sweethome3d.model.Camera;
import com.eteks.sweethome3d.model.CatalogPieceOfFurniture;
import com.eteks.sweethome3d.model.CatalogTexture;
import com.eteks.sweethome3d.model.CollectionListener;
import com.eteks.sweethome3d.model.Compass;
import com.eteks.sweethome3d.model.Content;
import com.eteks.sweethome3d.model.DimensionLine;
import com.eteks.sweethome3d.model.Home;
import com.eteks.sweethome3d.model.HomeEnvironment;
import com.eteks.sweethome3d.model.HomeObject;
import com.eteks.sweethome3d.model.HomePieceOfFurniture;
import com.eteks.sweethome3d.model.HomePrint;
import com.eteks.sweethome3d.model.HomeTexture;
import com.eteks.sweethome3d.model.Label;
import com.eteks.sweethome3d.model.Level;
import com.eteks.sweethome3d.model.ObserverCamera;
import com.eteks.sweethome3d.model.Polyline;
import com.eteks.sweethome3d.model.Room;
import com.eteks.sweethome3d.model.TextStyle;
import com.eteks.sweethome3d.model.TextureImage;
import com.eteks.sweethome3d.model.UserPreferences;
import com.eteks.sweethome3d.model.Wall;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.function.BiConsumer;
import java.util.function.Function;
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
      HomeObject create(String id, Object[] creation, UserPreferences preferences) {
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
      HomeObject create(String id, Object[] creation, UserPreferences preferences) {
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
      HomeObject create(String id, Object[] creation, UserPreferences preferences) {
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
      HomeObject create(String id, Object[] creation, UserPreferences preferences) {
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
      HomeObject create(String id, Object[] creation, UserPreferences preferences) {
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
      HomeObject create(String id, Object[] creation, UserPreferences preferences) {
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
    PIECE_OF_FURNITURE(HomePieceOfFurniture.class,
        new Property[] {
            property("catalogId", Type.STRING, HomePieceOfFurniture::getCatalogId, null),
            property("icon", Type.CONTENT,
                (HomePieceOfFurniture piece) -> SharedContent.of(piece.getIcon(), piece.getCatalogId()), null),
            property("model", Type.CONTENT,
                (HomePieceOfFurniture piece) -> SharedContent.of(piece.getModel(), piece.getCatalogId()), null)},
        group("level", property("level", Type.LEVEL, HomePieceOfFurniture::getLevel, HomePieceOfFurniture::setLevel)),
        group("position",
            property("x", Type.FLOAT, HomePieceOfFurniture::getX, HomePieceOfFurniture::setX),
            property("y", Type.FLOAT, HomePieceOfFurniture::getY, HomePieceOfFurniture::setY),
            property("angle", Type.FLOAT, HomePieceOfFurniture::getAngle, HomePieceOfFurniture::setAngle))) {
      @Override
      HomeObject create(String id, Object[] creation, UserPreferences preferences) {
        String catalogId = (String) creation[0];
        Content icon = SharedContent.content(creation[1]);
        Content model = SharedContent.content(creation[2]);
        CatalogPieceOfFurniture catalogPiece = catalogId == null
            ? null : preferences.getFurnitureCatalog().getPieceOfFurnitureWithId(catalogId);
        // ponytail: a piece missing from the local catalog gets a placeholder name and size until the furniture
        // groups carry them.
        HomePieceOfFurniture piece = new HomePieceOfFurniture(id, catalogPiece != null ? catalogPiece
            : new CatalogPieceOfFurniture(catalogId, "", null, icon, model, 100, 100, 100, 0, true, null, null, true,
                null, null));
        piece.setIcon(icon);
        piece.setModel(model);
        return piece;
      }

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
    };

    final Class<?> type;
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

    Kind(Class<?> type, boolean fixed, Property[] creation, Group... groups) {
      this.type = type;
      this.fixed = fixed;
      this.creation = creation;
      this.groups = Arrays.asList(groups);
    }

    /** The object of a fixed kind in {@code home}. */
    Object fixed(Home home) {
      throw new UnsupportedOperationException(name());
    }

    /** Builds an object from its creation fields, before any group is applied. */
    HomeObject create(String id, Object[] creation, UserPreferences preferences) {
      throw new UnsupportedOperationException(name());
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

    static Kind of(HomeObject object) {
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

    Group(String name, Property[] properties) {
      this.name = name;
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
   * plain types, a {@link SharedContent} for a content, an id for a level or a wall, a name for a wall pattern, and
   * the array of its fields' wire values for a value object, so that the contents it holds are found and resolved like
   * any other.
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
    /** Nullable. */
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
    /** Nullable. */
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

    Type(Type... fields) {
      this.fields = fields;
    }

    Object wire(Object model) {
      return fields.length == 0 || model == null ? model : fields(model);
    }

    Object model(Home home, Object wire) throws UnknownReference {
      return fields.length == 0 || wire == null ? wire : build(home, (Object[]) wire);
    }

    /** The model value; {@link #IGNORED} when it cannot be resolved locally. */
    Object model(Home home, UserPreferences preferences, Object wire) throws UnknownReference {
      return model(home, wire);
    }

    /** Value objects: nullable, then each field. */
    void write(DataOutputStream out, Object value) throws IOException {
      out.writeBoolean(value != null);
      for (int i = 0; value != null && i < fields.length; i++) {
        fields[i].write(out, ((Object[]) value)[i]);
      }
    }

    Object read(DataInputStream in) throws IOException {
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

  @SuppressWarnings("unchecked")
  private static <T, V> Property property(String name, Type type, Function<T, V> getter, BiConsumer<T, V> setter) {
    return new Property(name, type, (Function<Object, Object>) getter, (BiConsumer<Object, Object>) setter);
  }

  @SuppressWarnings("unchecked")
  private static <T> CollectionListener<T> cast(CollectionListener<HomeObject> listener) {
    return (CollectionListener<T>) (CollectionListener<?>) listener;
  }

  private static Group group(String name, Property... properties) {
    return new Group(name, properties);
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
