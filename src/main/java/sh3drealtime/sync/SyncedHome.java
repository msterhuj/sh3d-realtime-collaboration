package sh3drealtime.sync;

import com.eteks.sweethome3d.model.Home;
import com.eteks.sweethome3d.model.HomeObject;
import com.eteks.sweethome3d.model.HomePieceOfFurniture;
import com.eteks.sweethome3d.model.UserPreferences;
import java.beans.PropertyChangeListener;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import sh3drealtime.sync.Op.Creation;
import sh3drealtime.sync.Op.Update;
import sh3drealtime.sync.PropertyTable.Kind;

/**
 * A home as the session sees it: the known copy of every synchronized (object, group) pair, the detection of
 * local changes by comparison with it (ADR 0005), and the application of remote operations. Confined to the
 * executor standing in for the EDT.
 */
public final class SyncedHome {
  private static final OutputStream NULL_OUTPUT = new OutputStream() {
    @Override
    public void write(int b) {}

    @Override
    public void write(byte[] b, int off, int len) {}
  };

  private final Home home;
  private final UserPreferences preferences;
  private final Map<String, Entry> entries = new HashMap<>();
  private final Set<String> touched = new LinkedHashSet<>();
  private final Set<String> touchedWhileApplying = new HashSet<>();
  private final Map<Long, List<Op>> unacknowledged = new HashMap<>();
  private boolean applying;
  private final PropertyChangeListener listener =
      event -> (applying ? touchedWhileApplying : touched).add(((HomeObject) event.getSource()).getId());

  public SyncedHome(Home home, UserPreferences preferences) {
    this.home = home;
    this.preferences = preferences;
  }

  /** Starts tracking the objects already in the home. */
  public void trackHome() {
    for (HomePieceOfFurniture piece : home.getFurniture()) {
      track(piece, Kind.of(piece));
    }
  }

  public void close() {
    for (Entry entry : entries.values()) {
      entry.object.removePropertyChangeListener(listener);
    }
    entries.clear();
  }

  /** The changes made locally since the last call: the latest value of each changed (object, group) pair. */
  public List<Op> collect() {
    List<Op> ops = new ArrayList<>();
    for (String id : touched) {
      Entry entry = entries.get(id);
      if (entry == null) {
        continue;
      }
      for (int g = 0; g < entry.groups.length; g++) {
        Object[] values = entry.kind.groups.get(g).read(entry.object);
        if (!Arrays.deepEquals(values, entry.groups[g])) {
          entry.groups[g] = values;
          ops.add(new Update(entry.kind, id, g, values));
        }
      }
    }
    touched.clear();
    return ops;
  }

  /** Remote values of the pairs written by {@code ops} are ignored until {@code opId} is acknowledged. */
  public void pend(List<Op> ops, long opId) {
    for (Op op : ops) {
      Update update = (Update) op;
      entries.get(update.id).pending[update.group] = opId;
    }
    unacknowledged.put(opId, ops);
  }

  /** Releases the pairs whose last write is {@code opId}; a pair written again since stays pending. */
  public void acknowledge(long opId) {
    List<Op> ops = unacknowledged.remove(opId);
    if (ops == null) {
      return;
    }
    for (Op op : ops) {
      Update update = (Update) op;
      Entry entry = entries.get(update.id);
      if (entry != null && entry.pending[update.group] == opId) {
        entry.pending[update.group] = 0;
      }
    }
  }

  /**
   * Applies remote operations outside any undoable edit, then re-reads the known copy of every object they
   * touched, SH3D's cascades included, so that nothing goes back out. Local changes must be collected first.
   */
  public void apply(List<Op> ops) {
    if (!touched.isEmpty()) {
      throw new IllegalStateException("Local changes not collected");
    }
    applying = true;
    try {
      for (Op op : ops) {
        if (op instanceof Creation && !entries.containsKey(op.id)) {
          create((Creation) op);
        }
      }
      for (Op op : ops) {
        if (op instanceof Update) {
          Update update = (Update) op;
          Entry entry = entries.get(update.id);
          if (entry != null && entry.pending[update.group] == 0) {
            entry.kind.groups.get(update.group).write(entry.object, update.values);
          }
        }
      }
    } finally {
      applying = false;
    }
    for (String id : touchedWhileApplying) {
      Entry entry = entries.get(id);
      if (entry != null) {
        entry.readGroups();
      }
    }
    touchedWhileApplying.clear();
  }

  /** One creation per object, in home order, from the known copy. */
  public List<Op> fullState() {
    List<Op> ops = new ArrayList<>();
    for (HomePieceOfFurniture piece : home.getFurniture()) {
      Entry entry = entries.get(piece.getId());
      ops.add(new Creation(entry.kind, entry.object.getId(), entry.creation, entry.groups.clone()));
    }
    return ops;
  }

  /** A hash of the synchronized state, object by object in id order, ignoring collection order. */
  public String fingerprint() {
    try {
      MessageDigest digest = MessageDigest.getInstance("SHA-1");
      DataOutputStream out = new DataOutputStream(new DigestOutputStream(NULL_OUTPUT, digest));
      for (Entry entry : new TreeMap<>(entries).values()) {
        Codec.write(out, new Creation(entry.kind, entry.object.getId(), entry.creation, entry.groups));
      }
      out.flush();
      StringBuilder hex = new StringBuilder();
      for (byte b : digest.digest()) {
        hex.append(String.format("%02x", b));
      }
      return hex.toString();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  /** True when nothing local is left to collect and no write awaits its acknowledgement. */
  public boolean isSettled() {
    return touched.isEmpty() && unacknowledged.isEmpty();
  }

  private void create(Creation creation) {
    HomeObject object = creation.kind.create(creation.id, creation.creation, preferences);
    for (int g = 0; g < creation.groups.length; g++) {
      creation.kind.groups.get(g).write(object, creation.groups[g]);
    }
    creation.kind.add(home, object);
    Entry entry = new Entry(object, creation.kind, creation.creation);
    entries.put(entry.object.getId(), entry);
    object.addPropertyChangeListener(listener);
  }

  private void track(HomeObject object, Kind kind) {
    entries.put(object.getId(), new Entry(object, kind, kind.readCreation(object)));
    object.addPropertyChangeListener(listener);
  }

  private static final class Entry {
    final HomeObject object;
    final Kind kind;
    final Object[] creation;
    final Object[][] groups;
    /** Per group, the last unacknowledged opId that wrote it, or 0. */
    final long[] pending;

    Entry(HomeObject object, Kind kind, Object[] creation) {
      this.object = object;
      this.kind = kind;
      this.creation = creation;
      this.groups = new Object[kind.groups.size()][];
      this.pending = new long[groups.length];
      readGroups();
    }

    void readGroups() {
      for (int g = 0; g < groups.length; g++) {
        groups[g] = kind.groups.get(g).read(object);
      }
    }
  }
}
