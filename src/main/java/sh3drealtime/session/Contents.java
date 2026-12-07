package sh3drealtime.session;

import static sh3drealtime.session.Protocol.ANNOUNCE;
import static sh3drealtime.session.Protocol.CHUNK;
import static sh3drealtime.session.Protocol.REQUEST;

import com.eteks.sweethome3d.model.CatalogPieceOfFurniture;
import com.eteks.sweethome3d.model.CatalogTexture;
import com.eteks.sweethome3d.model.Content;
import com.eteks.sweethome3d.model.TexturesCategory;
import com.eteks.sweethome3d.model.UserPreferences;
import com.eteks.sweethome3d.tools.OperatingSystem;
import com.eteks.sweethome3d.tools.TemporaryURLContent;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInput;
import java.io.DataInputStream;
import java.io.DataOutput;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import sh3drealtime.content.ContentCheck;
import sh3drealtime.content.ContentUnit;
import sh3drealtime.content.SharedContent;
import sh3drealtime.sync.Op;

/**
 * The contents of one participant's session (spec module 8): those it holds, by SHA-1, those it refused, and per
 * peer, what the peer knows of and what is downloading from it. A content is held once checked, or once found in the
 * local catalog. Confined to the EDT, except {@link #receiveChunk}, called on the peer's reader thread; checks run on
 * {@link #CHECKS}, so that a long one never stalls a reader.
 */
final class Contents {
  private static final int CHUNK_BYTES = 32 << 10;
  /** One check at a time in the JVM: each holds up to a whole entry in memory. */
  static final ExecutorService CHECKS = Executors.newSingleThreadExecutor(runnable -> {
    Thread thread = new Thread(runnable, "sh3drealtime-check");
    thread.setDaemon(true);
    return thread;
  });
  private static final OutputStream NULL_OUTPUT = new OutputStream() {
    @Override
    public void write(int b) {}

    @Override
    public void write(byte[] b, int off, int len) {}
  };

  /** Called on the EDT. */
  interface Events {
    /** A content was held or refused. */
    void settled();

    /** A content {@code peer} announced is refused. */
    void refused(Peer peer, byte[] sha1, ContentCheck.Refusal refusal);
  }

  /**
   * The budget of a shared home, the host's and each guest's own for what it receives: contents are reserved, and
   * never given back but on refusal.
   */
  static final class Budget {
    long maxBytes = ContentCheck.MAX_SHARED_BYTES;
    int maxContents = ContentCheck.MAX_SHARED_CONTENTS;
    private long bytes;
    private int contents;

    /** Null once reserved, else the refusal. */
    ContentCheck.Refusal reserve(long size) {
      if (contents >= maxContents) {
        return new ContentCheck.Refusal(ContentCheck.Reason.BUDGET, null, contents + 1, maxContents, null);
      }
      if (bytes + size > maxBytes) {
        return new ContentCheck.Refusal(ContentCheck.Reason.BUDGET, null, bytes + size, maxBytes, null);
      }
      contents++;
      bytes += size;
      return null;
    }

    void release(long size) {
      contents--;
      bytes -= size;
    }
  }

  private final UserPreferences preferences;
  private final Executor edt;
  private final Events events;
  final Budget budget = new Budget();
  private final Map<String, SharedContent> held = new HashMap<>();
  private final Map<String, ContentCheck.Refusal> refused = new HashMap<>();
  /** Own contents being checked. */
  private final Set<String> checking = new HashSet<>();
  private final List<String> requests = new ArrayList<>();
  /** False only to stand for a participant modified not to check what it sends. */
  private final boolean checksOwn;

  Contents(UserPreferences preferences, Executor edt, boolean checksOwn, Events events) {
    this.preferences = preferences;
    this.edt = edt;
    this.checksOwn = checksOwn;
    this.events = events;
  }

  final class Peer {
    final Connection connection;
    /** Contents this peer announced or was announced. */
    private final Set<String> known = new HashSet<>();
    private final Map<String, Download> downloads = new ConcurrentHashMap<>();

    Peer(Connection connection) {
      this.connection = connection;
    }
  }

  /** SHA-1s, in hex, of the contents peers requested, in order. */
  List<String> requests() {
    return Collections.unmodifiableList(requests);
  }

