package sh3drealtime.sync;

import static sh3drealtime.sync.PropertyTable.CONTAINER;

import com.eteks.sweethome3d.model.CollectionEvent;
import com.eteks.sweethome3d.model.CollectionListener;
import com.eteks.sweethome3d.model.Home;
import com.eteks.sweethome3d.model.HomeFurnitureGroup;
import com.eteks.sweethome3d.model.HomeObject;
import com.eteks.sweethome3d.model.HomePieceOfFurniture;
import com.eteks.sweethome3d.model.Level;
import com.eteks.sweethome3d.model.Selectable;
import com.eteks.sweethome3d.model.UserPreferences;
import com.eteks.sweethome3d.model.Wall;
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
import java.util.WeakHashMap;
import java.util.function.BiConsumer;
import java.util.function.Predicate;
import sh3drealtime.content.SharedContent;
import sh3drealtime.sync.Op.Creation;
import sh3drealtime.sync.Op.CustomProperty;
import sh3drealtime.sync.Op.Deletion;
import sh3drealtime.sync.Op.Update;
import sh3drealtime.sync.PropertyTable.Group;
import sh3drealtime.sync.PropertyTable.Kind;
import sh3drealtime.sync.PropertyTable.Property;
import sh3drealtime.sync.PropertyTable.Type;
import sh3drealtime.sync.PropertyTable.UnknownReference;

/**
 * A home as the session sees it: the known copy of every synchronized object and (object, group) pair, the
 * detection of local changes by comparison with it (ADR 0005), and the application of remote operations and
 * refusals. Confined to the executor standing in for the EDT. The objects of fixed kinds (home, environment,
 * compass) are compared at every collection rather than on events. The container of each piece of furniture and the
 * children of each group are read from a table of the home's furniture, built again after its structure changes.
 *
 * <p>A local change that may not go yet, as it uses a content still checked, is held: left out of the known copy
 * and of each collection until one takes it, or it is withdrawn. Remote values of a held pair go to the known copy
 * only: the held value, sent later, is ordered after them, and a withdrawn one gives way to them.
 *
 * <p>Each pair, custom property and object existence has a last writer: this participant, or another one, by its
 * participant id or {@link UndoOutcome#UNKNOWN_AUTHOR}. Undo and redo keep their changes only where this participant
 * wrote last (ADR 0006).
 */
public final class SyncedHome {
  private static final OutputStream NULL_OUTPUT = new OutputStream() {
    @Override
    public void write(int b) {}

    @Override
    public void write(byte[] b, int off, int len) {}
  };

  /** The index of {@link PropertyTable#CONTAINER} in the groups of furniture. */
  private static final int CONTAINER_GROUP = 0;
  /** The last writer when it is this participant. */
  private static final int MINE = -1;
  private static final int UNKNOWN = UndoOutcome.UNKNOWN_AUTHOR;

  /**
   * The modal windows of the participant's window (ADR 0008): sensed at each collection and before applying remote
   * values, and told what others did under them. Called on the executor standing in for the EDT.
   */
  public interface ModalWindows {
    boolean modalWindowShown();

    /**
     * Participant {@code author}, or {@link UndoOutcome#UNKNOWN_AUTHOR}, changed {@code object}, selected, while a
     * modal window was shown; once per window.
     */
    void editedUnderModalWindow(Object object, int author);

    /**
     * Participant {@code author}, or {@link UndoOutcome#UNKNOWN_AUTHOR}, deleted {@code object}, selected while a
     * modal window was shown; told once it closed.
     */
    void deletedUnderModalWindow(Object object, int author);
  }

  /** What a refusal of the host tells about this participant's changes it did not apply. */
  public interface Conflicts {
    /**
     * A change of this participant to {@code object} lost to participant {@code author}, who deleted it, or its level
     * or group; once per object deleted here.
     */
    void conflictLost(Object object, int author);

    /** A creation of this participant was refused: its id is {@code object}'s, created by another first. */
    void duplicateRefused(Object object);
  }

  private final Home home;
  private final UserPreferences preferences;
  private final ModalWindows windows;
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
  /** The home's furniture by id, children before their group; null once a piece was added or removed. */
  private Map<String, Placement> placements;
  /** Whether the known containers and children may be out of date. */
  private boolean structureChanged = true;
  /** Built pieces whose group comes later in the operations being applied, by id. */
  private final Map<String, Built> waiting = new HashMap<>();
  /** Ids of the pieces moved here whose new container was not collected yet. */
  private final Set<String> moved = new LinkedHashSet<>();
  private boolean applying;
  /** The writer of what is being applied. */
  private int author = MINE;
  /** The level the user looks at, restored after each application. */
  private Level selectedLevel;
  /** Sensed when an application starts, and the selection then. */
  private boolean windowShown;
  private List<Selectable> selection = Collections.emptyList();
  /**
   * Under a modal window and until the first collection after it: per entry and group, the known value before the
   * first remote value applied, null for a group none touched.
   */
  private final Map<Entry, Object[][]> opening = new HashMap<>();
  /** The selected level was deleted under a modal window, whose writes to levels are then stale. */
  private boolean selectedLevelDeleted;
  /** Selected objects deleted under a modal window, with who deleted them, told once it closed. */
  private final Map<Object, Integer> deletedUnderWindow = new LinkedHashMap<>();
  /** Who deleted each object no longer tracked. Weak: once SH3D's undo stack drops one, nothing can add it back. */
  private final Map<HomeObject, Integer> deletedBy = new WeakHashMap<>();
  /** Objects deleted by others already told lost to a conflict. */
  private final Set<HomeObject> lostTold = Collections.newSetFromMap(new WeakHashMap<>());
  /** Objects others deleted that were written to since the last collection, as by an undo. */
  private final Set<HomeObject> touchedDetached = new LinkedHashSet<>();
  private final PropertyChangeListener listener =
      event -> (applying ? touchedWhileApplying : touched).add(((HomeObject) event.getSource()).getId());
  private final PropertyChangeListener detachedListener =
      event -> touchedDetached.add((HomeObject) event.getSource());
  private final CollectionListener<HomeObject> collectionListener = this::collectionChanged;

