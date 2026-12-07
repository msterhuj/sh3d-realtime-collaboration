package sh3drealtime.sync;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import sh3drealtime.sync.Op.Creation;
import sh3drealtime.sync.Op.CustomProperty;
import sh3drealtime.sync.Op.Deletion;
import sh3drealtime.sync.Op.Update;
import sh3drealtime.sync.PropertyTable.Group;
import sh3drealtime.sync.PropertyTable.Kind;
import sh3drealtime.sync.PropertyTable.Property;
import sh3drealtime.sync.PropertyTable.Type;

/** Binary encoding of operations, driven by the property table. Never Java serialization. */
public final class Codec {
  private static final int CREATION = 0;
  private static final int UPDATE = 1;
  private static final int DELETION = 2;
  private static final int CUSTOM_PROPERTY = 3;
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
    if (op instanceof Creation) {
      Creation creation = (Creation) op;
      out.writeByte(CREATION);
      out.writeByte(creation.kind.ordinal());
      out.writeUTF(op.id);
      out.writeInt(creation.index);
      writeValues(out, creation.kind.creation, creation.creation);
      for (int g = 0; g < creation.kind.groups.size(); g++) {
        writeValues(out, creation.kind.groups.get(g).properties, creation.groups[g]);
      }
    } else if (op instanceof Update) {
      Update update = (Update) op;
      out.writeByte(UPDATE);
      out.writeByte(update.kind.ordinal());
      out.writeUTF(op.id);
      out.writeByte(update.group);
      writeValues(out, update.kind.groups.get(update.group).properties, update.values);
    } else if (op instanceof CustomProperty) {
      CustomProperty property = (CustomProperty) op;
      out.writeByte(CUSTOM_PROPERTY);
      out.writeUTF(op.id);
      out.writeUTF(property.key);
      Type.CUSTOM.write(out, property.value);
    } else {
      out.writeByte(DELETION);
      out.writeUTF(op.id);
    }
  }

  private static Op read(DataInputStream in) throws IOException {
    int type = in.readUnsignedByte();
    switch (type) {
      case CREATION: {
        Kind kind = readKind(in);
        String id = in.readUTF();
        int index = in.readInt();
        Object[] creation = readValues(in, kind.creation);
        Object[][] groups = new Object[kind.groups.size()][];
        for (int g = 0; g < groups.length; g++) {
          groups[g] = readValues(in, kind.groups.get(g).properties);
        }
        return new Creation(kind, id, index, creation, groups);
      }
      case UPDATE: {
        Kind kind = readKind(in);
        String id = in.readUTF();
        int group = in.readUnsignedByte();
        if (group >= kind.groups.size()) {
          throw new IOException("Unknown group " + group + " of " + kind);
        }
        Group table = kind.groups.get(group);
        return new Update(kind, id, group, readValues(in, table.properties));
      }
      case CUSTOM_PROPERTY:
        return new CustomProperty(in.readUTF(), in.readUTF(), Type.CUSTOM.read(in));
      case DELETION:
        return new Deletion(in.readUTF());
      default:
        throw new IOException("Unknown operation " + type);
    }
  }

  private static Kind readKind(DataInputStream in) throws IOException {
    int kindIndex = in.readUnsignedByte();
    if (kindIndex >= KINDS.length) {
      throw new IOException("Unknown kind " + kindIndex);
    }
    return KINDS[kindIndex];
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