  /** Holds the contents of a home opened to the network, already checked, in the budget unless from the catalog. */
  void holdOpened(Collection<SharedContent> contents) {
    for (SharedContent content : contents) {
      if (held.put(content.hex(), content) == null
          && fromCatalog(preferences, content.catalogId, content.sha1) == null) {
        budget.reserve(unit(content.content()).size());
      }
    }
  }

  /**
   * True if every content of {@code op}, a local change, is held, so that it may go; else checks off the EDT those
   * it doesn't know, and {@link Events#settled} follows each.
   */
  boolean ready(Op op) {
    boolean ready = true;
    for (SharedContent value : Op.contents(Collections.singletonList(op))) {
      String key = value.hex();
      if (held.containsKey(key)) {
        continue;
      }
      if (refused.containsKey(key)) {
        ready = false;
        continue;
      }
      if (!checksOwn || fromCatalog(preferences, value.catalogId, value.sha1) != null) {
        held.put(key, value);
        continue;
      }
      ready = false;
      if (checking.add(key)) {
        CHECKS.execute(() -> {
          ContentCheck.Refusal refusal = null;
          long size = 0;
          try {
            ContentUnit unit = ContentUnit.of(value.content());
            size = unit.size();
            try (InputStream in = new BufferedInputStream(unit.open(value.content()))) {
              refusal = ContentCheck.check(entries(in, unit.names, unit.sizes), unit.primary, NULL_OUTPUT);
            }
          } catch (IOException | UncheckedIOException e) {
            // Unreadable now: its upload will fail and end the link.
          }
          ContentCheck.Refusal checked = refusal;
          long checkedSize = size;
          edt.execute(() -> {
            checking.remove(key);
            ContentCheck.Refusal decided = checked == null ? budget.reserve(checkedSize) : checked;
            if (decided == null) {
              held.put(key, value);
            } else {
              refused.put(key, decided);
            }
            events.settled();
          });
        });
      }
    }
    return ready;
  }

  /** The operations of {@code ops} using a refused content. */
  List<Op> refusedOps(List<Op> ops) {
    List<Op> refusedOps = new ArrayList<>();
    for (Op op : ops) {
      if (refusal(op) != null) {
        refusedOps.add(op);
      }
    }
    return refusedOps;
  }

  /** The refusal of a content {@code op} uses, or null. */
  ContentCheck.Refusal refusal(Op op) {
    for (SharedContent value : Op.contents(Collections.singletonList(op))) {
      ContentCheck.Refusal refusal = refused.get(value.hex());
      if (refusal != null) {
        return refusal;
      }
    }
    return null;
  }

  /** Sends {@code frame}, carrying {@code ops}, after announcing the contents they use {@code peer} does not know. */
  void send(Peer peer, List<Op> ops, byte[] frame) {
    for (SharedContent value : Op.contents(ops)) {
      String key = value.hex();
      SharedContent content = held.computeIfAbsent(key, k -> value);
      if (peer.known.add(key)) {
        peer.connection.send(announcement(content));
      }
    }
    peer.connection.send(frame);
  }

  /**
   * True once every content {@code ops} use is held, and then set in them, or refused; false while one downloads
   * from {@code peer}.
   *
   * @throws IOException if one is neither held, refused nor announced by {@code peer}
   */
  boolean resolve(Peer peer, List<Op> ops) throws IOException {
    boolean resolved = true;
    for (SharedContent value : Op.contents(ops)) {
      String key = value.hex();
      SharedContent content = held.get(key);
      if (content != null) {
        value.resolve(content.content());
      } else if (peer.downloads.containsKey(key)) {
        resolved = false;
      } else if (!refused.containsKey(key)) {
        throw new IOException("Content never announced: " + key);
      }
    }
    return resolved;
  }

