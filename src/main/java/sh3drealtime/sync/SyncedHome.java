package sh3drealtime.sync;

import com.eteks.sweethome3d.model.CollectionEvent;
import com.eteks.sweethome3d.model.CollectionListener;
import com.eteks.sweethome3d.model.Home;
import com.eteks.sweethome3d.model.HomeObject;
import com.eteks.sweethome3d.model.Level;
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
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.BiConsumer;
import java.util.function.Predicate;
import sh3drealtime.content.SharedContent;
import sh3drealtime.sync.Op.Creation;
import sh3drealtime.sync.Op.CustomProperty;
import sh3drealtime.sync.Op.Deletion;
import sh3drealtime.sync.Op.Update;
import sh3drealtime.sync.PropertyTable.Group;
import sh3drealtime.sync.PropertyTable.Kind;
import sh3drealtime.sync.PropertyTable.Type;
import sh3drealtime.sync.PropertyTable.UnknownReference;

/**
 * A home as the session sees it: the known copy of every synchronized object and (object, group) pair, the
 * detection of local changes by comparison with it (ADR 0005), and the application of remote operations and
 * refusals. Confined to the executor standing in for the EDT. The objects of fixed kinds (home, environment,
 * compass) are compared at every collection rather than on events.
 *
 * <p>A local change that may not go yet, as it uses a content still checked, is held: left out of the known copy
 * and of each collection until one takes it, or it is withdrawn. Remote values of a held pair go to the known copy
 * only: the held value, sent later, is ordered after them, and a withdrawn one gives way to them.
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
  private final List<Entry> fixedEntries = new ArrayList<>();
  /** Objects added here and not collected yet, as they wait for their contents, in order. */
  private final Map<String, HomeObject> heldCreations = new LinkedHashMap<>();
  /** Ids of the entries with a pair or custom property written here and not collected yet. */
  private final Set<String> heldEntries = new HashSet<>();
  private boolean applying;
  /** The level the user looks at, restored after each application. */
  private Level selectedLevel;
  private final PropertyChangeListener listener =
      event -> (applying ? touchedWhileApplying : touched).add(((HomeObject) event.getSource()).getId());
  private final CollectionListener<HomeObject> collectionListener = this::collectionChanged;

  public SyncedHome(Home home, UserPreferences preferences) {
    this.home = home;
    this.preferences = preferences;
    for (Kind kind : Kind.values()) {
      if (kind.fixed) {
        fixedEntries.add(track(kind.name(), kind.fixed(home), kind, new Object[0]));
      } else if (kind.collection == kind) {
        unlisteners.add(kind.listen(home, collectionListener));
      }
    }
  }

  /** Starts tracking the objects already in the home. */
  public void trackHome() {
    for (Kind collection : Kind.values()) {
      if (!collection.fixed && collection.collection == collection) {
        for (Object object : collection.objects(home)) {
          HomeObject homeObject = (HomeObject) object;
          Kind kind = Kind.of(homeObject);
          track(homeObject.getId(), homeObject, kind, kind.readCreation(homeObject));
        }
      }
    }
  }

  public void close() {
    for (Runnable unlistener : unlisteners) {
      unlistener.run();
    }
    for (Entry entry : new ArrayList<>(entries.values())) {
      untrack(entry);
    }
  }

  /**
   * The changes made locally since the last call: deletions, creations, and the latest value of each changed
   * (object, group) pair, custom properties included.
   */
  public List<Op> collect() {
    return collect(op -> true);
  }

  /**
   * Like {@link #collect()}, but holds each change {@code ready} rejects, and what names an object whose creation is
   * held, until a later collection takes it.
   */
  public List<Op> collect(Predicate<Op> ready) {
    List<Op> ops = new ArrayList<>();
    for (String id : removed) {
      if (!added.containsKey(id)) {
        untrack(entries.get(id));
        ops.add(new Deletion(id));
      }
    }
    Map<String, HomeObject> creations = new LinkedHashMap<>(heldCreations);
    heldCreations.clear();
    for (HomeObject object : added.values()) {
      String id = object.getId();
      Kind kind = Kind.of(object);
      Entry known = entries.get(id);
      if (known != null && removed.contains(id) && known.kind == kind) {
        // Deleted then added back within one batch, as by undo: compared like any touched object.
        ((HomeObject) known.object).removePropertyChangeListener(listener);
        known.object = object;
        object.addPropertyChangeListener(listener);
        touched.add(id);
      } else {
        if (known != null) {
          // A second object with a known id replaces the known one here; the host refuses it if the id is in use there.
          untrack(known);
          removeSilently((HomeObject) known.object, known.kind);
        }
        creations.put(id, object);
      }
    }
    removed.clear();
    added.clear();
    Map<String, List<Op>> states = new LinkedHashMap<>();
    for (HomeObject object : creations.values()) {
      List<Op> state = stateOf(object);
      if (state.stream().allMatch(ready)) {
        states.put(object.getId(), state);
      } else {
        heldCreations.put(object.getId(), object);
      }
    }
    for (boolean more = true; more; ) {
      more = false;
      for (Iterator<Map.Entry<String, List<Op>>> i = states.entrySet().iterator(); i.hasNext(); ) {
        Map.Entry<String, List<Op>> state = i.next();
        if (state.getValue().stream().anyMatch(this::namesHeld)) {
          heldCreations.put(state.getKey(), creations.get(state.getKey()));
          i.remove();
          more = true;
        }
      }
    }
    for (Map.Entry<String, List<Op>> state : states.entrySet()) {
      HomeObject object = creations.get(state.getKey());
      track(object.getId(), object, Kind.of(object), ((Creation) state.getValue().get(0)).creation);
      ops.addAll(state.getValue());
    }
    Set<String> compared = new LinkedHashSet<>(touched);
    compared.addAll(heldEntries);
    for (String id : compared) {
      Entry entry = entries.get(id);
      if (entry != null && !entry.kind.fixed) {
        compare(entry, ops, ready);
      }
    }
    touched.clear();
    for (Entry entry : fixedEntries) {
      compare(entry, ops, ready);
    }
    return ops;
  }

  /** Adds to {@code ops} what differs from the known copy and may go, taken in the known copy; holds the rest. */
  private void compare(Entry entry, List<Op> ops, Predicate<Op> ready) {
    Arrays.fill(entry.held, false);
    entry.heldCustom.clear();
    heldEntries.remove(entry.id);
    for (Op op : entry.diff()) {
      if (ready.test(op) && !namesHeld(op)) {
        ops.add(op);
        entry.take(op);
      } else {
        entry.hold(op);
        heldEntries.add(entry.id);
      }
    }
  }

  /** True if {@code op} names an object whose creation is held. */
  private boolean namesHeld(Op op) {
    if (heldCreations.isEmpty()) {
      return false;
    }
    for (String id : references(op)) {
      if (heldCreations.containsKey(id)) {
        return true;
      }
    }
    return false;
  }

  /** The creation of an object not tracked, and its custom properties. */
  private List<Op> stateOf(HomeObject object) {
    Kind kind = Kind.of(object);
    return new Entry(object.getId(), object, kind, kind.readCreation(object))
        .state(kind.collection.objects(home).indexOf(object));
  }

  /**
   * Takes back the held changes {@code refused} matches, outside any undoable edit: a held creation is deleted, a
   * held pair or custom property gets its known value back. {@code taken} receives each, with its object. Local
   * changes must be collected first.
   */
  public void withdraw(Predicate<Op> refused, BiConsumer<Object, Op> taken) {
    checkCollected();
    startApplying();
    try {
      for (HomeObject object : new ArrayList<>(heldCreations.values())) {
        // One deleted with a level withdrawn before it is gone already.
        if (heldCreations.get(object.getId()) == object) {
          for (Op op : stateOf(object)) {
            if (refused.test(op)) {
              heldCreations.remove(object.getId());
              removeSilently(object, Kind.of(object));
              taken.accept(object, op);
              break;
            }
          }
        }
      }
      for (String id : new ArrayList<>(heldEntries)) {
        Entry entry = entries.get(id);
        for (Op op : entry.diff()) {
          if (entry.holds(op) && refused.test(op)) {
            entry.restore(op, home, preferences);
            taken.accept(entry.object, op);
          }
        }
        if (!entry.holds()) {
          heldEntries.remove(id);
        }
      }
    } finally {
      finishApplying();
    }
  }

  /** Remote values of what {@code ops} wrote are ignored until {@code opId} is acknowledged. */
  public void pend(List<Op> ops, long opId) {
    for (Op op : ops) {
      if (op instanceof Update) {
        Update update = (Update) op;
        entries.get(update.id).pending[update.group] = opId;
      } else if (op instanceof CustomProperty) {
        entries.get(op.id).pendingCustom.put(((CustomProperty) op).key, opId);
      } else {
        pendingExistence.put(op.id, opId);
      }
    }
    unacknowledged.put(opId, ops);
  }

  /** The authoritative state for operations not applied: the object, its group's values, or its absence. */
  public List<Op> refusalsOf(List<Op> ops) {
    List<Op> refusals = new ArrayList<>();
    for (Op op : ops) {
      Entry entry = entries.get(op.id);
      if (entry == null) {
        refusals.add(new Deletion(op.id));
      } else if (op instanceof Update && ((Update) op).kind == entry.kind) {
        int group = ((Update) op).group;
        refusals.add(new Update(entry.kind, op.id, group, entry.groups[group]));
      } else if (op instanceof CustomProperty) {
        String key = ((CustomProperty) op).key;
        refusals.add(new CustomProperty(op.id, key, entry.custom.get(key)));
      } else {
        refusals.addAll(state(entry));
      }
    }
    return refusals;
  }

  /** Every synchronized object of {@code home}, the home itself included, kind by kind in home order. */
  public static List<Object> objects(Home home) {
    List<Object> objects = new ArrayList<>();
    for (Kind kind : Kind.values()) {
      if (kind.fixed || kind.collection == kind) {
        objects.addAll(kind.objects(home));
      }
    }
    return objects;
  }

  /** Every content {@code objects} use, in order, with the objects using it. */
  public static Map<SharedContent, List<Object>> contents(List<Object> objects) {
    Map<SharedContent, List<Object>> contents = new LinkedHashMap<>();
    for (Object object : objects) {
      Kind kind = Kind.of(object);
      String id = kind.fixed ? kind.name() : ((HomeObject) object).getId();
      List<Op> state = new ArrayList<>();
      Object[][] groups = new Object[kind.groups.size()][];
      for (int g = 0; g < groups.length; g++) {
        groups[g] = kind.groups.get(g).read(object);
      }
      state.add(new Creation(kind, id, 0, kind.readCreation(object), groups));
      for (Map.Entry<String, Object> property : PropertyTable.readCustom(object).entrySet()) {
        state.add(new CustomProperty(id, property.getKey(), property.getValue()));
      }
      for (SharedContent content : Op.contents(state)) {
        List<Object> users = contents.computeIfAbsent(content, c -> new ArrayList<>());
        if (!users.contains(object)) {
          users.add(object);
        }
      }
    }
    return contents;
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
      } else if (op instanceof CustomProperty) {
        Entry entry = entries.get(op.id);
        if (entry != null) {
          entry.pendingCustom.remove(((CustomProperty) op).key, opId);
        }
      } else {
        pendingExistence.remove(op.id, opId);
      }
    }
  }

  /**
   * Applies remote batches, in seq order, with the outcome of applying them one by one but writing each (object,
   * group) pair once, with its last value. Consecutive batches merge into runs; a batch starts a new run when it
   * creates an object the run already names, or names an object or a level the run deletes.
   *
   * <p>A run applies outside any undoable edit: creations, then groups, then deletions, levels before other objects.
   * The groups of an object are written in table order, whichever batch they come from, and a group SH3D resets
   * silently is written again last. What pending local writes contradict is skipped; a deletion always applies unless
   * a local creation of the object is pending. The authoritative state of each operation that cannot apply goes to its batch's refusals: the whole
   * object for an id already in use, of another kind, or a group naming an unknown level; its absence for an unknown
   * id or a creation naming an unknown level. Local changes must be collected first.
   *
   * @param refusals receives one list per batch
   * @return per batch, the operations applied or without effect, refusals and values overwritten by a later batch
   *     excluded
   */
  public List<List<Op>> apply(List<List<Op>> batches, List<List<Op>> refusals) {
    checkCollected();
    List<List<Op>> ordered = new ArrayList<>();
    List<List<Op>> applied = new ArrayList<>();
    for (List<Op> batch : batches) {
      List<Op> levelsFirst = new ArrayList<>(batch);
      levelsFirst.sort(Comparator.comparing(op -> !isLevel(op)));
      ordered.add(levelsFirst);
      applied.add(new ArrayList<>());
      refusals.add(new ArrayList<>());
    }
    int start = 0;
    Set<String> named = new HashSet<>();
    Set<String> deleted = new HashSet<>();
    for (int b = 0; b < ordered.size(); b++) {
      for (Op op : ordered.get(b)) {
        if (op instanceof Creation && named.contains(op.id) || !Collections.disjoint(deleted, names(op))) {
          applyRun(ordered.subList(start, b), applied.subList(start, b), refusals.subList(start, b));
          start = b;
          named.clear();
          deleted.clear();
          break;
        }
      }
      for (Op op : ordered.get(b)) {
        named.add(op.id);
        if (op instanceof Deletion) {
          deleted.add(op.id);
        }
      }
    }
    int end = ordered.size();
    applyRun(ordered.subList(start, end), applied.subList(start, end), refusals.subList(start, end));
    return applied;
  }

  private void applyRun(List<List<Op>> batches, List<List<Op>> applied, List<List<Op>> refusals) {
    startApplying();
    try {
      List<Creation> created = new ArrayList<>();
      for (int b = 0; b < batches.size(); b++) {
        for (Op op : batches.get(b)) {
          if (op instanceof Creation) {
            Entry entry = entries.get(op.id);
            if (entry != null) {
              refusals.get(b).addAll(state(entry));
            } else if (!pendingExistence.containsKey(op.id)) {
              try {
                create((Creation) op);
                applied.get(b).add(op);
                created.add((Creation) op);
              } catch (UnknownReference e) {
                refusals.get(b).add(new Deletion(op.id));
              }
            }
          }
        }
      }
      // A joint to a wall created later in the run resolved to null: written again now that the run's walls exist.
      for (Creation creation : created) {
        for (int g = 0; g < creation.groups.length; g++) {
          if (creation.kind.groups.get(g).namesWall()) {
            write(entries.get(creation.id), new Update(creation.kind, creation.id, g, creation.groups[g]), 0);
          }
        }
      }
      Map<List<Object>, Op> lastWrites = new HashMap<>();
      for (int b = 0; b < batches.size(); b++) {
        for (Op op : batches.get(b)) {
          if (op instanceof Update || op instanceof CustomProperty) {
            Entry entry = entries.get(op.id);
            if (entry == null) {
              if (!pendingExistence.containsKey(op.id)) {
                refusals.get(b).add(new Deletion(op.id));
              }
            } else if (op instanceof Update && entry.kind != ((Update) op).kind) {
              refusals.get(b).addAll(state(entry));
            } else {
              lastWrites.put(pair(op), op);
            }
          }
        }
      }
      Map<String, List<Op>> writes = new LinkedHashMap<>();
      Map<Op, Integer> batchOf = new IdentityHashMap<>();
      for (int b = 0; b < batches.size(); b++) {
        for (Op op : batches.get(b)) {
          if (lastWrites.get(pair(op)) == op) {
            writes.computeIfAbsent(op.id, id -> new ArrayList<>()).add(op);
            batchOf.put(op, b);
          }
        }
      }
      for (List<Op> ops : writes.values()) {
        ops.sort(Comparator.comparingInt(op -> op instanceof Update ? ((Update) op).group : Integer.MAX_VALUE));
        Entry entry = entries.get(ops.get(0).id);
        Set<Integer> written = new HashSet<>();
        for (Op op : ops) {
          if (op instanceof Update && entry.pending[((Update) op).group] == 0) {
            written.add(((Update) op).group);
          }
          int b = batchOf.get(op);
          if (write(entry, op, 0)) {
            applied.get(b).add(op);
          } else {
            refusals.get(b).addAll(state(entry));
          }
        }
        for (int g = 0; !written.isEmpty() && g < entry.groups.length; g++) {
          if (entry.kind.groups.get(g).resetByOthers && !written.contains(g)) {
            write(entry, new Update(entry.kind, entry.id, g, entry.groups[g]), Long.MAX_VALUE);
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
    startApplying();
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
          try {
            if (entry != null) {
              replace(entry, (Creation) op, opId);
            } else {
              create((Creation) op);
            }
          } catch (UnknownReference e) {
            // Unknown here too: a later batch deletes the object, or brings its level.
          }
        } else if (entry != null && (!(op instanceof Update) || entry.kind == ((Update) op).kind)) {
          write(entry, op, opId);
        }
      }
    } finally {
      finishApplying();
    }
  }

  /**
   * Merges the full state received on reconnecting with what was done here since the host last acknowledged it
   * (ADR 0009), and returns what to send again: a pair or custom property written here whose value differs from
   * the state, a creation the state lacks, a deletion of an object the state has. Everything else takes the state,
   * its deletions included. Every pending write is dropped: those returned are the only ones left.
   */
  public List<Op> merge(List<Op> state, Predicate<Op> ready) {
    Set<List<Object>> written = new HashSet<>();
    Set<String> created = new HashSet<>();
    Set<String> deleted = new HashSet<>();
    List<List<Op>> local = new ArrayList<>(unacknowledged.values());
    local.add(collect(ready));
    for (List<Op> ops : local) {
      for (Op op : ops) {
        if (op instanceof Creation) {
          created.add(op.id);
        } else if (op instanceof Deletion) {
          deleted.add(op.id);
        } else {
          written.add(pair(op));
        }
      }
    }
    unacknowledged.clear();
    pendingExistence.clear();
    for (Entry entry : entries.values()) {
      Arrays.fill(entry.pending, 0);
      entry.pendingCustom.clear();
    }
    List<Op> deletions = new ArrayList<>();
    List<Op> creations = new ArrayList<>();
    List<Op> writes = new ArrayList<>();
    Map<String, Map<String, Object>> custom = new HashMap<>();
    startApplying();
    try {
      for (Op op : state) {
        custom.computeIfAbsent(op.id, id -> new HashMap<>());
        Entry entry = entries.get(op.id);
        if (op instanceof Creation) {
          Creation authoritative = (Creation) op;
          if (entry != null && entry.kind != authoritative.kind) {
            delete(op.id);
            entry = null;
          }
          if (entry == null) {
            if (deleted.contains(op.id)) {
              deletions.add(new Deletion(op.id));
            } else {
              try {
                create(authoritative);
              } catch (UnknownReference e) {
                // The state creates levels before what they hold.
              }
            }
          } else {
            for (int g = 0; g < entry.groups.length; g++) {
              merge(entry, new Update(entry.kind, op.id, g, authoritative.groups[g]), written, writes);
            }
          }
        } else if (op instanceof Update) {
          if (entry != null) {
            merge(entry, op, written, writes);
          }
        } else if (op instanceof CustomProperty) {
          custom.get(op.id).put(((CustomProperty) op).key, ((CustomProperty) op).value);
        }
      }
      for (Map.Entry<String, Map<String, Object>> object : custom.entrySet()) {
        Entry entry = entries.get(object.getKey());
        if (entry == null) {
          continue;
        }
        Set<String> keys = new TreeSet<>(entry.custom.keySet());
        keys.addAll(object.getValue().keySet());
        for (String key : keys) {
          merge(entry, new CustomProperty(entry.id, key, object.getValue().get(key)), written, writes);
        }
      }
      for (Entry entry : new ArrayList<>(entries.values())) {
        if (entries.get(entry.id) != entry || custom.containsKey(entry.id)) {
          continue;
        }
        if (created.contains(entry.id)) {
          creations.addAll(state(entry));
        } else {
          delete(entry.id);
        }
      }
    } finally {
      finishApplying();
    }
    for (Entry entry : entries.values()) {
      entry.readGroups();
    }
    List<Op> resent = new ArrayList<>(deletions);
    resent.addAll(creations);
    resent.addAll(writes);
    return resent;
  }

  /** Keeps the local value of a pair written here that differs from the state's, else writes the state's. */
  private void merge(Entry entry, Op authoritative, Set<List<Object>> written, List<Op> writes) {
    Op local;
    if (authoritative instanceof Update) {
      Update update = (Update) authoritative;
      if (Arrays.deepEquals(entry.groups[update.group], update.values)) {
        return;
      }
      local = new Update(entry.kind, entry.id, update.group, entry.groups[update.group]);
    } else {
      CustomProperty property = (CustomProperty) authoritative;
      if (Objects.deepEquals(entry.custom.get(property.key), property.value)) {
        return;
      }
      local = new CustomProperty(entry.id, property.key, entry.custom.get(property.key));
    }
    if (written.contains(pair(authoritative))) {
      writes.add(local);
    } else {
      write(entry, authoritative, 0);
    }
  }

  /**
   * From the known copy: every group of the fixed objects, then one creation per object, kind by kind in home order,
   * each followed by its custom properties.
   */
  public List<Op> fullState() {
    List<Op> ops = new ArrayList<>();
    for (Entry entry : fixedEntries) {
      for (int g = 0; g < entry.groups.length; g++) {
        ops.add(new Update(entry.kind, entry.id, g, entry.groups[g]));
      }
      ops.addAll(entry.customOps());
    }
    for (Kind kind : Kind.values()) {
      if (!kind.fixed && kind.collection == kind) {
        List<?> objects = kind.objects(home);
        for (int i = 0; i < objects.size(); i++) {
          ops.addAll(entries.get(((HomeObject) objects.get(i)).getId()).state(i));
        }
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
        for (Op op : entry.state(0)) {
          Codec.write(out, op);
        }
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
    if (!touched.isEmpty() || !added.isEmpty() || !removed.isEmpty() || !unacknowledged.isEmpty()
        || !heldCreations.isEmpty() || !heldEntries.isEmpty()) {
      return false;
    }
    for (Entry entry : fixedEntries) {
      if (!entry.diff().isEmpty()) {
        return false;
      }
    }
    return true;
  }

  private void collectionChanged(CollectionEvent<HomeObject> event) {
    HomeObject object = event.getItem();
    String id = object.getId();
    if (applying) {
      // A deletion SH3D cascades from an applied one, as deleting a level deletes the objects at that level.
      Entry entry = entries.get(id);
      if (event.getType() == CollectionEvent.Type.DELETE) {
        if (entry != null && entry.object == object) {
          untrack(entry);
        }
        heldCreations.remove(id, object);
      }
      return;
    }
    if (event.getType() == CollectionEvent.Type.ADD) {
      added.put(id, object);
    } else if (added.get(id) == object) {
      added.remove(id);
    } else if (heldCreations.get(id) == object) {
      heldCreations.remove(id);
    } else if (entries.containsKey(id)) {
      removed.add(id);
    }
  }

  private void checkCollected() {
    if (!touched.isEmpty() || !added.isEmpty() || !removed.isEmpty()) {
      throw new IllegalStateException("Local changes not collected");
    }
  }

  private static boolean isLevel(Op op) {
    return op instanceof Creation && ((Creation) op).kind == Kind.LEVEL
        || op instanceof Update && ((Update) op).kind == Kind.LEVEL;
  }

  private void startApplying() {
    applying = true;
    selectedLevel = home.getSelectedLevel();
  }

  /**
   * Restores the level the user looked at, unless it is gone, then re-reads the known copy of the fixed objects and
   * of every object touched while applying, SH3D's cascades included.
   */
  private void finishApplying() {
    if (home.getLevels().contains(selectedLevel)) {
      home.setSelectedLevel(selectedLevel);
    }
    selectedLevel = null;
    applying = false;
    for (String id : touchedWhileApplying) {
      Entry entry = entries.get(id);
      if (entry != null) {
        entry.readGroups();
      }
    }
    touchedWhileApplying.clear();
    for (Entry entry : fixedEntries) {
      entry.readGroups();
    }
  }

  /** What a later write of the same (object, group) pair, or custom property, overwrites. */
  private static List<Object> pair(Op op) {
    if (op instanceof Update) {
      return Arrays.asList(op.id, ((Update) op).group);
    }
    return op instanceof CustomProperty ? Arrays.asList(op.id, ((CustomProperty) op).key)
        : Collections.singletonList(op);
  }

  /** The id an operation names, and the levels its values name. */
  private static Set<String> names(Op op) {
    Set<String> names = new HashSet<>();
    names.add(op.id);
    if (op instanceof Creation) {
      Creation creation = (Creation) op;
      for (int g = 0; g < creation.groups.length; g++) {
        addLevels(names, creation.kind.groups.get(g), creation.groups[g]);
      }
    } else if (op instanceof Update) {
      Update update = (Update) op;
      addLevels(names, update.kind.groups.get(update.group), update.values);
    }
    return names;
  }

  /** The ids of the levels and walls the values of {@code op} name. */
  private static Set<String> references(Op op) {
    Set<String> ids = new HashSet<>();
    if (op instanceof Creation) {
      Creation creation = (Creation) op;
      for (int g = 0; g < creation.groups.length; g++) {
        addReferences(ids, creation.kind.groups.get(g), creation.groups[g]);
      }
    } else if (op instanceof Update) {
      Update update = (Update) op;
      addReferences(ids, update.kind.groups.get(update.group), update.values);
    }
    return ids;
  }

  private static void addReferences(Set<String> ids, Group group, Object[] values) {
    for (int i = 0; i < values.length; i++) {
      group.properties[i].type.addReferences(values[i], ids);
    }
  }

  private static void addLevels(Set<String> names, Group group, Object[] values) {
    for (int i = 0; i < values.length; i++) {
      if (group.properties[i].type == Type.LEVEL && values[i] != null) {
        names.add((String) values[i]);
      }
    }
  }

  /**
   * Writes an update or a custom property unless a local write later than {@code opId} is pending on it.
   *
   * @return false if it names an unknown level
   */
  private boolean write(Entry entry, Op op, long opId) {
    if (op instanceof CustomProperty) {
      CustomProperty property = (CustomProperty) op;
      if (entry.pendingCustom.getOrDefault(property.key, 0L) > opId) {
        return true;
      }
      if (entry.holds(op)) {
        entry.take(op);
      } else {
        PropertyTable.writeCustom(entry.object, property.key, property.value);
      }
      return true;
    }
    Update update = (Update) op;
    if (entry.pending[update.group] <= opId) {
      Group group = entry.kind.groups.get(update.group);
      try {
        Object[] values = group.resolve(home, preferences, update.values);
        if (entry.holds(op)) {
          entry.take(op);
        } else {
          group.write(entry.object, values);
        }
      } catch (UnknownReference e) {
        return false;
      }
    }
    return true;
  }

  private List<Op> state(Entry entry) {
    return entry.state(entry.kind.collection.objects(home).indexOf(entry.object));
  }

  /** Adds the object, then writes its groups: adding gives it the selected level, its level group then fixes it. */
  private Entry create(Creation creation) throws UnknownReference {
    Object[][] values = new Object[creation.groups.length][];
    for (int g = 0; g < values.length; g++) {
      values[g] = creation.kind.groups.get(g).resolve(home, preferences, creation.groups[g]);
    }
    HomeObject object = creation.kind.create(creation.id, creation.creation, values, preferences);
    Kind collection = creation.kind.collection;
    collection.add(home, object, Math.max(0, Math.min(creation.index, collection.objects(home).size())));
    for (int g = 0; g < values.length; g++) {
      creation.kind.groups.get(g).write(object, values[g]);
    }
    return track(creation.id, object, creation.kind, creation.creation);
  }

  /**
   * Replaces a local object by the authoritative one, keeping the groups and custom properties a write later than
   * {@code opId} owns.
   */
  private void replace(Entry local, Creation authoritative, long opId) throws UnknownReference {
    Object[][] groups = authoritative.groups.clone();
    boolean sameKind = local.kind == authoritative.kind;
    for (int g = 0; sameKind && g < groups.length; g++) {
      if (local.pending[g] > opId) {
        groups[g] = local.groups[g];
      }
    }
    delete(local.id);
    Entry entry = create(new Creation(authoritative.kind, authoritative.id, authoritative.index,
        authoritative.creation, groups));
    for (int g = 0; sameKind && g < groups.length; g++) {
      if (local.pending[g] > opId) {
        entry.pending[g] = local.pending[g];
      }
    }
    for (Map.Entry<String, Long> pending : local.pendingCustom.entrySet()) {
      if (pending.getValue() > opId) {
        PropertyTable.writeCustom(entry.object, pending.getKey(), local.custom.get(pending.getKey()));
        entry.pendingCustom.put(pending.getKey(), pending.getValue());
      }
    }
  }

  /** Deletes the object if present; its pending writes go with its entry. */
  private void delete(String id) {
    Entry entry = entries.get(id);
    if (entry != null && !entry.kind.fixed) {
      untrack(entry);
      removeSilently((HomeObject) entry.object, entry.kind);
    }
  }

  private void removeSilently(HomeObject object, Kind kind) {
    boolean wasApplying = applying;
    applying = true;
    try {
      kind.collection.remove(home, object);
    } finally {
      applying = wasApplying;
    }
  }

  private Entry track(String id, Object object, Kind kind, Object[] creation) {
    Entry entry = new Entry(id, object, kind, creation);
    entries.put(id, entry);
    if (!kind.fixed) {
      ((HomeObject) object).addPropertyChangeListener(listener);
    }
    return entry;
  }

  private void untrack(Entry entry) {
    entries.remove(entry.id);
    heldEntries.remove(entry.id);
    if (!entry.kind.fixed) {
      ((HomeObject) entry.object).removePropertyChangeListener(listener);
    }
  }

  private static final class Entry {
    final String id;
    Object object;
    final Kind kind;
    final Object[] creation;
    final Object[][] groups;
    /** Per group, the last unacknowledged opId that wrote it, or 0. */
    final long[] pending;
    SortedMap<String, Object> custom;
    /** Per custom property key, the last unacknowledged opId that wrote it. */
    final Map<String, Long> pendingCustom = new HashMap<>();
    /** Per group, true while its local value is held out of the known copy. */
    final boolean[] held;
    final Set<String> heldCustom = new HashSet<>();

    Entry(String id, Object object, Kind kind, Object[] creation) {
      this.id = id;
      this.object = object;
      this.kind = kind;
      this.creation = creation;
      this.groups = new Object[kind.groups.size()][];
      this.pending = new long[groups.length];
      this.held = new boolean[groups.length];
      readGroups();
    }

    /** Reads the known copy again from the object, but its held pairs and custom properties. */
    void readGroups() {
      for (int g = 0; g < groups.length; g++) {
        if (!held[g]) {
          groups[g] = kind.groups.get(g).read(object);
        }
      }
      SortedMap<String, Object> current = PropertyTable.readCustom(object);
      for (String key : heldCustom) {
        if (custom.containsKey(key)) {
          current.put(key, custom.get(key));
        } else {
          current.remove(key);
        }
      }
      custom = current;
    }

    boolean holds() {
      for (boolean pair : held) {
        if (pair) {
          return true;
        }
      }
      return !heldCustom.isEmpty();
    }

    boolean holds(Op op) {
      return op instanceof Update ? held[((Update) op).group] : heldCustom.contains(((CustomProperty) op).key);
    }

    void hold(Op op) {
      if (op instanceof Update) {
        held[((Update) op).group] = true;
      } else {
        heldCustom.add(((CustomProperty) op).key);
      }
    }

    /** Puts the value of {@code op} in the known copy. */
    void take(Op op) {
      if (op instanceof Update) {
        groups[((Update) op).group] = ((Update) op).values;
      } else if (((CustomProperty) op).value == null) {
        custom.remove(((CustomProperty) op).key);
      } else {
        custom.put(((CustomProperty) op).key, ((CustomProperty) op).value);
      }
    }

    /** Writes the known value of a held pair or custom property back to the object, and releases it. */
    void restore(Op op, Home home, UserPreferences preferences) {
      if (op instanceof Update) {
        int g = ((Update) op).group;
        Group group = kind.groups.get(g);
        try {
          group.write(object, group.resolve(home, preferences, groups[g]));
        } catch (UnknownReference e) {
          // The known level was deleted meanwhile, and the object with it.
        }
        held[g] = false;
      } else {
        String key = ((CustomProperty) op).key;
        PropertyTable.writeCustom(object, key, custom.get(key));
        heldCustom.remove(key);
      }
    }

    /** What differs from the known copy. */
    List<Op> diff() {
      List<Op> ops = new ArrayList<>();
      for (int g = 0; g < groups.length; g++) {
        Object[] values = kind.groups.get(g).read(object);
        if (!Arrays.deepEquals(values, groups[g])) {
          ops.add(new Update(kind, id, g, values));
        }
      }
      SortedMap<String, Object> current = PropertyTable.readCustom(object);
      Set<String> keys = new TreeSet<>(custom.keySet());
      keys.addAll(current.keySet());
      for (String key : keys) {
        if (!Objects.deepEquals(current.get(key), custom.get(key))) {
          ops.add(new CustomProperty(id, key, current.get(key)));
        }
      }
      return ops;
    }

    /** Its creation at {@code index}, then its custom properties. */
    List<Op> state(int index) {
      List<Op> ops = new ArrayList<>();
      ops.add(new Creation(kind, id, index, creation, groups.clone()));
      ops.addAll(customOps());
      return ops;
    }

    List<Op> customOps() {
      List<Op> ops = new ArrayList<>();
      for (Map.Entry<String, Object> property : custom.entrySet()) {
        ops.add(new CustomProperty(id, property.getKey(), property.getValue()));
      }
      return ops;
    }
  }
}
