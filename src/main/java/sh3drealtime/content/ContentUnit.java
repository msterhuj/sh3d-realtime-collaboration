package sh3drealtime.content;

import com.eteks.sweethome3d.model.Content;
import com.eteks.sweethome3d.tools.ResourceURLContent;
import com.eteks.sweethome3d.tools.SimpleURLContent;
import com.eteks.sweethome3d.tools.URLContent;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.SequenceInputStream;
import java.io.UncheckedIOException;
import java.net.URISyntaxException;
import java.net.URL;
import java.net.URLDecoder;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * A content as SH3D records it in a .sh3d: the entries {@code DefaultHomeOutputStream.writeHome} writes for it,
 * and the SHA-1 {@code ContentDigestManager} gives it, recomputed with the guaranteed API only
 * (docs/research/sh3d-contenus.md §2-4). Tied to SH3D's io package: reread it on each SH3D upgrade.
 */
public final class ContentUnit {
  private static final Map<Content, ContentUnit> CACHE = new WeakHashMap<>();
  private static final String HOME_URL_CONTENT = "com.eteks.sweethome3d.io.HomeURLContent";

  public final byte[] sha1;
  /** The entry SH3D loads, among {@link #names}. */
  public final String primary;
  /** Entry names relative to the unit, sorted, directories left out. */
  public final List<String> names;
  public final long[] sizes;
  /** The zip holding the entries under {@link #prefix}, or null for a single stream. */
  private final File zip;
  private final String prefix;

  private ContentUnit(byte[] sha1, String primary, List<String> names, long[] sizes, File zip, String prefix) {
    this.sha1 = sha1;
    this.primary = primary;
    this.names = Collections.unmodifiableList(names);
    this.sizes = sizes;
    this.zip = zip;
    this.prefix = prefix;
  }

  /** Reads the unit of {@code content} once, then answers from a cache keyed like SH3D's, by URL. */
  public static ContentUnit of(Content content) throws IOException {
    synchronized (CACHE) {
      ContentUnit unit = CACHE.get(content);
      if (unit != null) {
        return unit;
      }
    }
    ContentUnit unit = read(content);
    synchronized (CACHE) {
      CACHE.put(content, unit);
    }
    return unit;
  }

  public long size() {
    long size = 0;
    for (long entrySize : sizes) {
      size += entrySize;
    }
    return size;
  }

  /** The bytes of the entries of {@code content}, whose unit this is, one after the other. */
  public InputStream open(Content content) throws IOException {
    if (zip == null) {
      return content.openStream();
    }
    ZipFile zipFile = new ZipFile(zip);
    Iterator<String> remaining = names.iterator();
    return new SequenceInputStream(new Enumeration<InputStream>() {
      @Override
      public boolean hasMoreElements() {
        return remaining.hasNext();
      }

      @Override
      public InputStream nextElement() {
        String name = prefix + remaining.next();
        try {
          ZipEntry entry = zipFile.getEntry(name);
          if (entry == null) {
            throw new IOException("Entry gone: " + name);
          }
          return zipFile.getInputStream(entry);
        } catch (IOException e) {
          throw new UncheckedIOException(e);
        }
      }
    }) {
      @Override
      public void close() throws IOException {
        zipFile.close();
      }
    };
  }

  /** Like SH3D, which leaves licenses out of a digest. */
  private static boolean isSignificant(String name) {
    String upperCase = name.toUpperCase(Locale.ROOT);
    return !upperCase.equals("LICENSE.TXT") && !upperCase.endsWith("/LICENSE.TXT");
  }

  private static ContentUnit read(Content content) throws IOException {
    MessageDigest digest = sha1();
    if (content instanceof URLContent && ((URLContent) content).isJAREntry()
        && !(content instanceof SimpleURLContent)) {
      URLContent urlContent = (URLContent) content;
      String entry = decode(urlContent.getJAREntryName());
      String prefix = null;
      if (content instanceof ResourceURLContent) {
        if (((ResourceURLContent) content).isMultiPartResource() && entry.lastIndexOf('/') >= 0) {
          prefix = entry.substring(0, entry.lastIndexOf('/') + 1);
        }
      } else if (content.getClass().getName().equals(HOME_URL_CONTENT)) {
        if (entry.indexOf('/') >= 0) {
          prefix = entry.substring(0, entry.indexOf('/') + 1);
        }
      } else {
        prefix = "";
      }
      if (prefix != null) {
        return readZip(file(urlContent.getJAREntryURL()), prefix, entry.substring(prefix.length()), digest);
      }
    }
    long size;
    try (InputStream in = content.openStream()) {
      size = update(digest, in, true);
    }
    String name = content instanceof URLContent ? lastSegment((URLContent) content) : "";
    if (name.isEmpty() || !isSignificant(name)) {
      name = "content";
    }
    return new ContentUnit(digest.digest(), name, Collections.singletonList(name), new long[] {size}, null, null);
  }

  private static ContentUnit readZip(File file, String prefix, String primary, MessageDigest digest)
      throws IOException {
    try (ZipFile zipFile = new ZipFile(file)) {
      List<String> names = new ArrayList<>();
      for (Enumeration<? extends ZipEntry> entries = zipFile.entries(); entries.hasMoreElements(); ) {
        ZipEntry entry = entries.nextElement();
        if (entry.getName().startsWith(prefix) && !entry.isDirectory()) {
          names.add(entry.getName().substring(prefix.length()));
        }
      }
      Collections.sort(names);
      long[] sizes = new long[names.size()];
      for (int i = 0; i < sizes.length; i++) {
        try (InputStream in = zipFile.getInputStream(zipFile.getEntry(prefix + names.get(i)))) {
          sizes[i] = update(digest, in, isSignificant(names.get(i)));
        }
      }
      return new ContentUnit(digest.digest(), primary, names, sizes, file, prefix);
    }
  }

  private static long update(MessageDigest digest, InputStream in, boolean significant) throws IOException {
    byte[] buffer = new byte[8192];
    long size = 0;
    for (int n; (n = in.read(buffer)) != -1; ) {
      if (significant) {
        digest.update(buffer, 0, n);
      }
      size += n;
    }
    return size;
  }

  // ponytail: zips other than local files (none in SH3D today) are not shared; read them like ContentDigestManager
  // does, through a ZipInputStream, if one shows up.
  private static File file(URL zip) throws IOException {
    try {
      if (!"file".equals(zip.getProtocol())) {
        throw new IOException("Not a local zip: " + zip);
      }
      return new File(zip.toURI());
    } catch (URISyntaxException e) {
      throw new IOException(e);
    }
  }

  private static String lastSegment(URLContent content) throws IOException {
    String path = content.isJAREntry() ? content.getJAREntryName() : content.getURL().getPath();
    return path == null ? "" : decode(path.substring(path.lastIndexOf('/') + 1));
  }

  /** Decodes like a URI path: a raw '+' stays a '+'. */
  private static String decode(String name) throws IOException {
    return URLDecoder.decode(name.replace("+", "%2B"), "UTF-8");
  }

  private static MessageDigest sha1() {
    try {
      return MessageDigest.getInstance("SHA-1");
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }
}