  void receiveAnnounce(Peer peer, DataInputStream in) throws IOException {
    byte[] sha1 = new byte[20];
    in.readFully(sha1);
    String catalogId = in.readBoolean() ? in.readUTF() : null;
    String primary = in.readUTF();
    int count = in.readInt();
    if (count < 0 || count > in.available()) {
      throw new IOException("Invalid entry count " + count);
    }
    List<String> names = new ArrayList<>();
    long[] sizes = new long[count];
    for (int i = 0; i < count; i++) {
      names.add(in.readUTF());
      sizes[i] = in.readLong();
      if (sizes[i] < 0) {
        throw new IOException("Invalid entry size " + sizes[i]);
      }
    }
    if (!names.contains(primary)) {
      throw new IOException("Primary entry missing: " + primary);
    }
    SharedContent announced = SharedContent.received(sha1);
    String key = announced.hex();
    peer.known.add(key);
    if (held.containsKey(key) || peer.downloads.containsKey(key)) {
      return;
    }
    ContentCheck.Refusal refusal = refused.get(key);
    Content local = fromCatalog(preferences, catalogId, sha1);
    if (refusal == null && local != null) {
      held.put(key, SharedContent.of(local, catalogId));
      return;
    }
    if (refusal == null) {
      refusal = ContentCheck.checkAnnounced(names, sizes);
    }
    Download download = refusal == null ? new Download(sha1, catalogId, primary, names, sizes) : null;
    if (refusal == null) {
      refusal = budget.reserve(download.total);
    }
    if (refusal != null) {
      refused.putIfAbsent(key, refusal);
    }
    if (refusal != null) {
      events.refused(peer, sha1, refusal);
    } else {
      peer.downloads.put(key, download);
      peer.connection.send(Protocol.frame(REQUEST, out -> out.write(sha1)));
    }
  }

  void receiveRequest(Peer peer, DataInputStream in) throws IOException {
    byte[] sha1 = new byte[20];
    in.readFully(sha1);
    String key = SharedContent.received(sha1).hex();
    SharedContent content = held.get(key);
    if (content == null || !peer.known.contains(key)) {
      throw new IOException("Request of a content never announced: " + key);
    }
    requests.add(key);
    peer.connection.upload(new Upload(content));
  }

  /** Gives back the budget of what was downloading from {@code peer}, whose link ended. */
  void closed(Peer peer) {
    for (String key : new ArrayList<>(peer.downloads.keySet())) {
      Download download = peer.downloads.remove(key);
      if (download != null) {
        budget.release(download.total);
      }
    }
  }

  /** Called on the reader thread of {@code peer}: writes to a file, then recreates and checks on {@link #CHECKS}. */
  void receiveChunk(Peer peer, DataInputStream in) throws IOException {
    byte[] sha1 = new byte[20];
    in.readFully(sha1);
    String key = SharedContent.received(sha1).hex();
    Download download = peer.downloads.get(key);
    if (download == null) {
      throw new IOException("Chunk of a content never requested: " + key);
    }
    if (!download.append(in)) {
      return;
    }
    CHECKS.execute(() -> {
      Content content;
      try {
        content = download.recreate();
      } catch (IOException | RuntimeException e) {
        peer.connection.close();
        return;
      }
      edt.execute(() -> {
        if (peer.downloads.remove(key) == null) {
          // Its link ended: what it got is dropped with it, and announced again on the next.
          return;
        }
        if (content == null) {
          refused.putIfAbsent(key, download.refusal);
          budget.release(download.total);
          events.refused(peer, sha1, download.refusal);
        } else if (held.putIfAbsent(key, SharedContent.of(content, download.catalogId)) != null) {
          budget.release(download.total);
        }
        events.settled();
      });
    });
  }

  static void writeRefusal(DataOutput out, byte[] sha1, ContentCheck.Refusal refusal) throws IOException {
    out.write(sha1);
    out.writeUTF(refusal.reason.name());
    writeNullable(out, refusal.entry);
    out.writeLong(refusal.measured);
    out.writeLong(refusal.limit);
    writeNullable(out, refusal.reference);
  }

  /** Reads what {@link #writeRefusal} wrote after the SHA-1. */
  static ContentCheck.Refusal readRefusal(DataInput in) throws IOException {
    ContentCheck.Reason reason;
    try {
      reason = ContentCheck.Reason.valueOf(in.readUTF());
    } catch (IllegalArgumentException e) {
      throw new IOException(e);
    }
    String entry = in.readBoolean() ? in.readUTF() : null;
    long measured = in.readLong();
    long limit = in.readLong();
    return new ContentCheck.Refusal(reason, entry, measured, limit, in.readBoolean() ? in.readUTF() : null);
  }

