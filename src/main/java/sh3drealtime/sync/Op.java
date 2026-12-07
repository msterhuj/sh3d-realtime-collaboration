package sh3drealtime.sync;

import sh3drealtime.sync.PropertyTable.Kind;

/** An operation on the shared home; opaque outside this package, encoded by {@link Codec}. */
public abstract class Op {
  final Kind kind;
  final String id;

  private Op(Kind kind, String id) {
    this.kind = kind;
    this.id = id;
  }

  static final class Creation extends Op {
    final Object[] creation;
    final Object[][] groups;

    Creation(Kind kind, String id, Object[] creation, Object[][] groups) {
      super(kind, id);
      this.creation = creation;
      this.groups = groups;
    }
  }

  static final class Update extends Op {
    final int group;
    final Object[] values;

    Update(Kind kind, String id, int group, Object[] values) {
      super(kind, id);
      this.group = group;
      this.values = values;
    }
  }
}
