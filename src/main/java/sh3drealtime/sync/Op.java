package sh3drealtime.sync;

import static sh3drealtime.sync.PropertyTable.CONTAINER_GROUP;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import sh3drealtime.content.SharedContent;
import sh3drealtime.sync.PropertyTable.Group;
import sh3drealtime.sync.PropertyTable.Kind;
import sh3drealtime.sync.PropertyTable.Property;
import sh3drealtime.sync.PropertyTable.Type;

/** An operation on the shared home; opaque outside this package, encoded by {@link Codec}. */
public abstract class Op {
  final String id;

  private Op(String id) {
    this.id = id;
  }

  /** Every content value {@code ops} carry, the same content possibly more than once. */
  public static List<SharedContent> contents(List<Op> ops) {
    List<SharedContent> contents = new ArrayList<>();
    for (Op op : ops) {
      op.collectContents(contents);
    }
    return contents;
  }

  void collectContents(List<SharedContent> contents) {}

  /** What a later write of the same (object, group) pair, or custom property, overwrites. */
  List<Object> pair() {
    return Collections.singletonList(this);
  }

  /** The id this operation names, and the levels, furniture groups and children its values name. */
  Set<String> names() {
    Set<String> names = new HashSet<>();
    names.add(id);
    return names;
  }

  /** The ids of the objects the values of this operation name. */
  Set<String> references() {
    return new HashSet<>();
  }

  boolean isLevel() {
    return false;
  }

  /** A piece of furniture moving to another group or out of one. */
  boolean isMove() {
    return false;
  }

  private static void addReferences(Set<String> ids, Property[] properties, Object[] values) {
    for (int i = 0; i < values.length; i++) {
      properties[i].type.addReferences(values[i], ids);
    }
  }

  static void addLevels(Set<String> names, Group group, Object[] values) {
    for (int i = 0; i < values.length; i++) {
      if (group.properties[i].type == Type.LEVEL && values[i] != null) {
        names.add((String) values[i]);
      }
    }
  }

  static void addContainer(Set<String> names, Object[] container) {
    if (container[0] != null) {
      names.add((String) container[0]);
    }
  }

  private static void collect(Object[] values, List<SharedContent> contents) {
    for (Object value : values) {
      if (value instanceof SharedContent) {
        contents.add((SharedContent) value);
      } else if (value instanceof Object[]) {
        collect((Object[]) value, contents);
      }
    }
  }

  static final class Creation extends Op {
    final Kind kind;
    /** Position in the kind's home collection, clamped into bounds on application. */
    final int index;
    final Object[] creation;
    final Object[][] groups;

    Creation(Kind kind, String id, int index, Object[] creation, Object[][] groups) {
      super(id);
      this.kind = kind;
      this.index = index;
      this.creation = creation;
      this.groups = groups;
    }

    @Override
    void collectContents(List<SharedContent> contents) {
      collect(creation, contents);
      collect(groups, contents);
    }

    @Override
    Set<String> names() {
      Set<String> names = super.names();
      for (int g = 0; g < groups.length; g++) {
        addLevels(names, kind.groups.get(g), groups[g]);
      }
      if (kind.isFurniture()) {
        addContainer(names, groups[CONTAINER_GROUP]);
      }
      if (kind == Kind.FURNITURE_GROUP) {
        for (Object child : (Object[]) creation[0]) {
          names.add((String) child);
        }
      }
      return names;
    }

    @Override
    Set<String> references() {
      Set<String> ids = new HashSet<>();
      addReferences(ids, kind.creation, creation);
      for (int g = 0; g < groups.length; g++) {
        addReferences(ids, kind.groups.get(g).properties, groups[g]);
      }
      return ids;
    }

    @Override
    boolean isLevel() {
      return kind == Kind.LEVEL;
    }
  }

  static final class Update extends Op {
    final Kind kind;
    final int group;
    final Object[] values;

    Update(Kind kind, String id, int group, Object[] values) {
      super(id);
      this.kind = kind;
      this.group = group;
      this.values = values;
    }

    Group writtenGroup() {
      return kind.groups.get(group);
    }

    @Override
    void collectContents(List<SharedContent> contents) {
      collect(values, contents);
    }

    @Override
    List<Object> pair() {
      return Arrays.asList(id, group);
    }

    @Override
    Set<String> names() {
      Set<String> names = super.names();
      addLevels(names, writtenGroup(), values);
      if (isMove()) {
        addContainer(names, values);
      }
      return names;
    }

    @Override
    Set<String> references() {
      Set<String> ids = new HashSet<>();
      addReferences(ids, writtenGroup().properties, values);
      return ids;
    }

    @Override
    boolean isLevel() {
      return kind == Kind.LEVEL;
    }

    @Override
    boolean isMove() {
      return kind.isFurniture() && group == CONTAINER_GROUP;
    }
  }

  /** A custom property of an object or of the home: one key is one group. */
  static final class CustomProperty extends Op {
    final String key;
    /** A String, a {@link SharedContent}, or null when the property is removed. */
    final Object value;

    CustomProperty(String id, String key, Object value) {
      super(id);
      this.key = key;
      this.value = value;
    }

    @Override
    void collectContents(List<SharedContent> contents) {
      collect(new Object[] {value}, contents);
    }

    @Override
    List<Object> pair() {
      return Arrays.asList(id, key);
    }
  }

  static final class Deletion extends Op {
    Deletion(String id) {
      super(id);
    }
  }
}