  /**
   * Checks every content of a home about to open to the network but those of the local catalog, in {@code budget},
   * and stops at the first refused one. Call off the EDT while the home can't change.
   *
   * @return the objects using the refused content, or nothing if all are accepted
   */
  static List<RefusedContent> checkHome(Map<SharedContent, List<Object>> contents, UserPreferences preferences,
      Budget budget, Opening.Progress progress) throws IOException {
    int done = 0;
    for (Map.Entry<SharedContent, List<Object>> entry : contents.entrySet()) {
      progress.checked(done++, contents.size());
      SharedContent value = entry.getKey();
      if (fromCatalog(preferences, value.catalogId, value.sha1) != null) {
        continue;
      }
      ContentUnit unit = ContentUnit.of(value.content());
      ContentCheck.Refusal refusal;
      try (InputStream in = new BufferedInputStream(unit.open(value.content()))) {
        refusal = ContentCheck.check(entries(in, unit.names, unit.sizes), unit.primary, NULL_OUTPUT);
      }
      if (refusal == null) {
        refusal = budget.reserve(unit.size());
      }
      if (refusal != null) {
        List<RefusedContent> refusals = new ArrayList<>();
        for (Object object : entry.getValue()) {
          refusals.add(new RefusedContent(object, refusal));
        }
        return refusals;
      }
    }
    progress.checked(contents.size(), contents.size());
    return Collections.emptyList();
  }

  private static void writeNullable(DataOutput out, String value) throws IOException {
    out.writeBoolean(value != null);
    if (value != null) {
      out.writeUTF(value);
    }
  }