  public SyncedHome(Home home, UserPreferences preferences, ModalWindows windows) {
    this.home = home;
    this.preferences = preferences;
    this.windows = windows;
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
        for (Object object : collection.isFurniture() ? furniture() : collection.objects(home)) {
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
    boolean windowClosed = !windows.modalWindowShown();
    touchedDetached.clear();
    List<Op> ops = new ArrayList<>();
    for (String id : removed) {
      Entry entry = entries.get(id);
      if (added.containsKey(id) || entry == null) {
        continue;
      }
      // A piece removed but still in the home went into another group, or left one.
      if (entry.kind.isFurniture() && placement(entry.object) != null) {
        moved.add(id);
      } else {
        untrack(entry);
        deletedBy.put((HomeObject) entry.object, MINE);
        ops.add(new Deletion(id));
      }
    }
    Map<String, HomeObject> creations = new LinkedHashMap<>();
    for (HomeObject object : heldCreations.values()) {
      if (inHome(object)) {
        creations.put(object.getId(), object);
      }
    }
    heldCreations.clear();
    for (HomeObject object : added.values()) {
      add(object, creations);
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
      Creation creation = (Creation) state.getValue().get(0);
      Entry entry = track(creation.id, creations.get(creation.id), creation.kind, creation.creation);
      if (creation.kind.isFurniture()) {
        entry.groups[CONTAINER_GROUP] = creation.groups[CONTAINER_GROUP];
      }
      ops.addAll(state.getValue());
    }
    refreshStructure();
    moved.retainAll(entries.keySet());
    Set<String> compared = new LinkedHashSet<>(touched);
    compared.addAll(heldEntries);
    compared.addAll(moved);
    for (String id : withGroups(compared)) {
      Entry entry = entries.get(id);
      if (entry != null && !entry.kind.fixed) {
        compare(entry, ops, ready);
        Op move = new Update(entry.kind, id, CONTAINER_GROUP, entry.groups[CONTAINER_GROUP]);
        if (moved.contains(id) && ready.test(move) && !namesHeld(move)) {
          ops.add(move);
          entry.writers[CONTAINER_GROUP] = MINE;
          moved.remove(id);
        }
      }
    }
    touched.clear();
    for (Entry entry : fixedEntries) {
      compare(entry, ops, ready);
    }
    if (windowClosed) {
      opening.clear();
      selectedLevelDeleted = false;
      deletedUnderWindow.forEach(windows::deletedUnderModalWindow);
      deletedUnderWindow.clear();
    }
    return ops;
  }

  /**
   * Adds to {@code ops} what differs from the known copy and may go, taken in the known copy; holds the rest. A pair
   * a modal window wrote back to its opening value gets its known value back, unsent, with what SH3D reset meanwhile.
   */
  private void compare(Entry entry, List<Op> ops, Predicate<Op> ready) {
    Arrays.fill(entry.held, false);
    entry.heldCustom.clear();
    heldEntries.remove(entry.id);
    List<Op> changes = new ArrayList<>();
    boolean stale = false;
    for (Op op : entry.diff()) {
      if (isStale(entry, op)) {
        entry.restore(op, home, preferences);
        stale = true;
      } else {
        changes.add(op);
      }
    }
    for (Op op : changes) {
      if (stale && op instanceof Update && entry.kind.groups.get(((Update) op).group).resetByOthers) {
        entry.restore(op, home, preferences);
      } else if (ready.test(op) && !namesHeld(op)) {
        ops.add(op);
        entry.keepBase(op);
        entry.take(op);
        entry.mark(op, MINE);
      } else {
        entry.hold(op);
        heldEntries.add(entry.id);
      }
    }
  }

  /** True if a modal window wrote this local change back to the value it read when opening (ADR 0008). */
  private boolean isStale(Entry entry, Op op) {
    if (!(op instanceof Update)) {
      return false;
    }
    if (selectedLevelDeleted && entry.kind == Kind.LEVEL) {
      return true;
    }
    Object[][] known = opening.get(entry);
    int group = ((Update) op).group;
    return known != null && known[group] != null && Arrays.deepEquals(known[group], ((Update) op).values);
  }

  /** Under a modal window, keeps the known value of a pair a remote value is about to replace, the first time. */
  private void remember(Entry entry, int group) {
    if (!windowShown) {
      return;
    }
    Object[][] known = opening.get(entry);
    if (known == null) {
      known = new Object[entry.groups.length][];
      opening.put(entry, known);
      if (isSelected(entry.object)) {
        windows.editedUnderModalWindow(entry.object, author);
      }
    }
    if (known[group] == null) {
      known[group] = entry.groups[group];
    }
  }

  private boolean isSelected(Object object) {
    return object == selectedLevel || selection.contains(object);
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
    Entry entry = new Entry(object.getId(), object, kind, kind.readCreation(object), MINE);
    if (!kind.isFurniture()) {
      return entry.state(kind.collection.objects(home).indexOf(object));
    }
    Placement placement = placement(object);
    entry.groups[CONTAINER_GROUP] = container(placement);
    return entry.state(placement.index);
  }

  /**
   * Takes back the held changes {@code refused} matches, outside any undoable edit: a held creation is deleted, a
   * held pair or custom property gets its known value back. {@code taken} receives each, with its object. Local
   * changes must be collected first.
   */
  public void withdraw(Predicate<Op> refused, BiConsumer<Object, Op> taken) {
    checkCollected();
    startApplying(MINE);
    try {
      for (HomeObject object : new ArrayList<>(heldCreations.values())) {
        // One deleted with a level withdrawn before it is gone already.
        if (heldCreations.get(object.getId()) == object && inHome(object)) {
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

  /** After a full state: every write so far counts as another's, so undoing what was done before changes nothing. */
  public void disown() {
    for (Entry entry : entries.values()) {
      entry.disown();
    }
    deletedBy.replaceAll((object, writer) -> writer == MINE ? UNKNOWN : writer);
  }

  /**
   * Filters what an undo or redo just did (ADR 0006): a change of a pair, a custom property or an existence stays
   * only where this participant wrote last; elsewhere the known value comes back, unsent. A level or furniture group
   * holding what another wrote counts as written by another, and comes back with what it held. Then references to
   * what is gone are cleaned as the host does: a joint to an absent wall becomes null, an object on an absent level
   * goes. What stays is collected next as a local change. Local changes must be collected just before the undo.
   */
  public UndoOutcome undone() {
    Map<Object, Integer> others = new LinkedHashMap<>();
    for (HomeObject object : touchedDetached) {
      if (!isInHome(object)) {
        others.put(object, deletedBy.getOrDefault(object, UNKNOWN));
      }
    }
    touchedDetached.clear();
    restoreRemoved(others);
    restoreContainers(others);
    for (HomeObject object : new ArrayList<>(added.values())) {
      Entry known = entries.get(object.getId());
      Integer deleter = deletedBy.get(object);
      if ((known == null || known.object != object) && isInHome(object) && (deleter == null || deleter != MINE)) {
        others.put(object, deleter == null ? UNKNOWN : deleter);
        remove(object, Kind.of(object), false);
      }
    }
    boolean kept = false;
    List<Entry> compared = new ArrayList<>(fixedEntries);
    for (String id : withGroups(touched)) {
      Entry entry = entries.get(id);
      if (entry != null && !entry.kind.fixed && !removed.contains(id) && inHome((HomeObject) entry.object)) {
        compared.add(entry);
      }
    }
    for (Entry entry : compared) {
      for (Op op : entry.diff()) {
        if (entry.holds(op) || entry.writer(op) == MINE) {
          kept = true;
        } else {
          writeKnown(entry, op);
          others.put(entry.object, entry.writer(op));
        }
      }
    }
    List<HomeObject> cleaned = new ArrayList<>(added.values());
    for (Entry entry : compared) {
      if (!entry.kind.fixed) {
        cleaned.add((HomeObject) entry.object);
      }
    }
    cleanReferences(cleaned, others);
    kept |= !added.isEmpty() || !removed.isEmpty();
    UndoOutcome.Effect effect = !kept ? UndoOutcome.Effect.NONE
        : others.isEmpty() ? UndoOutcome.Effect.COMPLETE : UndoOutcome.Effect.PARTIAL;
    return new UndoOutcome(effect, others);
  }

  /**
   * Puts back, silently and as known, each object an undo removed whose existence another wrote last, each level or
   * furniture group holding what another wrote, and what such a container held.
   */
  private void restoreRemoved(Map<Object, Integer> others) {
    List<Entry> gone = new ArrayList<>();
    for (Entry entry : entries.values()) {
      // Pieces gone with their group have no event of their own.
      if (removed.contains(entry.id) ? !isInHome((HomeObject) entry.object)
          : entry.kind.isFurniture() && placement(entry.object) == null) {
        gone.add(entry);
      }
    }
    Set<String> restored = new LinkedHashSet<>();
    for (boolean more = true; more; ) {
      more = false;
      for (Entry entry : gone) {
        if (!restored.contains(entry.id) && (entry.existence != MINE || holdsOthers(entry)
            || !Collections.disjoint(containers(entry), restored))) {
          restored.add(entry.id);
          more = true;
        }
      }
    }
    List<Entry> back = new ArrayList<>();
    for (String id : restored) {
      back.add(entries.get(id));
    }
    // Levels first, then other objects, then furniture outside groups put back with theirs.
    back.sort(Comparator.comparingInt(entry -> entry.kind == Kind.LEVEL ? 0 : entry.kind.isFurniture() ? 2 : 1));
    for (Entry entry : back) {
      HomeObject object = (HomeObject) entry.object;
      if (!entry.kind.isFurniture()) {
        addSilently(object, entry.kind);
      } else if (!restored.contains(entry.groups[CONTAINER_GROUP][0])) {
        if (object instanceof HomeFurnitureGroup) {
          // Its pieces the undo took out, as by ungrouping.
          for (HomePieceOfFurniture child : ((HomeFurnitureGroup) object).getAllFurniture()) {
            if (placement(child) != null) {
              added.remove(child.getId());
              detach(child);
            }
          }
        }
        String parentId = (String) entry.groups[CONTAINER_GROUP][0];
        HomeFurnitureGroup parent = group(parentId);
        if (parentId == null || parent != null) {
          boolean wasApplying = applying;
          applying = true;
          try {
            place((HomePieceOfFurniture) object, parent, (Integer) entry.groups[CONTAINER_GROUP][1]);
          } finally {
            applying = wasApplying;
          }
        }
      }
    }
    // A group before its pieces, whose values SH3D propagates.
    back.sort(Comparator.comparingInt(this::depth));
    for (Entry entry : back) {
      if (isInHome((HomeObject) entry.object)) {
        removed.remove(entry.id);
        if (entry.existence != MINE) {
          others.put(entry.object, entry.existence);
        } else if (holdsOthers(entry)) {
          others.put(entry.object, firstOtherWriter(entry));
        }
        for (Op op : entry.diff()) {
          writeKnown(entry, op);
        }
      }
    }
  }

  /**
   * Puts back silently in its known group, or at the top of the home, each piece the undo moved whose container
   * another wrote last. SH3D adds back a piece another moved into a group without taking it out of that group.
   */
  private void restoreContainers(Map<Object, Integer> others) {
    for (HomeObject object : new ArrayList<>(added.values())) {
      Entry entry = entries.get(object.getId());
      if (entry == null || entry.object != object || !entry.kind.isFurniture()
          || entry.writers[CONTAINER_GROUP] == MINE) {
        continue;
      }
      HomePieceOfFurniture piece = (HomePieceOfFurniture) object;
      String parentId = (String) entry.groups[CONTAINER_GROUP][0];
      HomeFurnitureGroup parent = group(parentId);
      if (parentId != null && parent == null) {
        continue;
      }
      boolean wasApplying = applying;
      applying = true;
      try {
        while (parent != null && home.getFurniture().contains(piece)) {
          home.deletePieceOfFurniture(piece);
        }
        if (!(parent == null ? home.getFurniture() : parent.getFurniture()).contains(piece)) {
          detach(piece);
          place(piece, parent, (Integer) entry.groups[CONTAINER_GROUP][1]);
        }
      } finally {
        applying = wasApplying;
      }
      added.remove(entry.id);
      others.put(object, entry.writers[CONTAINER_GROUP]);
    }
  }

  /** True if this level or furniture group holds an object another wrote last, at any depth. */
  private boolean holdsOthers(Entry container) {
    if (container.kind != Kind.LEVEL && container.kind != Kind.FURNITURE_GROUP) {
      return false;
    }
    for (Entry entry : entries.values()) {
      if (containers(entry).contains(container.id) && (entry.byOthers() || holdsOthers(entry))) {
        return true;
      }
    }
    return false;
  }

  /** The author of the first thing another wrote in what this container holds. */
  private int firstOtherWriter(Entry container) {
    for (Entry entry : entries.values()) {
      if (containers(entry).contains(container.id)) {
        if (entry.existence != MINE) {
          return entry.existence;
        }
        for (int writer : entry.writers) {
          if (writer != MINE) {
            return writer;
          }
        }
        for (int writer : entry.customWriters.values()) {
          if (writer != MINE) {
            return writer;
          }
        }
        if (holdsOthers(entry)) {
          return firstOtherWriter(entry);
        }
      }
    }
    return UNKNOWN;
  }

  /** The ids of the levels and furniture group the known copy puts this object in. */
  private static Set<String> containers(Entry entry) {
    Set<String> ids = new HashSet<>();
    for (int g = 0; g < entry.groups.length; g++) {
      Group group = entry.kind.groups.get(g);
      if (group == CONTAINER) {
        addContainer(ids, entry.groups[g]);
      } else {
        addLevels(ids, group, entry.groups[g]);
      }
    }
    return ids;
  }

  /**
   * Removes each of {@code objects} still in the home that is on a level not in the home, and sets to null each
   * joint to a wall not in the home.
   */
  private void cleanReferences(List<HomeObject> objects, Map<Object, Integer> others) {
    for (HomeObject object : objects) {
      Kind kind = Kind.of(object);
      if (!inHome(object)) {
        continue;
      }
      check:
      for (Group group : kind.groups) {
        for (Property property : group.properties) {
          if (property.type == Type.LEVEL) {
            Level level = (Level) property.getter.apply(object);
            if (level != null && !home.getLevels().contains(level)) {
              others.put(object, deletedBy.getOrDefault(level, UNKNOWN));
              remove(object, kind, false);
              break check;
            }
          } else if (property.type == Type.WALL) {
            Wall wall = (Wall) property.getter.apply(object);
            if (wall != null && !home.getWalls().contains(wall)) {
              others.put(object, deletedBy.getOrDefault(wall, UNKNOWN));
              property.setter.accept(object, null);
            }
          }
        }
      }
    }
  }

  /** Writes back the known value of a pair or custom property. */
  private void writeKnown(Entry entry, Op op) {
    if (op instanceof CustomProperty) {
      String key = ((CustomProperty) op).key;
      PropertyTable.writeCustom(entry.object, key, entry.custom.get(key));
      return;
    }
    Group group = entry.kind.groups.get(((Update) op).group);
    try {
      group.write(entry.object, group.resolve(home, preferences, entry.groups[((Update) op).group]));
    } catch (UnknownReference e) {
      // Its level is gone: the object is cleaned away.
    }
  }

  private void addSilently(HomeObject object, Kind kind) {
    boolean wasApplying = applying;
    applying = true;
    try {
      kind.add(home, object, kind.objects(home).size());
    } finally {
      applying = wasApplying;
    }
  }

  /** True if the object is in the home, a piece of furniture at any depth. */
  private boolean isInHome(HomeObject object) {
    Kind kind = Kind.of(object);
    return kind.isFurniture() ? placement(object) != null : kind.collection.objects(home).contains(object);
  }

  /**
   * Puts an object added locally in {@code creations}, after the new pieces of a group, whose creations come first; a
   * piece already tracked was moved.
   */
  private void add(HomeObject object, Map<String, HomeObject> creations) {
    String id = object.getId();
    Kind kind = Kind.of(object);
    Entry known = entries.get(id);
    if (kind.isFurniture()) {
      if (placement(object) == null) {
        return; // Gone again, with its group.
      } else if (known != null && known.object == object) {
        moved.add(id);
        return;
      } else if (known == null && object instanceof HomeFurnitureGroup) {
        for (HomePieceOfFurniture child : ((HomeFurnitureGroup) object).getFurniture()) {
          add(child, creations);
        }
      }
    }
    if (known != null && removed.contains(id) && known.kind == kind) {
      // Deleted then added back within one batch, as by undo: compared like any touched object.
      ((HomeObject) known.object).removePropertyChangeListener(listener);
      known.object = object;
      object.addPropertyChangeListener(listener);
      touched.add(id);
      if (kind.isFurniture()) {
        moved.add(id);
      }
    } else {
      if (known != null) {
        // A second object with a known id replaces the known one here; the host refuses it if the id is in use there.
        untrack(known);
        removeSilently((HomeObject) known.object, known.kind);
      }
      creations.put(id, object);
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
        for (Object object : kind.objects(home)) {
          objects.add(object);
          if (object instanceof HomeFurnitureGroup) {
            objects.addAll(((HomeFurnitureGroup) object).getAllFurniture());
          }
        }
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
        Group group = kind.groups.get(g);
        groups[g] = group == CONTAINER ? new Object[group.properties.length] : group.read(object);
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
          entry.confirm(op);
        }
      } else if (op instanceof CustomProperty) {
        Entry entry = entries.get(op.id);
        if (entry != null && entry.pendingCustom.remove(((CustomProperty) op).key, opId)) {
          entry.confirm(op);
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
   * <p>A run applies outside any undoable edit: creations, then moves of furniture between groups, then groups, then
   * deletions, levels before other objects and furniture groups before their children. A furniture group is created
   * with its children: those created before it in the run, and existing ones taken from their container. The groups
   * of an object are written in table order, whichever batch they come from, and a group SH3D resets silently is
   * written again last. What pending local writes contradict is skipped; a deletion always applies unless a local
   * creation of the object is pending; a group left empty is deleted. The authoritative state of each operation that
   * cannot apply goes to its batch's refusals: the whole object for an id already in use, of another kind, or a group
   * naming an unknown level or container; its absence for an unknown id or a creation naming an unknown level or
   * container. Local changes must be collected first.
   *
   * @param authors the participant id of each batch's sender, or {@link UndoOutcome#UNKNOWN_AUTHOR}
   * @param refusals receives one list per batch
   * @return per batch, the operations applied or without effect, refusals and values overwritten by a later batch
   *     excluded
   */
  public List<List<Op>> apply(List<List<Op>> batches, List<Integer> authors, List<List<Op>> refusals) {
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
          applyRun(ordered.subList(start, b), authors.subList(start, b), applied.subList(start, b),
              refusals.subList(start, b));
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
    applyRun(ordered.subList(start, end), authors.subList(start, end), applied.subList(start, end),
        refusals.subList(start, end));
    return applied;
  }

  private void applyRun(List<List<Op>> batches, List<Integer> authors, List<List<Op>> applied,
      List<List<Op>> refusals) {
    startApplying(UNKNOWN);
    try {
      Set<String> creating = new HashSet<>();
      for (List<Op> batch : batches) {
        for (Op op : batch) {
          if (op instanceof Creation) {
            creating.add(op.id);
          }
        }
      }
      List<Creation> created = new ArrayList<>();
      Map<String, Integer> batchOfCreation = new HashMap<>();
      for (int b = 0; b < batches.size(); b++) {
        author = authors.get(b);
        for (Op op : batches.get(b)) {
          if (op instanceof Creation) {
            Entry entry = entries.get(op.id);
            if (entry != null) {
              refusals.get(b).addAll(state(entry));
            } else if (!pendingExistence.containsKey(op.id)) {
              try {
                create((Creation) op, creating, child -> child.pending[CONTAINER_GROUP] != 0);
                applied.get(b).add(op);
                created.add((Creation) op);
                batchOfCreation.put(op.id, b);
              } catch (UnknownReference e) {
                refusals.get(b).add(new Deletion(op.id));
              }
            }
          }
        }
      }
      for (Built orphan : dropWaiting()) {
        int b = batchOfCreation.get(orphan.creation.id);
        applied.get(b).remove(orphan.creation);
        refusals.get(b).add(new Deletion(orphan.creation.id));
      }
      // A joint to a wall created later in the run resolved to null: written again now that the run's walls exist.
      for (Creation creation : created) {
        author = authors.get(batchOfCreation.get(creation.id));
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
      List<Op> moves = new ArrayList<>();
      Map<String, List<Op>> writes = new LinkedHashMap<>();
      Map<Op, Integer> batchOf = new IdentityHashMap<>();
      for (int b = 0; b < batches.size(); b++) {
        for (Op op : batches.get(b)) {
          if (lastWrites.get(pair(op)) == op) {
            if (isMove(op)) {
              moves.add(op);
            } else {
              writes.computeIfAbsent(op.id, id -> new ArrayList<>()).add(op);
            }
            batchOf.put(op, b);
          }
        }
      }
      // Each at its final index, the lowest first, among the pieces that keep their order.
      moves.sort(Comparator.comparingInt(op -> (Integer) ((Update) op).values[1]));
      for (Op op : moves) {
        Entry entry = entries.get(op.id);
        author = authors.get(batchOf.get(op));
        if (entry == null || write(entry, op, 0)) {
          applied.get(batchOf.get(op)).add(op);
        } else {
          refusals.get(batchOf.get(op)).addAll(state(entry));
        }
      }
      List<List<Op>> objects = new ArrayList<>(writes.values());
      objects.sort(Comparator.comparingInt(ops -> groupDepth(ops.get(0).id)));
      for (List<Op> ops : objects) {
        ops.sort(Comparator.comparingInt(op -> op instanceof Update ? ((Update) op).group : Integer.MAX_VALUE));
        Entry entry = entries.get(ops.get(0).id);
        Set<Integer> written = new HashSet<>();
        for (Op op : ops) {
          int b = batchOf.get(op);
          author = authors.get(b);
          if (entry == null) {
            // Deleted by this run as a group left empty, like everywhere it applies.
            applied.get(b).add(op);
            continue;
          }
          if (op instanceof Update && entry.pending[((Update) op).group] == 0) {
            written.add(((Update) op).group);
          }
          if (write(entry, op, 0)) {
            applied.get(b).add(op);
          } else {
            refusals.get(b).addAll(state(entry));
          }
        }
        for (int g = 0; entry != null && !written.isEmpty() && g < entry.groups.length; g++) {
          if (entry.kind.groups.get(g).resetByOthers && !written.contains(g)) {
            write(entry, new Update(entry.kind, entry.id, g, entry.groups[g]), Long.MAX_VALUE);
          }
        }
      }
      for (int b = 0; b < batches.size(); b++) {
        author = authors.get(b);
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

  /** A furniture group's depth in the home, so that it is written before its children; others come after. */
  private int groupDepth(String id) {
    Entry entry = entries.get(id);
    Placement placement = entry == null || entry.kind != Kind.FURNITURE_GROUP ? null : placement(entry.object);
    return placement == null ? Integer.MAX_VALUE : placement.depth;
  }

  /**
   * Aligns on the authoritative state the host sent back for operations of {@code opId} it did not apply, except
   * where a later local write is pending: the host orders it after this state. Tells {@code conflicts} what lost.
   */
  public void align(List<Op> refusals, long opId, Conflicts conflicts) {
    checkCollected();
    Map<String, HomeObject> lost = new LinkedHashMap<>();
    List<String> duplicates = new ArrayList<>();
    startApplying(UNKNOWN);
    try {
      Set<String> creating = creations(refusals);
      Predicate<Entry> stays = child -> child.pending[CONTAINER_GROUP] > opId;
      for (Op op : refusals) {
        Long existence = pendingExistence.get(op.id);
        if (existence != null && existence > opId) {
          continue;
        }
        Entry entry = entries.get(op.id);
        if (entry == null && !(op instanceof CustomProperty)) {
          HomeObject deleted = deletedByOther(op.id);
          if (deleted != null && lostTold.add(deleted)) {
            lost.put(op.id, deleted);
          }
        } else if (op instanceof Creation && existence != null) {
          duplicates.add(op.id);
        }
        if (op instanceof Deletion) {
          delete(op.id);
        } else if (op instanceof Creation) {
          try {
            if (entry != null) {
              replace(entry, (Creation) op, opId, creating, stays);
            } else {
              create((Creation) op, creating, stays);
            }
          } catch (UnknownReference e) {
            // Unknown here too: a later batch deletes the object, or brings its level or its group.
          }
        } else if (entry != null && (!(op instanceof Update) || entry.kind == ((Update) op).kind)) {
          write(entry, op, opId);
        }
      }
      dropWaiting();
    } finally {
      finishApplying();
    }
    for (Map.Entry<String, HomeObject> object : lost.entrySet()) {
      Entry back = entries.get(object.getKey());
      conflicts.conflictLost(back == null ? object.getValue() : back.object, deletedBy.get(object.getValue()));
    }
    for (String id : duplicates) {
      Entry kept = entries.get(id);
      if (kept != null) {
        conflicts.duplicateRefused(kept.object);
      }
    }
  }

  /** The object with this id another participant deleted here, or null. */
  private HomeObject deletedByOther(String id) {
    for (Map.Entry<HomeObject, Integer> deleted : deletedBy.entrySet()) {
      if (deleted.getValue() >= 0 && deleted.getKey().getId().equals(id)) {
        return deleted.getKey();
      }
    }
    return null;
  }

  /**
   * Merges the full state received on reconnecting with what was done here since the host last acknowledged it
   * (ADR 0009), and returns what to send again: a pair or custom property written here whose value differs both from
   * the state and from the value the host last confirmed, a creation the state lacks, a deletion of an object the
   * state has. Everything else takes the state,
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
    Set<String> creating = creations(state);
    Predicate<Entry> stays = child -> written.contains(Arrays.asList(child.id, CONTAINER_GROUP));
    startApplying(UNKNOWN);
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
                create(authoritative, creating, stays);
              } catch (UnknownReference e) {
                // The state creates levels before what they hold, and children before their group.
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
      dropWaiting();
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
      List<Entry> remaining = new ArrayList<>(entries.values());
      // Children before their group.
      remaining.sort(Comparator.comparingInt(entry -> -depth(entry)));
      for (Entry entry : remaining) {
        if (entries.get(entry.id) != entry || custom.containsKey(entry.id)) {
          continue;
        }
        if (created.contains(entry.id)) {
          creations.addAll(entry.state(index(entry)));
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
    for (Op op : writes) {
      Entry entry = entries.get(op.id);
      // At its index once the state is applied, which may have placed others before it.
      resent.add(isMove(op) && entry != null
          ? new Update(entry.kind, op.id, CONTAINER_GROUP, entry.groups[CONTAINER_GROUP]) : op);
    }
    return resent;
  }

  /**
   * Keeps the local value of a pair written here that differs from the state's and from the one the host last
   * confirmed, else writes the state's.
   */
  private void merge(Entry entry, Op authoritative, Set<List<Object>> written, List<Op> writes) {
    Op local;
    if (authoritative instanceof Update) {
      Update update = (Update) authoritative;
      if (Arrays.deepEquals(entry.groups[update.group], update.values)) {
        entry.confirm(authoritative);
        return;
      }
      local = new Update(entry.kind, entry.id, update.group, entry.groups[update.group]);
    } else {
      CustomProperty property = (CustomProperty) authoritative;
      if (Objects.deepEquals(entry.custom.get(property.key), property.value)) {
        entry.confirm(authoritative);
        return;
      }
      local = new CustomProperty(entry.id, property.key, entry.custom.get(property.key));
    }
    if (written.contains(pair(authoritative)) && !entry.isBase(local)) {
      writes.add(local);
      // What the host holds until it receives the value sent again.
      entry.setBase(authoritative);
    } else {
      write(entry, authoritative, 0);
    }
  }

  /**
   * From the known copy: every group of the fixed objects, then one creation per object, kind by kind in home order,
   * children before their furniture group, each followed by its custom properties.
   */
  public List<Op> fullState() {
    List<Op> ops = new ArrayList<>();
    for (Entry entry : fixedEntries) {
      for (int g = 0; g < entry.groups.length; g++) {
        ops.add(new Update(entry.kind, entry.id, g, entry.groups[g]));
      }
      ops.addAll(entry.customOps());
    }
    refreshStructure();
    for (Kind kind : Kind.values()) {
      if (!kind.fixed && kind.collection == kind) {
        List<?> objects = kind.isFurniture() ? furniture() : kind.objects(home);
        for (int i = 0; i < objects.size(); i++) {
          Entry entry = entries.get(((HomeObject) objects.get(i)).getId());
          ops.addAll(entry.state(kind.isFurniture() ? index(entry) : i));
        }
      }
    }
    return ops;
  }

  /**
   * A hash of the synchronized state, object by object in id order, ignoring collection order, and of the home's wall
   * height, fixed at its creation.
   */
  public String fingerprint() {
    refreshStructure();
    try {
      MessageDigest digest = MessageDigest.getInstance("SHA-1");
      DataOutputStream out = new DataOutputStream(new DigestOutputStream(NULL_OUTPUT, digest));
      out.writeFloat(home.getWallHeight());
      for (Entry entry : new TreeMap<>(entries).values()) {
        for (Op op : entry.state(0)) {
          if (op instanceof Creation && entry.kind.isFurniture()) {
            Creation creation = (Creation) op;
            Object[][] groups = creation.groups.clone();
            groups[CONTAINER_GROUP] = new Object[] {groups[CONTAINER_GROUP][0], 0};
            op = new Creation(creation.kind, creation.id, 0,
                creation.kind == Kind.FURNITURE_GROUP ? new Object[] {null} : creation.creation, groups);
          }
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
    if (object instanceof HomePieceOfFurniture) {
      placements = null;
      structureChanged = true;
    }
    if (applying) {
      // A deletion SH3D cascades from an applied one, as deleting a level deletes the objects at that level. Furniture
      // also moves between groups: what is gone is found once applied.
      Entry entry = entries.get(id);
      if (event.getType() == CollectionEvent.Type.DELETE) {
        if (entry != null && entry.object == object && !entry.kind.isFurniture()) {
          untrack(entry);
          deleted(object);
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

  private void startApplying(int author) {
    applying = true;
    this.author = author;
    selectedLevel = home.getSelectedLevel();
    windowShown = windows.modalWindowShown();
    selection = windowShown ? new ArrayList<>(home.getSelectedItems()) : Collections.<Selectable>emptyList();
  }

  /**
   * Restores the level the user looked at, unless it is gone, then re-reads the known copy of the fixed objects, of
   * the furniture's structure, and of every object touched while applying and the groups holding it, SH3D's cascades
   * included: what they changed that was this participant's is the last author's.
   */
  private void finishApplying() {
    if (home.getLevels().contains(selectedLevel)) {
      home.setSelectedLevel(selectedLevel);
    } else if (windowShown && selectedLevel != null) {
      selectedLevelDeleted = true;
    }
    refreshStructure();
    applying = false;
    selectedLevel = null;
    windowShown = false;
    selection = Collections.emptyList();
    for (String id : withGroups(touchedWhileApplying)) {
      Entry entry = entries.get(id);
      if (entry != null) {
        entry.readGroups(author);
      }
    }
    touchedWhileApplying.clear();
    for (Entry entry : fixedEntries) {
      entry.readGroups(author);
    }
    author = MINE;
  }

  /** What a later write of the same (object, group) pair, or custom property, overwrites. */
  private static List<Object> pair(Op op) {
    if (op instanceof Update) {
      return Arrays.asList(op.id, ((Update) op).group);
    }
    return op instanceof CustomProperty ? Arrays.asList(op.id, ((CustomProperty) op).key)
        : Collections.singletonList(op);
  }

  /** The id an operation names, and the levels, furniture groups and children its values name. */
  private static Set<String> names(Op op) {
    Set<String> names = new HashSet<>();
    names.add(op.id);
    if (op instanceof Creation) {
      Creation creation = (Creation) op;
      for (int g = 0; g < creation.groups.length; g++) {
        addLevels(names, creation.kind.groups.get(g), creation.groups[g]);
      }
      if (creation.kind.isFurniture()) {
        addContainer(names, creation.groups[CONTAINER_GROUP]);
      }
      if (creation.kind == Kind.FURNITURE_GROUP) {
        for (Object child : (Object[]) creation.creation[0]) {
          names.add((String) child);
        }
      }
    } else if (op instanceof Update) {
      Update update = (Update) op;
      addLevels(names, update.kind.groups.get(update.group), update.values);
      if (isMove(op)) {
        addContainer(names, update.values);
      }
    }
    return names;
  }

  /** The ids of the objects the values of {@code op} name. */
  private static Set<String> references(Op op) {
    Set<String> ids = new HashSet<>();
    if (op instanceof Creation) {
      Creation creation = (Creation) op;
      addReferences(ids, creation.kind.creation, creation.creation);
      for (int g = 0; g < creation.groups.length; g++) {
        addReferences(ids, creation.kind.groups.get(g).properties, creation.groups[g]);
      }
    } else if (op instanceof Update) {
      Update update = (Update) op;
      addReferences(ids, update.kind.groups.get(update.group).properties, update.values);
    }
    return ids;
  }

  private static void addReferences(Set<String> ids, Property[] properties, Object[] values) {
    for (int i = 0; i < values.length; i++) {
      properties[i].type.addReferences(values[i], ids);
    }
  }

  private static void addLevels(Set<String> names, Group group, Object[] values) {
    for (int i = 0; i < values.length; i++) {
      if (group.properties[i].type == Type.LEVEL && values[i] != null) {
        names.add((String) values[i]);
      }
    }
  }

  private static void addContainer(Set<String> names, Object[] container) {
    if (container[0] != null) {
      names.add((String) container[0]);
    }
  }

  private static boolean isMove(Op op) {
    return op instanceof Update && ((Update) op).kind.isFurniture() && ((Update) op).group == CONTAINER_GROUP;
  }

  /** The ids of the creations among {@code ops}. */
  private static Set<String> creations(List<Op> ops) {
    Set<String> ids = new HashSet<>();
    for (Op op : ops) {
      if (op instanceof Creation) {
        ids.add(op.id);
      }
    }
    return ids;
  }

  /**
   * Writes an update or a custom property unless a local write later than {@code opId} is pending on it.
   *
   * @return false if it names an unknown level or container
   */
  private boolean write(Entry entry, Op op, long opId) {
    if (op instanceof CustomProperty) {
      CustomProperty property = (CustomProperty) op;
      if (entry.pendingCustom.getOrDefault(property.key, 0L) > opId) {
        return true;
      }
      if (!Objects.deepEquals(entry.custom.get(property.key), property.value)) {
        entry.mark(op, author);
      }
      entry.confirm(op);
      if (entry.holds(op)) {
        entry.take(op);
      } else {
        PropertyTable.writeCustom(entry.object, property.key, property.value);
      }
      return true;
    }
    Update update = (Update) op;
    if (entry.pending[update.group] <= opId) {
      boolean changes = !Arrays.deepEquals(entry.groups[update.group], update.values);
      if (isMove(update)) {
        if (!move((HomePieceOfFurniture) entry.object, update.values)) {
          return false;
        }
      } else {
        Group group = entry.kind.groups.get(update.group);
        try {
          Object[] values = group.resolve(home, preferences, update.values);
          remember(entry, update.group);
          if (entry.holds(op)) {
            entry.take(op);
          } else {
            group.write(entry.object, values);
          }
        } catch (UnknownReference e) {
          return false;
        }
      }
      if (changes) {
        entry.mark(op, author);
      }
      entry.confirm(op);
    }
    return true;
  }

  /** The object's state, a furniture group's preceded by its children's. */
  private List<Op> state(Entry entry) {
    List<Op> ops = new ArrayList<>();
    if (entry.object instanceof HomeFurnitureGroup) {
      for (HomePieceOfFurniture child : ((HomeFurnitureGroup) entry.object).getFurniture()) {
        Entry known = entries.get(child.getId());
        if (known != null) {
          ops.addAll(state(known));
        }
      }
    }
    ops.addAll(entry.state(index(entry)));
    return ops;
  }

  /** Its index in its collection, or in its container for a piece of furniture. */
  private int index(Entry entry) {
    if (entry.kind.isFurniture()) {
      refreshStructure();
      return (Integer) entry.groups[CONTAINER_GROUP][1];
    }
    return entry.kind.collection.objects(home).indexOf(entry.object);
  }

  /**
   * Builds the object, adds it, then writes its groups: adding gives it the selected level, its level group then
   * fixes it. A piece whose group is in {@code creating} but not built yet waits for it, built: a group takes its
   * children from those waiting and from the home, except those that {@code stay}, and its groups are written before
   * theirs.
   *
   * @return its entry, null while it waits for its group
   * @throws UnknownReference for an unknown level or container, or a group left without children
   */
  private Entry create(Creation creation, Set<String> creating, Predicate<Entry> stays) throws UnknownReference {
    Kind kind = creation.kind;
    Object[][] values = new Object[creation.groups.length][];
    for (int g = 0; g < values.length; g++) {
      values[g] = kind.groups.get(g).resolve(home, preferences, creation.groups[g]);
    }
    if (!kind.isFurniture()) {
      HomeObject object = kind.create(creation.id, creation.creation, values, preferences);
      kind.add(home, object, Math.max(0, Math.min(creation.index, kind.objects(home).size())));
      for (int g = 0; g < values.length; g++) {
        kind.groups.get(g).write(object, values[g]);
      }
      return track(creation.id, object, kind, creation.creation);
    }
    String parentId = (String) creation.groups[CONTAINER_GROUP][0];
    HomeFurnitureGroup parent = group(parentId);
    if (parentId != null && parent == null && !creating.contains(parentId)) {
      throw new UnknownReference(parentId);
    }
    Built built = new Built(creation, values);
    Object[] fields = creation.creation;
    if (kind == Kind.FURNITURE_GROUP) {
      List<HomePieceOfFurniture> children = new ArrayList<>();
      for (Object childId : (Object[]) creation.creation[0]) {
        Built child = waiting.remove(childId);
        Entry known = entries.get(childId);
        if (child != null) {
          built.children.add(child);
          children.add((HomePieceOfFurniture) child.object);
        } else if (known != null && known.kind.isFurniture() && placement(known.object) != null && !stays.test(known)
            && (parent == null || !contains((HomePieceOfFurniture) known.object, parent))) {
          detach((HomePieceOfFurniture) known.object);
          children.add((HomePieceOfFurniture) known.object);
        }
      }
      if (children.isEmpty()) {
        throw new UnknownReference(creation.id);
      }
      fields = new Object[] {children};
    }
    built.object = kind.create(creation.id, fields, values, preferences);
    if (parentId != null && parent == null) {
      waiting.put(creation.id, built);
      return null;
    }
    place((HomePieceOfFurniture) built.object, parent, (Integer) creation.groups[CONTAINER_GROUP][1]);
    return writeGroups(built);
  }

  /** Writes the groups of a piece just placed, then tracks it, then does the same for the children it took waiting. */
  private Entry writeGroups(Built built) {
    Kind kind = built.creation.kind;
    for (int g = 0; g < built.values.length; g++) {
      if (g != CONTAINER_GROUP) {
        kind.groups.get(g).write(built.object, built.values[g]);
      }
    }
    Entry entry = track(built.creation.id, built.object, kind, built.creation.creation);
    for (Built child : built.children) {
      writeGroups(child);
    }
    return entry;
  }

  /** The pieces left waiting for a group never built; forgotten. */
  private List<Built> dropWaiting() {
    List<Built> orphans = new ArrayList<>(waiting.values());
    waiting.clear();
    return orphans;
  }

  /**
   * Replaces a local object by the authoritative one, keeping the groups and custom properties a write later than
   * {@code opId} owns. A furniture group is updated in place: its children come before it, each replaced in it.
   */
  private void replace(Entry local, Creation authoritative, long opId, Set<String> creating, Predicate<Entry> stays)
      throws UnknownReference {
    boolean sameKind = local.kind == authoritative.kind;
    if (sameKind && local.kind == Kind.FURNITURE_GROUP) {
      for (int g = 0; g < authoritative.groups.length; g++) {
        write(local, new Update(local.kind, local.id, g, authoritative.groups[g]), opId);
      }
      for (String key : new ArrayList<>(local.custom.keySet())) {
        if (local.pendingCustom.getOrDefault(key, 0L) <= opId) {
          PropertyTable.writeCustom(local.object, key, null);
        }
      }
      return;
    }
    Object[][] groups = authoritative.groups.clone();
    for (int g = 0; sameKind && g < groups.length; g++) {
      if (local.pending[g] > opId) {
        groups[g] = local.groups[g];
      }
    }
    delete(local.id);
    Entry entry = create(new Creation(authoritative.kind, authoritative.id, authoritative.index,
        authoritative.creation, groups), creating, stays);
    if (entry == null) {
      return;
    }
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

  /** Deletes the object if present, a furniture group with its children; their pending writes go with their entry. */
  private void delete(String id) {
    Entry entry = entries.get(id);
    if (entry != null && !entry.kind.fixed) {
      untrack(entry);
      deleted((HomeObject) entry.object);
      if (entry.object instanceof HomeFurnitureGroup) {
        for (HomePieceOfFurniture child : ((HomeFurnitureGroup) entry.object).getAllFurniture()) {
          Entry known = entries.get(child.getId());
          if (known != null && known.object == child) {
            untrack(known);
            deleted(child);
          }
        }
      }
      removeSilently((HomeObject) entry.object, entry.kind);
    }
  }

  /** Notes that the author of what is applied deleted {@code object}, and watches what is written to it. */
  private void deleted(HomeObject object) {
    deletedBy.put(object, author);
    object.addPropertyChangeListener(detachedListener);
  }

  private void removeSilently(HomeObject object, Kind kind) {
    remove(object, kind, true);
  }

  /** Removes an object; unless {@code silently}, as a local change. */
  private void remove(HomeObject object, Kind kind, boolean silently) {
    if (kind.isFurniture()) {
      detach((HomePieceOfFurniture) object, silently);
    } else {
      boolean wasApplying = applying;
      applying |= silently;
      try {
        kind.collection.remove(home, object);
      } finally {
        applying = wasApplying;
      }
    }
  }

  /**
   * Moves a piece to {@code container}, keeping its level at the top of the home as SH3D's ungrouping does.
   *
   * @return false if the group is unknown, or is the piece or one of its children
   */
  private boolean move(HomePieceOfFurniture piece, Object[] container) {
    String parentId = (String) container[0];
    HomeFurnitureGroup parent = group(parentId);
    if (parentId != null && (parent == null || contains(piece, parent))) {
      return false;
    }
    Placement placement = placement(piece);
    int size = (parent == null ? home.getFurniture() : parent.getFurniture()).size();
    int index = (Integer) container[1];
    if (placement == null || placement.parent == parent && Math.min(index, size - 1) == placement.index) {
      return true;
    }
    Level level = piece.getLevel();
    detach(piece);
    place(piece, parent, index);
    if (parent == null) {
      piece.setLevel(level);
    }
    return true;
  }

  /** Adds a piece to the home or to a group, at {@code index} within bounds. */
  private void place(HomePieceOfFurniture piece, HomeFurnitureGroup parent, int index) {
    if (parent == null) {
      home.addPieceOfFurniture(piece, Math.max(0, Math.min(index, home.getFurniture().size())));
    } else {
      home.addPieceOfFurnitureToGroup(piece, parent, Math.max(0, Math.min(index, parent.getFurniture().size())));
    }
  }

  /**
   * Takes a piece out of the home; a group it would leave empty goes instead, untracked, since SH3D refuses an empty
   * group. Without effect on a piece already out.
   */
  private void detach(HomePieceOfFurniture piece) {
    detach(piece, true);
  }

  private void detach(HomePieceOfFurniture piece, boolean silently) {
    Placement placement = placement(piece);
    if (placement != null && placement.parent != null && placement.parent.getFurniture().size() == 1) {
      Entry group = entries.get(placement.parent.getId());
      if (silently && group != null && group.object == placement.parent) {
        untrack(group);
      }
      detach(placement.parent, silently);
      return;
    }
    boolean wasApplying = applying;
    applying |= silently;
    try {
      home.deletePieceOfFurniture(piece);
    } finally {
      applying = wasApplying;
    }
  }

  /** The furniture group of this id in the home, or null. */
  private HomeFurnitureGroup group(String id) {
    Entry entry = id == null ? null : entries.get(id);
    return entry != null && entry.object instanceof HomeFurnitureGroup && placement(entry.object) != null
        ? (HomeFurnitureGroup) entry.object : null;
  }

  /** True if {@code piece} is {@code group} or holds it. */
  private boolean contains(HomePieceOfFurniture piece, HomeFurnitureGroup group) {
    for (Placement placement = placement(group); placement != null; placement = placement(placement.parent)) {
      if (placement.piece == piece) {
        return true;
      }
    }
    return false;
  }

  /** Where the piece is in the home, or null if it is not. */
  private Placement placement(Object piece) {
    if (placements == null) {
      placements = new LinkedHashMap<>();
      place(home.getFurniture(), null, 0);
    }
    Placement placement = piece == null ? null : placements.get(((HomeObject) piece).getId());
    return placement != null && placement.piece == piece ? placement : null;
  }

  private void place(List<HomePieceOfFurniture> furniture, HomeFurnitureGroup parent, int depth) {
    for (int i = 0; i < furniture.size(); i++) {
      HomePieceOfFurniture piece = furniture.get(i);
      if (piece instanceof HomeFurnitureGroup) {
        place(((HomeFurnitureGroup) piece).getFurniture(), (HomeFurnitureGroup) piece, depth + 1);
      }
      placements.put(piece.getId(), new Placement(piece, parent, i, depth));
    }
  }

  private static Object[] container(Placement placement) {
    return new Object[] {placement.parent == null ? null : placement.parent.getId(), placement.index};
  }

  /** False for a piece gone with its group, which SH3D removes without an event for each piece. */
  private boolean inHome(HomeObject object) {
    return !(object instanceof HomePieceOfFurniture) || placement(object) != null;
  }

  /** The home's furniture, children before their group. */
  private List<HomePieceOfFurniture> furniture() {
    placement(null);
    List<HomePieceOfFurniture> furniture = new ArrayList<>();
    for (Placement placement : placements.values()) {
      furniture.add(placement.piece);
    }
    return furniture;
  }

  /** How deep a piece of furniture is in groups; 0 for any other object. */
  private int depth(Entry entry) {
    Placement placement = entry.kind.isFurniture() ? placement(entry.object) : null;
    return placement == null ? 0 : placement.depth;
  }

  /** {@code ids}, each followed by the furniture groups holding it, whose derived values may have changed. */
  private Set<String> withGroups(Set<String> ids) {
    Set<String> all = new LinkedHashSet<>();
    for (String id : ids) {
      all.add(id);
      Entry entry = entries.get(id);
      Placement placement = entry != null && entry.kind.isFurniture() ? placement(entry.object) : null;
      for (; placement != null && placement.parent != null; placement = placement(placement.parent)) {
        all.add(placement.parent.getId());
      }
    }
    return all;
  }

  /**
   * After the furniture's structure changed: re-reads the known container of every piece and children of every
   * group, and stops tracking the pieces gone from the home with their group or level.
   */
  private void refreshStructure() {
    if (!structureChanged) {
      return;
    }
    structureChanged = false;
    for (Entry entry : new ArrayList<>(entries.values())) {
      if (entry.kind.isFurniture()) {
        Placement placement = placement(entry.object);
        if (placement == null) {
          untrack(entry);
          if (applying) {
            deleted((HomeObject) entry.object);
          }
        } else {
          entry.groups[CONTAINER_GROUP] = container(placement);
          entry.creation = entry.kind.readCreation(entry.object);
        }
      }
    }
  }

  private Entry track(String id, Object object, Kind kind, Object[] creation) {
    Entry entry = new Entry(id, object, kind, creation, applying ? author : MINE);
    entries.put(id, entry);
    if (!kind.fixed) {
      ((HomeObject) object).addPropertyChangeListener(listener);
    }
    return entry;
  }

  private void untrack(Entry entry) {
    if (windowShown && isSelected(entry.object)) {
      deletedUnderWindow.put(entry.object, author);
    }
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
    /** A group's children change: re-read with the structure. */
    Object[] creation;
    /** A piece's container is not read here but with the structure. */
    final Object[][] groups;
    /** Per group, the last unacknowledged opId that wrote it, or 0. */
    final long[] pending;
    SortedMap<String, Object> custom;
    /** Per custom property key, the last unacknowledged opId that wrote it. */
    final Map<String, Long> pendingCustom = new HashMap<>();
    /** Per group written here and not confirmed by the host yet, the value it last confirmed; else null. */
    final Object[][] base;
    /** Per custom property key written here and not confirmed yet, the value the host last confirmed. */
    final Map<String, Object> baseCustom = new HashMap<>();
    /** Per group, true while its local value is held out of the known copy. */
    final boolean[] held;
    final Set<String> heldCustom = new HashSet<>();
    /** The last writer of its existence, of each group, and of each custom property that is not its existence's. */
    int existence;
    final int[] writers;
    final Map<String, Integer> customWriters = new HashMap<>();

    Entry(String id, Object object, Kind kind, Object[] creation, int writer) {
      this.id = id;
      this.object = object;
      this.kind = kind;
      this.creation = creation;
      this.groups = new Object[kind.groups.size()][];
      this.pending = new long[groups.length];
      this.held = new boolean[groups.length];
      this.base = new Object[groups.length][];
      existence = writer;
      writers = new int[groups.length];
      Arrays.fill(writers, writer);
      readGroups();
    }

    int writer(Op op) {
      return op instanceof Update ? writers[((Update) op).group]
          : customWriters.getOrDefault(((CustomProperty) op).key, existence);
    }

    void mark(Op op, int writer) {
      if (op instanceof Update) {
        writers[((Update) op).group] = writer;
      } else {
        customWriters.put(((CustomProperty) op).key, writer);
      }
    }

    /** True if another participant wrote its existence, a group or a custom property last. */
    boolean byOthers() {
      return existence != MINE || Arrays.stream(writers).anyMatch(writer -> writer != MINE)
          || customWriters.values().stream().anyMatch(writer -> writer != MINE);
    }

    /** Every write so far counts as another's. */
    void disown() {
      existence = UNKNOWN;
      Arrays.fill(writers, UNKNOWN);
      customWriters.clear();
    }

    /** Reads the known copy again; what changed that was this participant's becomes {@code writer}'s. */
    void readGroups(int writer) {
      Object[][] before = groups.clone();
      SortedMap<String, Object> customBefore = custom;
      readGroups();
      for (int g = 0; g < groups.length; g++) {
        if (writers[g] == MINE && !Arrays.deepEquals(before[g], groups[g])) {
          writers[g] = writer;
        }
      }
      Set<String> keys = new HashSet<>(customBefore.keySet());
      keys.addAll(custom.keySet());
      for (String key : keys) {
        if (customWriters.getOrDefault(key, existence) == MINE
            && !Objects.deepEquals(customBefore.get(key), custom.get(key))) {
          customWriters.put(key, writer);
        }
      }
    }

    /** Reads the known copy again from the object, but its held pairs and custom properties. */
    void readGroups() {
      for (int g = 0; g < groups.length; g++) {
        if (!held[g] && kind.groups.get(g) != CONTAINER) {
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

    /** Before the known copy takes a local value of this pair: keeps the value the host confirmed, the first time. */
    void keepBase(Op op) {
      if (op instanceof Update) {
        int g = ((Update) op).group;
        if (base[g] == null) {
          base[g] = groups[g];
        }
      } else if (!baseCustom.containsKey(((CustomProperty) op).key)) {
        baseCustom.put(((CustomProperty) op).key, custom.get(((CustomProperty) op).key));
      }
    }

    /** The host confirmed the known value of this pair. */
    void confirm(Op op) {
      if (op instanceof Update) {
        base[((Update) op).group] = null;
      } else {
        baseCustom.remove(((CustomProperty) op).key);
      }
    }

    void setBase(Op confirmed) {
      if (confirmed instanceof Update) {
        base[((Update) confirmed).group] = ((Update) confirmed).values;
      } else {
        baseCustom.put(((CustomProperty) confirmed).key, ((CustomProperty) confirmed).value);
      }
    }

    /** True if {@code op} writes back the value the host last confirmed, kept since a local write. */
    boolean isBase(Op op) {
      if (op instanceof Update) {
        Object[] confirmed = base[((Update) op).group];
        return confirmed != null && Arrays.deepEquals(confirmed, ((Update) op).values);
      }
      String key = ((CustomProperty) op).key;
      return baseCustom.containsKey(key) && Objects.deepEquals(baseCustom.get(key), ((CustomProperty) op).value);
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
        if (kind.groups.get(g) == CONTAINER) {
          continue;
        }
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

  /** Where a piece of furniture is: its group, null at the top of the home, its index there and its depth. */
  private static final class Placement {
    final HomePieceOfFurniture piece;
    final HomeFurnitureGroup parent;
    final int index;
    final int depth;

    Placement(HomePieceOfFurniture piece, HomeFurnitureGroup parent, int index, int depth) {
      this.piece = piece;
      this.parent = parent;
      this.index = index;
      this.depth = depth;
    }
  }

  /** A piece of furniture built from its creation, with its resolved groups and the waiting children it took. */
  private static final class Built {
    final Creation creation;
    final Object[][] values;
    final List<Built> children = new ArrayList<>();
    HomeObject object;

    Built(Creation creation, Object[][] values) {
      this.creation = creation;
      this.values = values;
    }
  }
}
