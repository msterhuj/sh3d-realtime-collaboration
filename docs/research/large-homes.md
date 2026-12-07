# Holding up on large homes

Research of 2026-12-06 for ticket `15-large-homes`. Question: does synchronization hold up on a large home with the smallest realistic heap (640 MiB, 32-bit Windows, [resource-bounds.md](resource-bounds.md) §1.5)? What home size makes the full state, the known copy, the comparison, the fingerprint or the movement throughput give way, and what would need to change?

Sources:
- official archive `SweetHome3D-7.6.1-src.zip` (SourceForge, the one from `resource-bounds.md`) and `SweetHome3D-7.5-src.zip`. Paths relative to `src/com/eteks/sweethome3d/`, line numbers from 7.6.1. The `model` package of 7.5 and that of 7.6.1 only differ by the copyright line of each file (`diff -w`, read). The measurements therefore use the installed official 7.6.1 `SweetHome3D.jar`: its model classes are equivalent to those of 7.5;
- the 11 `.sh3d` homes of [the gallery](https://www.sweethome3d.com/gallery.jsp), downloaded on 2026-12-05 for `resource-bounds.md`;
- the [property table](../../.scratch/realtime-sync/property-table.md), [ticket 03](../../.scratch/realtime-sync/issues/03-protocol.md) (codec, 30 ms batches, fingerprint every 10 s, frame ≤ 64 MiB, bounded write queue), [ticket 09](../../.scratch/realtime-sync/issues/09-arrival-and-reconnection.md), [ADR 0005](../adr/0005-detection-by-comparison.md) and [ADR 0009](../adr/0009-full-state-by-codec-and-reconnection-by-merge.md).

Labels: **measured** = executed here; **read** = read in the cited source; **inferred** = conclusion drawn from reading or from the measurements, not executed. Environment: Apple M2 Max (12 cores), macOS arm64, Corretto 17.0.9 (64-bit, compressed references). **Neither Java 8 nor 32-bit Windows were executed.** All durations hold for this machine, which is fast: a modest machine can be several times slower (inferred). The throwaway code (approximate codec, bench, measurement plugin) is not versioned.

## Summary

1. **The gallery is small** (measured). From 141 to 1,332 objects per home (`AlpsHotel`: 4 levels, 232 walls, 40 rooms, 1,037 pieces of furniture). With an approximate codec driven by the property table, the full state is 47 to 522 KB, i.e. 316 to 445 B per object, and 10 to 100 KB compressed. On the plugin side, everything costs less than 10 ms there.
2. **SH3D gives way before synchronization does** (measured). With a 640 MiB heap and its real views (plan, 3D, furniture table), an `AlpsHotel` stacked 5 times (6,650 objects) holds at 381–431 MiB. Stacked 7 times (9,314 objects), it occupies 573 MiB at rest and causes an `OutOfMemoryError` in the EDT and in Java 3D while moving 1,000 pieces of furniture. Stacked 10 times (13,302 objects), it does not open: `OutOfMemoryError` as soon as it loads. That is about 50 KiB of heap per object in SH3D (inferred, slope of the measurements).
3. **The plugin weighs little at this ceiling** (measured). At 13,302 objects:
   - known copy: 14 MiB as one `byte[]` per (object, group), i.e. 1.1 KiB per object and about 2% of what SH3D holds for the same object. Concatenated into one `byte[]` per object, it drops to about 0.4 KiB per object;
   - full state: 5.8 MB (1.05 MB compressed), encoded in 136 ms.

   The 64 MiB frame of ticket 03 would only be reached around 150,000 objects, beyond SH3D's reach.
4. **A movement costs SH3D first** (measured, read). In SH3D, `setX` + `setY` cost from 0.6 ms per moved piece of furniture (1,332 objects) to 4.8 ms (9,314 objects). The reason: each property change of a piece of furniture refilters and resorts the whole furniture table (`swing/FurnitureTable.java:698-706`). The plugin's detection, encoding and application cost about 2 µs per object, whatever the home size. A 30 ms batch therefore saturates the receiver's EDT beyond a few dozen pieces of furniture. But the sender pays the same price for its own gesture: its batches leave at SH3D's pace, not every 30 ms (inferred).
5. **The network is not the first to give way** (measured, inferred). A moved piece of furniture costs 66 B per batch, 55 of which for the id (53-character UUID). 1,000 pieces of furniture every 30 ms would make 2.1 MiB/s per guest. But SH3D takes about 2 s to move 1,000 pieces of furniture in a 4,000-object home (point 4), which brings the actual throughput down to around 32 KiB/s.
6. **Dropping a selection of hundreds of objects is free on the plugin side** (measured). 300 objects are compared and encoded in 0.6 ms. Moving them takes SH3D 0.2 to 1.6 s depending on the home.
7. **The 10 s fingerprint holds up to SH3D's ceiling** (measured). Re-read from the model and sorted by id, it takes 6 ms at 1,332 objects, 48 ms at 13,302, 150 ms at 39,902 and 519 ms at 133,002. Computed on the known copy, it costs about half as much. The full comparison (merge at reconnection) costs about 2 µs per object: 28 ms at 13,302 objects. The `Home` properties, compared on each batch, cost 5 µs.
8. **An implementation pitfall, measured**: the index of the "container" group. `indexOf` on the furniture list for each compared piece of furniture makes the comparison quadratic: 582 ms instead of 79 ms at 39,902 objects, 195 ms instead of 22 ms for 10,000 moved pieces of furniture. An index table built once per pass brings the cost back to O(furniture) per batch: 2 ms at 31,000 pieces of furniture, 12 ms at 104,000.
9. **Arrival creates objects one by one, and each addition costs O(n)** (read, measured). `Home.addPieceOfFurniture` and its siblings copy the whole list on each addition (`model/Home.java:818`, 1009, 1069…). Without views, it is negligible: 39 ms for 9,390 objects, 1.2 s for 93,900. With SH3D's views, re-adding one by one the 3,335 top-level pieces of furniture of the 6,650-object home takes 3.2 s, plus 1 s of EDT updates.

**Answer**: nothing gives way on the synchronization side before SH3D itself gives way. At 640 MiB, SH3D gives way around 7,000 to 10,000 objects for an `AlpsHotel`-type home: the heap for opening, and the furniture table sort for mass moves. It gives way on the host as well as on a guest, with or without the plugin. The design does not need to change. Three implementation clarifications are enough (§5): container index computed once per pass, grouped application of pending batches at the receiver, and an arrival option on a `Home` built before being shown.

---

## 1. What SH3D does (read)

- **Ids**: `HomeObject.createId` returns `prefix + "-" + UUID.randomUUID()` (`model/HomeObject.java:61-62`). The prefix depends on the class (`pieceOfFurniture`, `light`, `doorOrWindow`, `label`…, constructors of the model classes). A piece of furniture's id is 53 characters (`pieceOfFurniture-` + 36). In the gallery, the average ranges from 43 to 51 characters (measured).
- **`Home` lists copied on each addition and each deletion**: `this.furniture = new ArrayList<HomePieceOfFurniture>(this.furniture)` (`model/Home.java:818`, 864). The same goes for rooms (1009, 1030), walls (1069, 1099), polylines (1156, 1178), dimension lines (1218, 1240), labels (1280, 1301) and levels (650, 727). Adding n objects one by one therefore costs O(n²) reference copies. When opening a file, SH3D does not go through this path: deserialization fills the lists directly.
- **The furniture table resorts everything on each property change of a piece of furniture**: the `changeListener` of `swing/FurnitureTable.java:698-706`, set on each piece of furniture and each group child (l. 708-715), calls `filterAndSortFurniture()` then `updateTableSelectedFurniture`. A `setX` on a piece of furniture therefore costs O(M log M), M being the number of pieces of furniture in the home.
- **Moving a selection**: `PlanController.moveItems` (`viewcontroller/PlanController.java:6008-6036`) calls `item.move(dx, dy)` object by object. Each piece of furniture therefore emits its `X` and `Y` events separately, and SH3D pays the table sort for each. A door bound to a wall also has its `boundToWall` recomputed (l. 6025-6032). The bench observed it: the "bound to wall" group also changes in the batch (measured).

## 2. Method

### 2.1 Approximate codec (throwaway)

The bench reads each home through `HomeFileRecorder.readHome`, without the UI. It then encodes each object with a `DataOutputStream`, driven by the property table copied row by row:
- a creation carries a class tag, the id, the fields fixed at creation (furniture), the children's ids (groups), then all groups;
- a group carries its properties in the table's order, read through their getter. Primitive values raw; objects with a presence byte; `String` as `writeUTF`; enums on one byte; contents on 20 bytes (SHA-1); model objects by id; wall pattern by name. Value objects (`HomeTexture`, `HomeMaterial`, `TextStyle`, `Camera`…) are walked through their getters, in alphabetical order;
- custom properties count as one group each;
- the `Home` (4 groups), `HomeEnvironment` and `Compass` are included.

No value fell into the "unknown type" case across the 11 homes (measured). The real format will differ in detail, but not in order of magnitude: these are the same properties, with the same types (inferred).

**Known copy**: one `byte[]` per (object, group), produced by this same encoding. The comparison is then a byte equality, and the fingerprint a SHA-1 of the same bytes, which is the simplest choice compatible with ADR 0005 ("the same table as the fingerprint"). A concatenated variant (one `byte[]` per object) was measured for memory only.

### 2.2 Synthetic home

`AlpsHotel`, the largest in the gallery, is stacked k times. Each copy receives duplicated levels (`Level.duplicate`, offset elevation) and all objects duplicated through `Home.duplicate`, which keeps wall junctions and groups. Contents (models, textures) are shared between copies, as in a home that repeats the same catalog furniture. A real home of the same size with more distinct models would load the 3D view more: SH3D's threshold would be lower, not higher (inferred).

### 2.3 Two benches

- **Headless bench** (`-Xmx640m`, `java.awt.headless=true`): costs of the plugin alone. The same `Home` plays sender and receiver.
- **Real SH3D**: `SweetHome3D.jar` 7.6.1 launched with `-Xmx640m` (Corretto 17; the application's jpackage runtime has no `java` launcher), the home opened with `-open`, default views (plan, 3D, furniture table). A throwaway plugin waits for loading to end, then:
  - records the heap after `System.gc()` every 10 s;
  - times in the EDT `setX` + `setY` on n top-level pieces of furniture (neither groups nor doors and windows), then an empty `invokeAndWait` that lets queued repaints and updates go through;
  - deletes then re-adds one by one, in a single EDT task, all top-level pieces of furniture. This is the stand-in for an arrival.

## 3. Measurements

### 3.1 Gallery (measured)

Objects: levels, walls, rooms, polylines, dimension lines, labels, furniture (group children included, doors, lights, shelves and groups included), plus `HomeEnvironment` and `Compass`.

| Home | Objects | Levels | Walls | Rooms | Furniture | Others | Full state | Compressed (deflate 1) |
|---|---|---|---|---|---|---|---|---|
| `AlpsHotel` | 1,332 | 4 | 232 | 40 | 1,037 | 17 | 522 KB | 100 KB |
| `Georgia` | 682 | 3 | 138 | 30 | 509 | 0 | 304 KB | 61 KB |
| `Blues` | 420 | 3 | 117 | 30 | 268 | 0 | 163 KB | 36 KB |
| `bedroom` | 279 | 0 | 41 | 11 | 147 | 78 | 92 KB | 20 KB |
| `House-based-on-a-factory` | 277 | 4 | 47 | 21 | 203 | 0 | 97 KB | 24 KB |
| `Industrial_Loft` | 239 | 2 | 15 | 4 | 216 | 0 | 99 KB | 22 KB |
| `first-floor` | 230 | 2 | 56 | 19 | 151 | 0 | 85 KB | 22 KB |
| `Modern_Flat` | 191 | 0 | 21 | 6 | 162 | 0 | 60 KB | 18 KB |
| `Modern_Office` | 155 | 0 | 7 | 1 | 145 | 0 | 60 KB | 10 KB |
| `Loft_Apartment` | 145 | 2 | 17 | 4 | 120 | 0 | 55 KB | 16 KB |
| `Small-flat-35mq` | 141 | 0 | 10 | 1 | 128 | 0 | 47 KB | 14 KB |

- From 316 to 445 B per object. The id accounts for a notable share: 43 to 51 characters on average, 53 at most.
- Stored cameras: 0 to 9 per home. Furniture groups: up to 110 (`AlpsHotel`).
- Headless `readHome`: 0.2 to 2.1 s per home.

### 3.2 Plugin costs on the synthetic home (measured, headless, 640 MiB)

| k | Objects | Furniture | Model heap | Full state (compressed) | Encoding | Known copy, `byte[]` per group | Known copy, `byte[]` per object | Full comparison | Fingerprint on the model (of which sort) | Fingerprint on the copy |
|---|---|---|---|---|---|---|---|---|---|---|
| 1 | 1,332 | 1,037 | 3.0 MiB | 0.52 MB (0.10) | 27 ms | 1.9 MiB | 0.4 MiB | 3.6 ms | 6.0 ms (0.4) | 2.6 ms |
| 10 | 13,302 | 10,370 | 8.0 MiB | 5.8 MB (1.05) | 136 ms | 14.4 MiB | ≈ 5 MiB (inferred: 4.5 MiB of payload) | 28 ms | 48 ms (3.5) | 22 ms |
| 30 | 39,902 | 31,110 | 17.2 MiB | 17.6 MB (3.2) | 400 ms | 43.2 MiB | 15.5 MiB | 79 ms | 150 ms (14) | 75 ms |
| 100 | 133,002 | 103,700 | 49.2 MiB | 58.8 MB (10.6) | 1,323 ms | 144.1 MiB | 51.4 MiB | 313 ms | 519 ms (62) | 277 ms |

- "Model heap": the `Home` without views or 3D geometry, contents not loaded. The known copy as `byte[]` per group weighs 2 to 3 times the model: about 27 arrays per object, each with its header. Concatenated, it drops to 1 time.
- All these passes are linear, at about 2 µs per object to compare and 4 µs for the re-read fingerprint (sort included). The fingerprint on the known copy avoids re-encoding.
- `Home` properties (4 groups, 4 stored cameras): 5 µs per batch, independent of k.

**Continuous movement** (k = 100; same figures at k = 30): n pieces of furniture moved in each batch, median of 40 batches. The sender detects and encodes all groups of each touched object. The receiver decodes, applies `setX`/`setY`/`setAngle` and re-encodes the known copy of the touched objects.

| n | Batch | Throughput at 33 batches/s | Sender | Receiver |
|---|---|---|---|---|
| 100 | 6.6 KB | 216 KiB/s | 0.25 ms | 0.38 ms |
| 300 | 19.8 KB | 643 KiB/s | 0.60 ms | 0.67 ms |
| 1,000 | 65.8 KB | 2.1 MiB/s | 2.1 ms | 2.2 ms |
| 3,000 | 197 KB | 6.3 MiB/s | 5.9 ms | 6.2 ms |
| 10,000 | 658 KB | 20.9 MiB/s | 19.7 ms | 21.2 ms |
| 30,000 | 1.97 MB | 62.7 MiB/s | 73 ms | 80 ms |

The plugin alone would keep up with the 30 ms pace up to about 10,000 objects moved together on this machine. In these figures, the container index is excluded from the comparison (§3.4).

### 3.3 Real SH3D, 640 MiB (measured)

| k | Objects | Heap after GC, at rest | Move 100 pieces of furniture (setters / + EDT drain) | 300 | 1,000 | Delete the top-level furniture | Re-add it one by one (+ drain) |
|---|---|---|---|---|---|---|---|
| 1 | 1,332 | 184 MiB | 62 / 109 ms | 177 / 222 ms | — (fewer than 1,000 movable pieces of furniture) | 667 in 445 ms | 234 ms (+ 372) |
| 3 | 3,990 | 322–363 MiB | 193 / 219 ms | 586 / 612 ms | 1.98 / 2.15 s | 2,001 in 3.2 s | 1.35 s (+ 1.0) |
| 5 | 6,650 | 381–431 MiB (peak of 506 at loading) | 274 / 337 ms | 769 / 850 ms | 2.6 / 2.8 s | 3,335 in 6.4 s | 3.2 s (+ 1.0) |
| 7 | 9,314 | 551–573 MiB | 476 / 538 ms | 1.45 / 1.60 s | **`OutOfMemoryError`** (EDT, `J3D-MasterControl`) | — | — |
| 10 | 13,302 | 629–638 MiB | **`OutOfMemoryError`** at loading (`J3D-RenderStructureUpdateThread`, EDT) | — | — | — | — |

- The cost of a moved piece of furniture grows with the home: 0.6 ms (k = 1), 1.9 ms (k = 3), 2.7 ms (k = 5), 4.8 ms (k = 7). It is the full table sort on each event (§1).
- The plugin adds 2 µs per object (§3.2), i.e. 300 to 2,400 times less.
- Heap slope: about 65 MiB per slice of 1,332 objects, i.e. about 50 KiB per object with the 3D view (inferred). The known copy adds 1.1 KiB (0.4 concatenated).

### 3.4 Index of the "container" group (measured)

The table puts in the "container" group the parent and the **index** of the piece of furniture in its parent's list. SH3D only gives this index through `indexOf`, in O(n).

| Variant | Full comparison, 39,902 objects | 10,000 pieces of furniture moved, 39,902 objects | 100 pieces of furniture moved, 133,002 objects |
|---|---|---|---|
| `indexOf` per piece of furniture | 582 ms | 195 ms per batch | (not measured, quadratic) |
| Index table built once per pass | 79 ms | 25 ms per batch | 11.9 ms per batch |
| Index excluded (parent only) | 76 ms | 22 ms per batch | 0.25 ms per batch |

The index table costs O(furniture) per batch: about 2 ms at 31,000 pieces of furniture and 12 ms at 104,000. It is only paid if a piece of furniture is touched.

## 4. What gives way, by size

| Measure | 1,332 objects (gallery max) | ≈ 6,650 | ≈ 13,300 | Threshold where it gives way |
|---|---|---|---|---|
| SH3D heap at 640 MiB | 184 MiB | 431 MiB | `OutOfMemoryError` | **between 6,650 and 9,314 objects** (measured) |
| Mass move in SH3D | 0.6 ms/piece | 2.7 ms/piece | — | 30 ms batch saturated beyond about 50 pieces of furniture (1,332 objects) or 10 pieces (6,650) (measured, inferred) |
| Known copy (`byte[]` per group) | 1.9 MiB | ≈ 7 MiB | 14 MiB | nothing before SH3D (measured) |
| Full state | 0.5 MB | ≈ 2.9 MB | 5.8 MB | 64 MiB frame around 150,000 objects (inferred, 442 B/object) |
| Fingerprint every 10 s, in the EDT | 6 ms | ≈ 24 ms | 48 ms | 100 ms around 25,000 objects on this machine (inferred) |
| Full comparison (merge) | 3.6 ms | ≈ 14 ms | 28 ms | nothing before SH3D |
| Dropping 300 objects | 0.6 ms | 0.6 ms | 0.6 ms | never: does not depend on the home (without `indexOf`) |
| Network, continuous movement | 66 B/piece/batch | | | never first: SH3D limits the pace (inferred) |
| Arrival (one-by-one creation) | 0.6 s of EDT | ≈ 4–6 s | — | EDT freeze, no failure (inferred for the whole home) |

The "≈" values are interpolated between the measurements of §3.2 and §3.3 (inferred).

The first threshold is therefore SH3D's. With 640 MiB, SH3D stops around 7,000 to 9,000 objects for a home of this type, and mass moves are slow there well before. With 2 GB (64-bit macOS, Windows and Linux), the same slope would give about 37,000 objects (inferred, not measured). The fingerprint would then take about 140 ms every 10 s on this machine: it would be the first plugin cost to become visible.

## 5. What needs to change

### 5.1 Nothing in the ADRs or in the protocol

The full state through the codec (ADR 0009), the known copy and the comparison (ADR 0005), the fingerprint every 10 s and the 30 ms batches (ticket 03) hold up to SH3D's ceiling at 640 MiB, with a margin of at least one order of magnitude (§4). A home that reaches this ceiling makes SH3D give way on the host as on the guest, plugin or not. The design can do nothing about it and does not have to address it.

### 5.2 Three implementation clarifications

1. **Container index: one table per pass, never `indexOf` per piece of furniture** (measured, §3.4). To be built lazily at the first piece of furniture compared in a batch, a full comparison or a full state. The fingerprint does not need it: the property table already excludes the order from the fingerprint.
2. **The receiver applies all pending batches in one go** (inferred). The reading thread accumulates received batches. The EDT task takes all those waiting and applies, in `seq` order, the last value per (object, group), the creations and the deletions. It then processes the acknowledgements of each `seq`. Why: applying a piece of furniture costs SH3D 0.6 to 4.8 ms (§3.3). A receiver slower than the sender would fall further behind with each batch of a mass move, until the host's bounded write queue overflows and cuts it off (ticket 03). It would then go through a reconnection, then fall behind again. With grouped application, the cost of a task depends on the number of moved objects, no longer on the accumulated lag. The same rule applies on the host for a guest's batches. Ticket 03 already talks about keeping "the last value per (object, group)" when sending; it is the same rule on reception.
3. **Arrival: option to measure, build the `Home` before showing it** (inferred). Applying the full state in an already open window triggers the views on each creation: 3.2 s plus 1 s of EDT for the 3,335 top-level pieces of furniture of the 6,650-object home (§3.3). Without views, the same creation takes less than 40 ms (§3.2). Filling a new `Home`, then opening it in its window (`HomeApplication.addHome`), would avoid this cost, as opening a file does. This affects the "window, then progress dialog" order of ticket 09. For the gallery homes, arrival only lasts about 0.6 s: only worth doing if homes of several thousand objects matter.

### 5.3 Rejected

| Option | Why not |
|---|---|
| Short per-session ids (numeric alias) in batches | Divides a movement batch by about 5: the UUID takes 55 B out of 66. But the network is never the limit, since SH3D imposes its pace (§4). Cost: one more alias table in the codec. |
| Compressing frames | The full state compresses 5.5 times, but 5.8 MB at SH3D's ceiling does not justify a second path. To reopen if guests arrive over the Internet on large homes. |
| Incremental fingerprint (per-object hash kept up to date, combination without sorting) | Cost in O(touched objects) instead of O(home). But the fingerprint re-read from the model also detects silent mutations that no event marked (ADR 0005). 48 ms every 10 s at SH3D's ceiling does not justify giving that up. Possible fallback: the fingerprint on the known copy costs half as much. |
| Concatenated known copy (one `byte[]` per object) | 3 times less memory, but the per-group comparison must then slice. 14 MiB at SH3D's ceiling does not justify it. |
| Splitting the full state into several frames | The 64 MiB frame is only reached around 150,000 objects. |

## 6. Residual risks and open questions

- **Java 8 and 32-bit Windows not executed.** On 32-bit Java 8, references are 4 bytes and headers 8, versus 4 and 12 here: objects are rather smaller, but the threshold stays of the same order (inferred). The durations come from an M2 Max: on a modest machine, the batch saturation threshold (§4) drops accordingly, and so does the fingerprint's.
- **Synthetic home with shared contents.** A real home with many distinct models loads the 3D view more per object. SH3D's ceiling would be lower, and the conclusion (SH3D gives way first) all the more true (inferred).
- **Views measured: the default ones.** A sorted or filtered furniture table, several visible levels or the virtual visit view change the cost of events. Not explored.
- **Walls and rooms in motion**: not measured in real SH3D. `moveItems` handles wall junctions (§1), and the plan recomputes its areas (`resetAreaCache`). It is probably more expensive than a piece of furniture per object, but without the table sort (inferred).
- **Real homes of several thousand objects**: none in the gallery (1,332 at most), and users' homes were not surveyed. The maximum realistic size remains an assumption: a 20-level building of the `AlpsHotel` type is about 6,650 objects.
- **Warn a guest whose heap will not be enough?** The full state announces the number of objects and the guest knows its `Runtime.maxMemory()`. But the heap cost per object depends on the models (inferred, §2.2): no reliable threshold. Question for ticket 17 (session UX) if the case arises.