  private static ContentUnit unit(Content content) {
    try {
      return ContentUnit.of(content);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /** The entries of a content, read one after the other from {@code in}. */
  private static List<ContentCheck.Entry> entries(InputStream in, List<String> names, long[] sizes) {
    List<ContentCheck.Entry> entries = new ArrayList<>();
    for (int i = 0; i < names.size(); i++) {
      entries.add(new ContentCheck.Entry(names.get(i), new Slice(in, sizes[i])));
    }
    return entries;
  }

  private static byte[] announcement(SharedContent content) {
    ContentUnit unit = unit(content.content());
    return Protocol.frame(ANNOUNCE, out -> {
      out.write(content.sha1);
      out.writeBoolean(content.catalogId != null);
      if (content.catalogId != null) {
        out.writeUTF(content.catalogId);
      }
      out.writeUTF(unit.primary);
      out.writeInt(unit.names.size());
      for (int i = 0; i < unit.names.size(); i++) {
        out.writeUTF(unit.names.get(i));
        out.writeLong(unit.sizes[i]);
      }
    });
  }

  /** The content of the local catalog item {@code catalogId} with this SHA-1, if any. */
  private static Content fromCatalog(UserPreferences preferences, String catalogId, byte[] sha1) {
    if (catalogId == null) {
      return null;
    }
    List<Content> candidates = new ArrayList<>();
    CatalogPieceOfFurniture piece = preferences.getFurnitureCatalog().getPieceOfFurnitureWithId(catalogId);
    if (piece != null) {
      candidates.addAll(Arrays.asList(piece.getModel(), piece.getIcon(), piece.getPlanIcon()));
    }
    for (TexturesCategory category : preferences.getTexturesCatalog().getCategories()) {
      for (CatalogTexture texture : category.getTextures()) {
        if (catalogId.equals(texture.getId())) {
          candidates.add(texture.getImage());
        }
      }
    }
    for (Content candidate : candidates) {
      try {
        if (candidate != null && Arrays.equals(ContentUnit.of(candidate).sha1, sha1)) {
          return candidate;
        }
      } catch (IOException e) {
        // An unreadable catalog item: the bytes are requested instead.
      }
    }
    return null;
  }

  /** The entries of a content, read in its zip as they are sent. */
  private static final class Upload implements Connection.Upload {
    private final SharedContent content;
    private InputStream in;
    private long remaining;
    private boolean started;

    Upload(SharedContent content) {
      this.content = content;
    }

    @Override
    public byte[] next() throws IOException {
      try {
        if (!started) {
          ContentUnit unit = ContentUnit.of(content.content());
          in = unit.open(content.content());
          remaining = unit.size();
        } else if (remaining == 0) {
          return null;
        }
        started = true;
        byte[] data = new byte[(int) Math.min(CHUNK_BYTES, remaining)];
        new DataInputStream(in).readFully(data);
        remaining -= data.length;
        return Protocol.frame(CHUNK, out -> {
          out.write(content.sha1);
          out.write(data);
        });
      } catch (UncheckedIOException e) {
        throw e.getCause();
      }
    }

    @Override
    public void close() throws IOException {
      if (in != null) {
        in.close();
      }
    }
  }

  /** The bytes of an announced content, written to a file as they arrive, then checked and recreated like an import. */
  private static final class Download {
    final byte[] sha1;
    final String catalogId;
    final String primary;
    final List<String> names;
    final long[] sizes;
    final long total;
    /** Set once {@link #recreate} refused the content. */
    ContentCheck.Refusal refusal;
    private long received;
    private boolean done;
    private File raw;
    private OutputStream out;

    Download(byte[] sha1, String catalogId, String primary, List<String> names, long[] sizes) {
      this.sha1 = sha1;
      this.catalogId = catalogId;
      this.primary = primary;
      this.names = names;
      this.sizes = sizes;
      long sum = 0;
      for (long size : sizes) {
        sum += size;
      }
      this.total = sum;
    }

    /** Appends a chunk; true once the last one is in. */
    boolean append(DataInputStream in) throws IOException {
      int length = in.available();
      if (done || received + length > total) {
        throw new IOException("More bytes than announced");
      }
      if (out == null) {
        raw = OperatingSystem.createTemporaryFile("received", ".bin");
        out = new BufferedOutputStream(new FileOutputStream(raw));
      }
      byte[] data = new byte[length];
      in.readFully(data);
      out.write(data);
      received += length;
      if (received < total) {
        return false;
      }
      done = true;
      out.close();
      return true;
    }

    /**
     * The content, rewritten by the check into a new zip; null if refused.
     *
     * @throws IOException if the bytes differ from the announced SHA-1
     */
    Content recreate() throws IOException {
      File zip = OperatingSystem.createTemporaryFile("received", ".zip");
      try (InputStream in = new BufferedInputStream(new FileInputStream(raw));
          OutputStream zipOut = new BufferedOutputStream(new FileOutputStream(zip))) {
        refusal = ContentCheck.check(entries(in, names, sizes), primary, zipOut);
      } finally {
        raw.delete();
      }
      if (refusal != null) {
        zip.delete();
        return null;
      }
      Content content = new TemporaryURLContent(new URL("jar:" + zip.toURI().toURL() + "!/"
          + URLEncoder.encode(primary, "UTF-8").replace("+", "%20").replace("%2F", "/")));
      if (!Arrays.equals(ContentUnit.of(content).sha1, sha1)) {
        throw new IOException("Received bytes differ from their SHA-1");
      }
      return content;
    }
  }

  /** The next {@code length} bytes of a stream shared by consecutive slices, which stays open. */
  private static final class Slice extends FilterInputStream {
    private long remaining;

    Slice(InputStream in, long length) {
      super(in);
      this.remaining = length;
    }

    @Override
    public int read() throws IOException {
      byte[] one = new byte[1];
      return read(one, 0, 1) == -1 ? -1 : one[0] & 0xFF;
    }

    @Override
    public int read(byte[] b, int off, int len) throws IOException {
      if (remaining == 0) {
        return -1;
      }
      int n = in.read(b, off, (int) Math.min(len, remaining));
      if (n == -1) {
        throw new IOException("Truncated entry");
      }
      remaining -= n;
      return n;
    }

    @Override
    public long skip(long n) throws IOException {
      long skipped = in.skip(Math.min(n, remaining));
      remaining -= skipped;
      return skipped;
    }

    @Override
    public int available() throws IOException {
      return (int) Math.min(in.available(), remaining);
    }

    @Override
    public void close() {}
  }
}
