package sh3drealtime.sync;

import java.util.ArrayList;
import java.util.List;
import sh3drealtime.content.SharedContent;
import sh3drealtime.sync.PropertyTable.Kind;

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
      if (op instanceof Creation) {
        collect(((Creation) op).creation, contents);
        collect(((Creation) op).groups, contents);
      } else if (op instanceof Update) {
        collect(((Update) op).values, contents);
      }
    }
    return contents;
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
  }

  static final class Deletion extends Op {
    Deletion(String id) {
      super(id);
    }
  }
}
