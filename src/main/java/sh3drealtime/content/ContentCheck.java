package sh3drealtime.content;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.MalformedURLException;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.MemoryCacheImageInputStream;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.parsers.SAXParser;
import javax.xml.parsers.SAXParserFactory;

import org.xml.sax.Attributes;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.ext.DefaultHandler2;

/**
 * Decides whether a content is safe to hand to SH3D, with fixed bounds so that every participant decides
 * alike. The bounds and rules follow docs/research/bornes-ressources.md, url-absolues-modeles.md and
 * xml-durcissement.md, and are tied to SH3D's loaders: reread them on each SH3D upgrade.
 */
public final class ContentCheck {

  /** Closed list of refusal codes, sent by name on the wire. {@link #BUDGET} is decided by the caller. */
  public enum Reason { SIZE, ENTRIES, NAME, PIXELS, UNREADABLE_IMAGE, DOCTYPE, EXTERNAL_REFERENCE, LWS, BUDGET }

  public static final class Entry {
    public final String name;
    public final InputStream data;

    public Entry(String name, InputStream data) {
      this.name = name;
      this.data = data;
    }
  }

  public static final class Refusal {
    public final Reason reason;
    /** Null when the reason concerns the whole content. */
    public final String entry;
    /** -1 when the reason has no measure. */
    public final long measured;
    public final long limit;
    /** The offending reference for {@link Reason#EXTERNAL_REFERENCE}, else null. */
    public final String reference;

    public Refusal(Reason reason, String entry, long measured, long limit, String reference) {
      this.reason = reason;
      this.entry = entry;
      this.measured = measured;
      this.limit = limit;
      this.reference = reference;
    }

    @Override
    public String toString() {
      return reason + " " + entry + " " + measured + "/" + limit + (reference != null ? " " + reference : "");
    }
  }

  public static final long MAX_BYTES = 64L << 20;
  public static final int MAX_ENTRIES = 256;
  public static final int MAX_NAME_BYTES = 1024;
  public static final long MAX_IMAGE_PIXELS = 1L << 26;
  /** Budget of a shared home, checked by the host for {@link Reason#BUDGET}. */
  public static final long MAX_SHARED_BYTES = 1L << 30;
  public static final int MAX_SHARED_CONTENTS = 4096;

  /**
   * Zip of the base URL references are resolved against. Relative references stay in a jar: base whatever
   * its path; an unguessable path makes absolute references to the real zip fail too.
   */
  private static final String ZIP = "file:/" + UUID.randomUUID() + "/content.zip!/";

  private ContentCheck() {
  }

  /**
   * Rewrites {@code entries} into a new zip written to {@code zip}, and checks them in one pass per entry.
   * Checking the bytes of the zip SH3D will read, rather than a zip received as is, leaves no room for a
   * zip whose local headers and central directory disagree.
   *
   * @param primary the entry SH3D loads as the model, or the single entry of an image
   * @param zip left unclosed; its bytes are meaningless after a refusal
   * @return null if accepted, else the first refusal met
   */
  public static Refusal check(List<Entry> entries, String primary, OutputStream zip) throws IOException {
    List<String> entryNames = new ArrayList<>();
    for (Entry entry : entries) {
      entryNames.add(entry.name);
    }
    Refusal named = checkNames(entryNames);
    if (named != null) {
      return named;
    }
    URL base = new URL("jar:" + ZIP + URLEncoder.encode(primary, "UTF-8").replace("+", "%20").replace("%2F", "/"));
    ZipOutputStream zipOut = new ZipOutputStream(zip);
    long total = 0;
    for (int i = 0; i < entries.size(); i++) {
      Entry entry = entries.get(i);
      Buffer data = new Buffer();
      total += copy(entry.data, data, MAX_BYTES - total + 1);
      if (total > MAX_BYTES) {
        total += drain(entry.data);
        for (Entry rest : entries.subList(i + 1, entries.size())) {
          total += drain(rest.data);
        }
        return new Refusal(Reason.SIZE, entry.name, total, MAX_BYTES, null);
      }
      zipOut.putNextEntry(new ZipEntry(entry.name));
      data.writeTo(zipOut);
      zipOut.closeEntry();
      Refusal refusal = checkEntry(entry.name, data.buf(), data.size(), entry.name.equals(primary), base);
      if (refusal != null) {
        return refusal;
      }
    }
    zipOut.finish();
    return null;
  }

  /**
   * Applies the union of the rules of SH3D's four loaders, which all try the primary entry in turn whatever
   * its name, open references as they read them, and read map_Kd in whichever entry mtllib names.
   */
  /** The refusal of a content announced with these entries and sizes, known before its bytes; null if none. */
  public static Refusal checkAnnounced(List<String> names, long[] sizes) {
    Refusal refusal = checkNames(names);
    if (refusal != null) {
      return refusal;
    }
    long total = 0;
    String crossing = null;
    for (int i = 0; i < sizes.length; i++) {
      total = sizes[i] > Long.MAX_VALUE - total ? Long.MAX_VALUE : total + sizes[i];
      if (crossing == null && total > MAX_BYTES) {
        crossing = names.get(i);
      }
    }
    return crossing == null ? null : new Refusal(Reason.SIZE, crossing, total, MAX_BYTES, null);
  }

