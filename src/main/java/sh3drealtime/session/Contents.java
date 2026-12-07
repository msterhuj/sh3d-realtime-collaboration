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
import java.io.DataInputStream;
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
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import sh3drealtime.content.ContentCheck;
import sh3drealtime.content.ContentUnit;
import sh3drealtime.content.SharedContent;
import sh3drealtime.sync.Op;

/**
 * The contents of one participant's session (spec module 8): those it holds, by SHA-1, and per peer, what the peer
 * knows of and what is downloading from it. Confined to the EDT, except {@link #receiveChunk}, called on the peer's
 * reader thread.
 */
final class Contents {
  private static final int CHUNK_BYTES = 32 << 10;

  private final UserPreferences preferences;
  private final Executor edt;
  private final Runnable received;
  private final Map<String, SharedContent> held = new HashMap<>();
  private final List<String> requests = new ArrayList<>();

  /** @param received called on the EDT each time a downloaded content is held */
  Contents(UserPreferences preferences, Executor edt, Runnable received) {
    this.preferences = preferences;
    this.edt = edt;
    this.received = received;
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
   * True once every content {@code ops} use is held, and then set in them; false while one downloads from
   * {@code peer}.
   *
   * @throws IOException if one is neither held nor announced by {@code peer}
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
      } else {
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
    Content local = fromCatalog(catalogId, sha1);
    if (local != null) {
      held.put(key, SharedContent.of(local, catalogId));
    } else {
      peer.downloads.put(key, new Download(sha1, catalogId, primary, names, sizes));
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

  /** Called on the reader thread of {@code peer}: writes and recreates off the EDT. */
  void receiveChunk(Peer peer, DataInputStream in) throws IOException {
    byte[] sha1 = new byte[20];
    in.readFully(sha1);
    String key = SharedContent.received(sha1).hex();
    Download download = peer.downloads.get(key);
    if (download == null) {
      throw new IOException("Chunk of a content never requested: " + key);
    }
    Content content = download.append(in);
    if (content != null) {
      edt.execute(() -> {
        held.putIfAbsent(key, SharedContent.of(content, download.catalogId));
        peer.downloads.remove(key);
        received.run();
      });
    }
  }

  private static byte[] announcement(SharedContent content) {
    try {
      ContentUnit unit = ContentUnit.of(content.content());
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
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /** The content of the local catalog item {@code catalogId} with this SHA-1, if any. */
  private Content fromCatalog(String catalogId, byte[] sha1) {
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

  /** The bytes of an announced content, written to a file as they arrive, then recreated like an import. */
  private static final class Download {
    final byte[] sha1;
    final String catalogId;
    final String primary;
    final List<String> names;
    final long[] sizes;
    private final long total;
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

    /** Appends a chunk; returns the recreated content once the last one is in, else null. */
    Content append(DataInputStream in) throws IOException {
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
        return null;
      }
      done = true;
      out.close();
      try {
        return recreate();
      } finally {
        raw.delete();
      }
    }

    private Content recreate() throws IOException {
      File zip = OperatingSystem.createTemporaryFile("received", ".zip");
      try (InputStream in = new BufferedInputStream(new FileInputStream(raw));
          OutputStream zipOut = new BufferedOutputStream(new FileOutputStream(zip))) {
        List<ContentCheck.Entry> entries = new ArrayList<>();
        for (int i = 0; i < names.size(); i++) {
          entries.add(new ContentCheck.Entry(names.get(i), new Slice(in, sizes[i])));
        }
        writeZip(entries, zipOut);
      }
      Content content = new TemporaryURLContent(new URL("jar:" + zip.toURI().toURL() + "!/"
          + URLEncoder.encode(primary, "UTF-8").replace("+", "%20").replace("%2F", "/")));
      if (!Arrays.equals(ContentUnit.of(content).sha1, sha1)) {
        throw new IOException("Received bytes differ from their SHA-1");
      }
      return content;
    }

    private static void writeZip(List<ContentCheck.Entry> entries, OutputStream out) throws IOException {
      ZipOutputStream zip = new ZipOutputStream(out);
      byte[] buffer = new byte[8192];
      for (ContentCheck.Entry entry : entries) {
        zip.putNextEntry(new ZipEntry(entry.name));
        for (int n; (n = entry.data.read(buffer)) != -1; ) {
          zip.write(buffer, 0, n);
        }
        zip.closeEntry();
      }
      zip.finish();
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
