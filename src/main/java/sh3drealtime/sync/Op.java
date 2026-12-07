package sh3drealtime.sync;

import sh3drealtime.sync.PropertyTable.Kind;

/** An operation on the shared home; opaque outside this package, encoded by {@link Codec}. */
public abstract class Op {
  final String id;

  private Op(String id) {
    this.id = id;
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