  private static Refusal checkNames(List<String> names) {
    if (names.size() > MAX_ENTRIES) {
      return new Refusal(Reason.ENTRIES, null, names.size(), MAX_ENTRIES, null);
    }
    Set<String> distinct = new HashSet<>();
    for (String name : names) {
      int nameBytes = name.getBytes(StandardCharsets.UTF_8).length;
      if (nameBytes > MAX_NAME_BYTES) {
        return new Refusal(Reason.NAME, name, nameBytes, MAX_NAME_BYTES, null);
      }
      if (!distinct.add(name)) {
        return new Refusal(Reason.NAME, name, -1, -1, null);
      }
    }
    return null;
  }

  private static Refusal checkEntry(String name, byte[] data, int length, boolean primary, URL base) {
    Refusal refusal = null;
    if (primary) {
      refusal = isLightWaveScene(data, length) ? new Refusal(Reason.LWS, name, -1, -1, null) : null;
      if (refusal == null) {
        refusal = checkXml(name, new ByteArrayInputStream(data, 0, length), base);
      }
      if (refusal == null) {
        refusal = checkKeywordArguments(name, data, length, "mtllib", base);
      }
      if (refusal == null) {
        refusal = check3dsMapNames(name, data, length, base);
      }
    }
    if (refusal == null) {
      refusal = checkKeywordArguments(name, data, length, "map_Kd", base);
    }
    if (refusal == null) {
      refusal = checkImage(name, new ByteArrayInputStream(data, 0, length));
    }
    return refusal;
  }

  /**
   * Lw3dLoader's header test, whose tokenizer skips bytes 0 to ' '. Its references are raw disk paths and
   * concatenated URLs that no zip confines, so a scene is refused outright.
   */
  private static boolean isLightWaveScene(byte[] data, int length) {
    int i = 0;
    while (i < length && (data[i] & 0xFF) <= ' ') {
      i++;
    }
    return startsWithIgnoreCase(data, i, length, "lwsc");
  }

  /**
   * True unless the JDK resolves {@code reference} like the loaders do into the same zip, or fails to:
   * the loaders skip a malformed URL.
   */
  private static boolean escapes(URL base, String reference) {
    try {
      URL url = new URL(base, reference);
      return !("jar".equals(url.getProtocol()) && url.getFile().startsWith(ZIP));
    } catch (MalformedURLException ex) {
      return false;
    }
  }

  private static Refusal externalReference(String name, URL base, String reference, String resolved) {
    return escapes(base, resolved) ? new Refusal(Reason.EXTERNAL_REFERENCE, name, -1, -1, reference) : null;
  }

  /**
   * OBJLoader's mtllib and map_Kd: every word up to the end of line, after each occurrence of the keyword
   * anywhere, whatever its case. Words split as OBJLoader's tokenizer does in ISO-8859-1.
   */
  private static Refusal checkKeywordArguments(String name, byte[] data, int length, String keyword, URL base) {
    String key = keyword.toLowerCase(Locale.ROOT);
    for (int i = 0; i < length; i++) {
      if (!startsWithIgnoreCase(data, i, length, key)
          || i > 0 && isWordByte(data[i - 1])
          || i + key.length() < length && isWordByte(data[i + key.length()])) {
        continue;
      }
      int j = i + key.length();
      while (j < length && data[j] != '\n' && data[j] != '\r') {
        int start = j;
        while (j < length && isWordByte(data[j])) {
          j++;
        }
        if (j > start) {
          String word = new String(data, start, j - start, StandardCharsets.ISO_8859_1);
          Refusal refusal = externalReference(name, base, word, word.replace("%", "%25").replace("#", "%23"));
          if (refusal != null) {
            return refusal;
          }
        } else {
          j++;
        }
      }
      i = j;
    }
    return null;
  }

  private static boolean startsWithIgnoreCase(byte[] data, int offset, int length, String lowerCaseKey) {
    if (offset + lowerCaseKey.length() > length) {
      return false;
    }
    for (int k = 0; k < lowerCaseKey.length(); k++) {
      int b = data[offset + k];
      if ((b >= 'A' && b <= 'Z' ? b + ('a' - 'A') : b) != lowerCaseKey.charAt(k)) {
        return false;
      }
    }
    return true;
  }

  private static boolean isWordByte(byte b) {
    return b >= '!' && b <= '~' || (b & 0x80) != 0;
  }

