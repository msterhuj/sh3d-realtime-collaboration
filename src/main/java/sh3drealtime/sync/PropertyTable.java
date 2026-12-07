package sh3drealtime.sync;

import com.eteks.sweethome3d.model.CatalogPieceOfFurniture;
import com.eteks.sweethome3d.model.CollectionListener;
import com.eteks.sweethome3d.model.Content;
import com.eteks.sweethome3d.model.Home;
import com.eteks.sweethome3d.model.HomeObject;
import com.eteks.sweethome3d.model.HomePieceOfFurniture;
import com.eteks.sweethome3d.model.UserPreferences;
import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Function;
import sh3drealtime.content.SharedContent;

/**
 * The synchronized model as data (.scratch/sync-temps-reel/table-proprietes.md). It alone drives the codec,
 * creation, comparison, application and fingerprint.
 */
final class PropertyTable {
  private PropertyTable() {}

  enum Kind {
    PIECE_OF_FURNITURE(HomePieceOfFurniture.class,
        new Property[] {
            property("catalogId", Type.STRING, HomePieceOfFurniture::getCatalogId, null),
            property("icon", Type.CONTENT,
                (HomePieceOfFurniture piece) -> SharedContent.of(piece.getIcon(), piece.getCatalogId()), null),
            property("model", Type.CONTENT,
                (HomePieceOfFurniture piece) -> SharedContent.of(piece.getModel(), piece.getCatalogId()), null)},
        group("position",
            property("x", Type.FLOAT, HomePieceOfFurniture::getX, (HomePieceOfFurniture p, Float v) -> p.setX(v)),
            property("y", Type.FLOAT, HomePieceOfFurniture::getY, (HomePieceOfFurniture p, Float v) -> p.setY(v)),
            property("angle", Type.FLOAT, HomePieceOfFurniture::getAngle,
                (HomePieceOfFurniture p, Float v) -> p.setAngle(v)))) {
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

    final Class<? extends HomeObject> type;
    final Property[] creation;
    final List<Group> groups;

    Kind(Class<? extends HomeObject> type, Property[] creation, Group... groups) {
      this.type = type;
      this.creation = creation;
      this.groups = Arrays.asList(groups);
    }

    /** Builds an object from its creation fields, before any group is applied. */
    abstract HomeObject create(String id, Object[] creation, UserPreferences preferences);

    /** The objects of this kind in the home, in collection order. */
    abstract List<? extends HomeObject> objects(Home home);

    /** Adds at {@code index}, already within bounds. */
    abstract void add(Home home, HomeObject object, int index);

    abstract void remove(Home home, HomeObject object);

    /** Registers {@code listener} for additions and deletions of this kind; returns its unregistration. */
    abstract Runnable listen(Home home, CollectionListener<HomeObject> listener);

    Object[] readCreation(HomeObject object) {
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

    Object[] read(HomeObject object) {
      return PropertyTable.read(properties, object);
    }

    void write(HomeObject object, Object[] values) {
      for (int i = 0; i < properties.length; i++) {
        properties[i].setter.accept(object, values[i]);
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

  enum Type {
    FLOAT {
      @Override
      void write(DataOutput out, Object value) throws IOException {
        out.writeFloat((Float) value);
      }

      @Override
      Object read(DataInput in) throws IOException {
        return in.readFloat();
      }
    },
    STRING {
      @Override
      void write(DataOutput out, Object value) throws IOException {
        out.writeBoolean(value != null);
        if (value != null) {
          out.writeUTF((String) value);
        }
      }

      @Override
      Object read(DataInput in) throws IOException {
        return in.readBoolean() ? in.readUTF() : null;
      }
    },
    /** A {@link SharedContent}, by its SHA-1. */
    CONTENT {
      @Override
      void write(DataOutput out, Object value) throws IOException {
        out.writeBoolean(value != null);
        if (value != null) {
          out.write(((SharedContent) value).sha1);
        }
      }

      @Override
      Object read(DataInput in) throws IOException {
        if (!in.readBoolean()) {
          return null;
        }
        byte[] sha1 = new byte[20];
        in.readFully(sha1);
        return SharedContent.received(sha1);
      }
    };

    abstract void write(DataOutput out, Object value) throws IOException;

    abstract Object read(DataInput in) throws IOException;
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

  private static Object[] read(Property[] properties, HomeObject object) {
    Object[] values = new Object[properties.length];
    for (int i = 0; i < properties.length; i++) {
      values[i] = properties[i].getter.apply(object);
    }
    return values;
  }
}
