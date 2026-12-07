package sh3drealtime.sync;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import sh3drealtime.sync.Op.Creation;
import sh3drealtime.sync.Op.Update;
import sh3drealtime.sync.PropertyTable.Group;
import sh3drealtime.sync.PropertyTable.Kind;
import sh3drealtime.sync.PropertyTable.Property;

/** Binary encoding of operations, driven by the property table. Never Java serialization. */
public final class Codec {
  private static final int CREATION = 0;
  private static final int UPDATE = 1;
  private static final Kind[] KINDS = Kind.values();

  private Codec() {}

  public static void writeOps(DataOutputStream out, List<Op> ops) throws IOException {
    out.writeInt(ops.size());
    for (Op op : ops) {
      write(out, op);
    }
  }

  /** Reads operations from a whole frame: {@code in.available()} must be exact. */
  public static List<Op> readOps(DataInputStream in) throws IOException {
    int count = in.readInt();
    if (count < 0 || count > in.available()) {
      throw new IOException("Invalid operation count " + count);
    }
    List<Op> ops = new ArrayList<>();
    for (int i = 0; i < count; i++) {
      ops.add(read(in));
    }
    return ops;
  }

  static void write(DataOutputStream out, Op op) throws IOException {
    out.writeByte(op instanceof Creation ? CREATION : UPDATE);
    out.writeByte(op.kind.ordinal());
    out.writeUTF(op.id);
    if (op instanceof Creation) {
      Creation creation = (Creation) op;
      writeValues(out, op.kind.creation, creation.creation);
      for (int g = 0; g < op.kind.groups.size(); g++) {
        writeValues(out, op.kind.groups.get(g).properties, creation.groups[g]);
      }
    } else {
      Update update = (Update) op;
      out.writeByte(update.group);
      writeValues(out, op.kind.groups.get(update.group).properties, update.values);
    }
  }

  private static Op read(DataInputStream in) throws IOException {
    int type = in.readUnsignedByte();
    int kindIndex = in.readUnsignedByte();
    if (kindIndex >= KINDS.length) {
      throw new IOException("Unknown kind " + kindIndex);
    }
    Kind kind = KINDS[kindIndex];
    String id = in.readUTF();
    switch (type) {
      case CREATION: {
        Object[] creation = readValues(in, kind.creation);
        Object[][] groups = new Object[kind.groups.size()][];
        for (int g = 0; g < groups.length; g++) {
          groups[g] = readValues(in, kind.groups.get(g).properties);
        }
        return new Creation(kind, id, creation, groups);
      }
      case UPDATE: {
        int group = in.readUnsignedByte();
        if (group >= kind.groups.size()) {
          throw new IOException("Unknown group " + group + " of " + kind);
        }
        Group table = kind.groups.get(group);
        return new Update(kind, id, group, readValues(in, table.properties));
      }
      default:
        throw new IOException("Unknown operation " + type);
    }
  }

  private static void writeValues(DataOutputStream out, Property[] properties, Object[] values) throws IOException {
    for (int i = 0; i < properties.length; i++) {
      properties[i].type.write(out, values[i]);
    }
  }

  private static Object[] readValues(DataInputStream in, Property[] properties) throws IOException {
    Object[] values = new Object[properties.length];
    for (int i = 0; i < properties.length; i++) {
      values[i] = properties[i].type.read(in);
    }
    return values;
  }
}
