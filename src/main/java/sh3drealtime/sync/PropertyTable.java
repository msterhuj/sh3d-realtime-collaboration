package sh3drealtime.sync;

import com.eteks.sweethome3d.model.BackgroundImage;
import com.eteks.sweethome3d.model.Camera;
import com.eteks.sweethome3d.model.CatalogPieceOfFurniture;
import com.eteks.sweethome3d.model.CatalogTexture;
import com.eteks.sweethome3d.model.CollectionListener;
import com.eteks.sweethome3d.model.Compass;
import com.eteks.sweethome3d.model.Content;
import com.eteks.sweethome3d.model.Home;
import com.eteks.sweethome3d.model.HomeEnvironment;
import com.eteks.sweethome3d.model.HomeObject;
import com.eteks.sweethome3d.model.HomePieceOfFurniture;
import com.eteks.sweethome3d.model.HomePrint;
import com.eteks.sweethome3d.model.HomeTexture;
import com.eteks.sweethome3d.model.Level;
import com.eteks.sweethome3d.model.ObserverCamera;
import com.eteks.sweethome3d.model.UserPreferences;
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
    Object[] resolve(Home home, Object[] values) throws UnknownReference {
      Object[] model = new Object[properties.length];
      for (int i = 0; i < properties.length; i++) {
        model[i] = properties[i].type.model(home, values[i]);
      }
      return model;
    }

    void write(Object object, Object[] model) {
      for (int i = 0; i < properties.length; i++) {
        properties[i].setter.accept(object, model[i]);
      }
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
   * plain types, a {@link SharedContent} for a content, an id for a level, and the array of its fields' wire values
   * for a value object, so that the contents it holds are found and resolved like any other.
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
