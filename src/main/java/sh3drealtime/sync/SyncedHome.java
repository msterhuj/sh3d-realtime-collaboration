package sh3drealtime.sync;

import com.eteks.sweethome3d.model.CollectionEvent;
import com.eteks.sweethome3d.model.CollectionListener;
import com.eteks.sweethome3d.model.Home;
import com.eteks.sweethome3d.model.HomeObject;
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
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import sh3drealtime.sync.Op.Creation;
import sh3drealtime.sync.Op.Deletion;
import sh3drealtime.sync.Op.Update;
import sh3drealtime.sync.PropertyTable.Kind;

/**
 * A home as the session sees it: the known copy of every synchronized object and (object, group) pair, the
 * detection of local changes by comparison with it (ADR 0005), and the application of remote operations and
 * refusals. Confined to the executor standing in for the EDT.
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
  private final Map<String, HomeObject> added = new LinkedHashMap<>();
  private final Set<String> removed = new LinkedHashSet<>();
  private final Set<String> touchedWhileApplying = new HashSet<>();
  /** Per object created or deleted locally, the last unacknowledged opId that did it. */
  private final Map<String, Long> pendingExistence = new HashMap<>();
  private final Map<Long, List<Op>> unacknowledged = new HashMap<>();
  private final List<Runnable> unlisteners = new ArrayList<>();
  private boolean applying;
  private final PropertyChangeListener listener =
      event -> (applying ? touchedWhileApplying : touched).add(((HomeObject) event.getSource()).getId());
  private final CollectionListener<HomeObject> collectionListener = this::collectionChanged;

  public SyncedHome(Home home, UserPreferences preferences) {
    this.home = home;
    this.preferences = preferences;
    for (Kind kind : Kind.values()) {
      unlisteners.add(kind.listen(home, collectionListener));
    }
  }

  /** Starts tracking the objects already in the home. */
  public void trackHome() {
    for (Kind kind : Kind.values()) {
      for (HomeObject object : kind.objects(home)) {
        track(object, kind, kind.readCreation(object));
      }
    }
  }

  public void close() {
    for (Runnable unlistener : unlisteners) {
      unlistener.run();
    }
    for (Entry entry : entries.values()) {
      entry.object.removePropertyChangeListener(listener);
    }
    entries.clear();
  }

  /**
   * The changes made locally since the last call: deletions, creations, and the latest value of each changed
   * (object, group) pair.
   */
  public List<Op> collect() {
    List<Op> ops = new ArrayList<>();
    for (String id : removed) {
      if (!added.containsKey(id)) {
        untrack(entries.get(id));
        ops.add(new Deletion(id));
      }
    }
    for (HomeObject object : added.values()) {
      String id = object.getId();
      Kind kind = Kind.of(object);
      Entry known = entries.get(id);
      if (known != null && removed.contains(id) && known.kind == kind) {
        // Deleted then added back within one batch, as by undo: compared like any touched object.
        known.object.removePropertyChangeListener(listener);
        known.object = object;
        object.addPropertyChangeListener(listener);
        touched.add(id);
      } else {
        if (known != null) {
          // A second object with a known id replaces the known one here; the host refuses it if the id is in use there.
          untrack(known);
          removeSilently(known.object, known.kind);
        }
        Entry entry = track(object, kind, kind.readCreation(object));
        ops.add(entry.state(kind.objects(home).indexOf(object)));
      }
    }
    removed.clear();
    added.clear();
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

  /** Remote values of what {@code ops} wrote are ignored until {@code opId} is acknowledged. */
  public void pend(List<Op> ops, long opId) {
    for (Op op : ops) {
      if (op instanceof Update) {
        Update update = (Update) op;
        entries.get(update.id).pending[update.group] = opId;
      } else {
        pendingExistence.put(op.id, opId);
      }
    }
    unacknowledged.put(opId, ops);
  }

  /** Releases what {@code opId} wrote last; what was written again since stays pending. */
  public void acknowledge(long opId) {
    List<Op> ops = unacknowledged.remove(opId);
    if (ops == null) {
      return;
    }
    for (Op op : ops) {
      if (op instanceof Update) {
        Update update = (Update) op;
        Entry entry = entries.get(update.id);
        if (entry != null && entry.pending[update.group] == opId) {
          entry.pending[update.group] = 0;
        }
      } else {
        pendingExistence.remove(op.id, opId);
      }
    }
  }

  /**
   * Applies remote batches, in seq order, with the outcome of applying them one by one but writing each (object,
   * group) pair once, with its last value. Consecutive batches merge into runs; a batch starts a new run when it
   * creates an object the run already names, or names an object the run deletes.
   *
   * <p>A run applies outside any undoable edit: creations, then groups, then deletions. What pending local writes
   * contradict is skipped; a deletion always applies unless a local creation of the object is pending. The
   * authoritative state of each operation that cannot apply goes to its batch's refusals: the object for an id
   * already in use or of another kind, its absence for an unknown id. Local changes must be collected first.
   *
   * @param refusals receives one list per batch
   * @return per batch, the operations applied or without effect, refusals and values overwritten by a later batch
   *     excluded
   */
  public List<List<Op>> apply(List<List<Op>> batches, List<List<Op>> refusals) {
    checkCollected();
    List<List<Op>> applied = new ArrayList<>();
    for (int b = 0; b < batches.size(); b++) {
      applied.add(new ArrayList<>());
      refusals.add(new ArrayList<>());
    }
    int start = 0;
    Set<String> named = new HashSet<>();
    Set<String> deleted = new HashSet<>();
    for (int b = 0; b < batches.size(); b++) {
      for (Op op : batches.get(b)) {
        if (deleted.contains(op.id) || op instanceof Creation && named.contains(op.id)) {
          applyRun(batches.subList(start, b), applied.subList(start, b), refusals.subList(start, b));
          start = b;
          named.clear();
          deleted.clear();
          break;
        }
      }
      for (Op op : batches.get(b)) {
        named.add(op.id);
        if (op instanceof Deletion) {
          deleted.add(op.id);
        }
      }
    }
    int end = batches.size();
    applyRun(batches.subList(start, end), applied.subList(start, end), refusals.subList(start, end));
    return applied;
  }

  private void applyRun(List<List<Op>> batches, List<List<Op>> applied, List<List<Op>> refusals) {
    applying = true;
    try {
      for (int b = 0; b < batches.size(); b++) {
        for (Op op : batches.get(b)) {
          if (op instanceof Creation) {
            Entry entry = entries.get(op.id);
            if (entry != null) {
              refusals.get(b).add(state(entry));
            } else if (!pendingExistence.containsKey(op.id)) {
              create((Creation) op);
              applied.get(b).add(op);
            }
          }
        }
      }
      Map<List<Object>, Update> lastWrites = new HashMap<>();
      for (int b = 0; b < batches.size(); b++) {
        for (Op op : batches.get(b)) {
          if (op instanceof Update) {
            Update update = (Update) op;
            Entry entry = entries.get(update.id);
            if (entry == null) {
              if (!pendingExistence.containsKey(update.id)) {
                refusals.get(b).add(new Deletion(update.id));
              }
            } else if (entry.kind != update.kind) {
              refusals.get(b).add(state(entry));
            } else {
              lastWrites.put(pair(update), update);
            }
          }
        }
      }
      for (int b = 0; b < batches.size(); b++) {
        for (Op op : batches.get(b)) {
          if (op instanceof Update && lastWrites.get(pair((Update) op)) == op) {
            Update update = (Update) op;
            Entry entry = entries.get(update.id);
            if (entry.pending[update.group] == 0) {
              entry.kind.groups.get(update.group).write(entry.object, update.values);
            }
            applied.get(b).add(op);
          }
        }
      }
      for (int b = 0; b < batches.size(); b++) {
        for (Op op : batches.get(b)) {
          if (op instanceof Deletion && !pendingExistence.containsKey(op.id)) {
            delete(op.id);
            applied.get(b).add(op);
          }
        }
      }
    } finally {
      finishApplying();
    }
  }

  /**
   * Aligns on the authoritative state the host sent back for operations of {@code opId} it did not apply, except
   * where a later local write is pending: the host orders it after this state.
   */
  public void align(List<Op> refusals, long opId) {
    checkCollected();
    applying = true;
    try {
      for (Op op : refusals) {
        Long existence = pendingExistence.get(op.id);
        if (existence != null && existence > opId) {
          continue;
        }
        Entry entry = entries.get(op.id);
        if (op instanceof Deletion) {
          delete(op.id);
        } else if (op instanceof Creation) {
          if (entry != null) {
            replace(entry, (Creation) op, opId);
          } else {
            create((Creation) op);
          }
        } else {
          Update update = (Update) op;
          if (entry != null && entry.kind == update.kind && entry.pending[update.group] <= opId) {
            entry.kind.groups.get(update.group).write(entry.object, update.values);
          }
        }
      }
    } finally {
      finishApplying();
    }
  }

  /** One creation per object, kind by kind in home order, from the known copy. */
  public List<Op> fullState() {
    List<Op> ops = new ArrayList<>();
    for (Kind kind : Kind.values()) {
      List<? extends HomeObject> objects = kind.objects(home);
      for (int i = 0; i < objects.size(); i++) {
        ops.add(entries.get(objects.get(i).getId()).state(i));
      }
    }
    return ops;
  }

  /** A hash of the synchronized state, object by object in id order, ignoring collection order. */
  public String fingerprint() {
    try {
      MessageDigest digest = MessageDigest.getInstance("SHA-1");
      DataOutputStream out = new DataOutputStream(new DigestOutputStream(NULL_OUTPUT, digest));
      for (Entry entry : new TreeMap<>(entries).values()) {
        Codec.write(out, entry.state(0));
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
    return touched.isEmpty() && added.isEmpty() && removed.isEmpty() && unacknowledged.isEmpty();
  }

  private void collectionChanged(CollectionEvent<HomeObject> event) {
    if (applying) {
      return;
    }
    HomeObject object = event.getItem();
    String id = object.getId();
    if (event.getType() == CollectionEvent.Type.ADD) {
      added.put(id, object);
    } else if (added.get(id) == object) {
      added.remove(id);
    } else if (entries.containsKey(id)) {
      removed.add(id);
    }
  }

  private void checkCollected() {
    if (!touched.isEmpty() || !added.isEmpty() || !removed.isEmpty()) {
      throw new IllegalStateException("Local changes not collected");
    }
  }

  /** Re-reads the known copy of every object touched while applying, SH3D's cascades included. */
  private void finishApplying() {
    applying = false;
    for (String id : touchedWhileApplying) {
      Entry entry = entries.get(id);
      if (entry != null) {
        entry.readGroups();
      }
    }
    touchedWhileApplying.clear();
  }

  private static List<Object> pair(Update update) {
    return Arrays.asList(update.id, update.group);
  }

  private Creation state(Entry entry) {
    return entry.state(entry.kind.objects(home).indexOf(entry.object));
  }

  private Entry create(Creation creation) {
    HomeObject object = creation.kind.create(creation.id, creation.creation, preferences);
    for (int g = 0; g < creation.groups.length; g++) {
      creation.kind.groups.get(g).write(object, creation.groups[g]);
    }
    int size = creation.kind.objects(home).size();
    creation.kind.add(home, object, Math.max(0, Math.min(creation.index, size)));
    return track(object, creation.kind, creation.creation);
  }

  /** Replaces a local object by the authoritative one, keeping the groups a write later than {@code opId} owns. */
  private void replace(Entry local, Creation authoritative, long opId) {
    Object[][] groups = authoritative.groups.clone();
    boolean sameKind = local.kind == authoritative.kind;
    for (int g = 0; sameKind && g < groups.length; g++) {
      if (local.pending[g] > opId) {
        groups[g] = local.groups[g];
      }
    }
    delete(local.object.getId());
    Entry entry = create(new Creation(authoritative.kind, authoritative.id, authoritative.index,
        authoritative.creation, groups));
    for (int g = 0; sameKind && g < groups.length; g++) {
      if (local.pending[g] > opId) {
        entry.pending[g] = local.pending[g];
      }
    }
  }

  /** Deletes the object if present; its pending writes go with its entry. */
  private void delete(String id) {
    Entry entry = entries.get(id);
    if (entry != null) {
      untrack(entry);
      removeSilently(entry.object, entry.kind);
    }
  }

  private void removeSilently(HomeObject object, Kind kind) {
    boolean wasApplying = applying;
    applying = true;
    try {
      kind.remove(home, object);
    } finally {
      applying = wasApplying;
    }
  }

  private Entry track(HomeObject object, Kind kind, Object[] creation) {
    Entry entry = new Entry(object, kind, creation);
    entries.put(object.getId(), entry);
    object.addPropertyChangeListener(listener);
    return entry;
  }

  private void untrack(Entry entry) {
    entries.remove(entry.object.getId());
    entry.object.removePropertyChangeListener(listener);
  }

  private static final class Entry {
    HomeObject object;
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

    Creation state(int index) {
      return new Creation(kind, object.getId(), index, creation, groups.clone());
    }
  }
}