  /**
   * Max3DSLoader's MATERIAL_MAPNAME chunks: the zero-terminated ISO-8859-1 string 6 bytes after any
   * little-endian 0xA300 id, a superset of the chunks the loader reaches.
   */
  private static Refusal check3dsMapNames(String name, byte[] data, int length, URL base) {
    for (int i = 0; i + 6 < length; i++) {
      if (data[i] != 0 || data[i + 1] != (byte) 0xA3) {
        continue;
      }
      int end = i + 6;
      while (end < length && data[end] != 0) {
        end++;
      }
      if (end > i + 6) {
        String mapName = new String(data, i + 6, end - i - 6, StandardCharsets.ISO_8859_1);
        Refusal refusal = externalReference(name, base, mapName, mapName.replace("%", "%25").replace("#", "%23"));
        if (refusal != null) {
          return refusal;
        }
      }
    }
    return null;
  }

  /**
   * Parses with the same JDK parser and decoding as SH3D's {@code DAELoader}, which every model reaches
   * whatever its name, and checks init_from texts as DAELoader accumulates them. A parse that fails is
   * judged on what it saw: DAELoader stops at the same place.
   */
  private static Refusal checkXml(String name, InputStream data, URL base) {
    DefaultHandler2 handler = new DefaultHandler2() {
      final StringBuilder text = new StringBuilder();

      @Override
      public void startElement(String uri, String localName, String qName, Attributes attributes) {
        text.setLength(0);
      }

      @Override
      public void characters(char[] ch, int start, int length) {
        text.append(ch, start, length);
      }

      @Override
      public void endElement(String uri, String localName, String qName) throws SAXException {
        if ("init_from".equals(qName)) {
          String reference = text.toString().trim();
          Refusal refusal = externalReference(name, base, reference, reference.replace("#", "%23"));
          if (refusal != null) {
            throw new Found(refusal);
          }
        }
      }

      @Override
      public void startDTD(String root, String publicId, String systemId) throws SAXException {
        throw new Found(new Refusal(Reason.DOCTYPE, name, -1, -1, null));
      }

      @Override
      public InputSource resolveEntity(String entity, String publicId, String baseURI, String systemId)
          throws SAXException {
        throw new Found(new Refusal(Reason.DOCTYPE, name, -1, -1, null));
      }
    };
    try {
      SAXParser parser = SAXParserFactory.newInstance().newSAXParser();
      parser.setProperty("http://xml.org/sax/properties/lexical-handler", handler);
      parser.parse(data, handler);
      return null;
    } catch (Found found) {
      return found.refusal;
    } catch (SAXException | IOException ex) {
      return null;
    } catch (ParserConfigurationException ex) {
      throw new IllegalStateException(ex);
    }
  }

  @SuppressWarnings("serial")
  private static final class Found extends SAXException {
    final transient Refusal refusal;

    Found(Refusal refusal) {
      this.refusal = refusal;
    }
  }

  /** Measures the image the way {@code ImageIO.read} would pick its reader, without decoding it. */
  private static Refusal checkImage(String name, InputStream data) {
    // MemoryCacheImageInputStream rather than ImageIO.createImageInputStream, which may cache to disk.
    ImageInputStream in = new MemoryCacheImageInputStream(data);
    ImageReader reader;
    try {
      Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
      if (!readers.hasNext()) {
        return null;
      }
      reader = readers.next();
    } catch (RuntimeException ex) {
      return new Refusal(Reason.UNREADABLE_IMAGE, name, -1, -1, null);
    }
    try {
      reader.setInput(in, true, true);
      long pixels = (long) reader.getWidth(0) * reader.getHeight(0);
      return pixels > MAX_IMAGE_PIXELS ? new Refusal(Reason.PIXELS, name, pixels, MAX_IMAGE_PIXELS, null) : null;
    } catch (IOException | RuntimeException ex) {
      return new Refusal(Reason.UNREADABLE_IMAGE, name, -1, -1, null);
    } finally {
      reader.dispose();
    }
  }

  /** Copies until the end of {@code in} or until {@code max} bytes are copied, and returns the count. */
  private static long copy(InputStream in, OutputStream out, long max) throws IOException {
    byte[] buffer = new byte[8192];
    long count = 0;
    for (int n; count < max && (n = in.read(buffer, 0, (int) Math.min(buffer.length, max - count))) != -1; ) {
      out.write(buffer, 0, n);
      count += n;
    }
    return count;
  }

  private static long drain(InputStream in) throws IOException {
    byte[] buffer = new byte[8192];
    long count = 0;
    for (int n; (n = in.read(buffer)) != -1; ) {
      count += n;
    }
    return count;
  }

  // ponytail: one whole entry in memory (up to 64 MiB, twice that while growing); back it with a temp file
  // if 640 MiB heaps (Windows 32 bits) suffer.
  private static final class Buffer extends ByteArrayOutputStream {
    byte[] buf() {
      return buf;
    }
  }
}
