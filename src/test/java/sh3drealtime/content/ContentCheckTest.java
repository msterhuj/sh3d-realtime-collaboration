package sh3drealtime.content;

import static java.nio.charset.StandardCharsets.ISO_8859_1;
import static java.nio.charset.StandardCharsets.US_ASCII;
import static java.nio.charset.StandardCharsets.UTF_16;
import static java.nio.charset.StandardCharsets.UTF_16BE;
import static java.nio.charset.StandardCharsets.UTF_16LE;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.JarURLConnection;
import java.net.URL;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;

import sh3drealtime.content.ContentCheck.Entry;
import sh3drealtime.content.ContentCheck.Reason;
import sh3drealtime.content.ContentCheck.Refusal;

class ContentCheckTest {

  @Test
  void acceptsModelAndRewritesItIntoNewZip() throws IOException {
    byte[] obj = "mtllib chair.mtl\nv 0 0 0\n".getBytes(UTF_8);
    byte[] mtl = "newmtl m\nmap_Kd -bm 1 wood.jpg\n".getBytes(UTF_8);
    ByteArrayOutputStream zip = new ByteArrayOutputStream();

    Refusal refusal = ContentCheck.check(
        entries("chair.obj", obj, "chair.mtl", mtl), "chair.obj", zip);

    assertNull(refusal);
    Map<String, byte[]> written = unzip(zip.toByteArray());
    assertEquals(2, written.size());
    assertArrayEquals(obj, written.get("chair.obj"));
    assertArrayEquals(mtl, written.get("chair.mtl"));
  }

  @Test
  void rewritesSingleFileModelIntoZipToo() throws IOException {
    byte[] obj = "v 0 0 0\n".getBytes(UTF_8);
    ByteArrayOutputStream zip = new ByteArrayOutputStream();

    assertNull(ContentCheck.check(entries("box.obj", obj), "box.obj", zip));
    assertArrayEquals(obj, unzip(zip.toByteArray()).get("box.obj"));
  }

  @Test
  void boundsDecompressedBytesOfWholeContent() throws IOException {
    long max = 64L << 20;
    assertNull(check(Arrays.asList(new Entry("a.obj", zeros(max - 10)), new Entry("b.bin", zeros(10))), "a.obj"));

    Refusal refusal = check(Arrays.asList(
        new Entry("a.obj", zeros(max - 10)), new Entry("b.bin", zeros(11)), new Entry("c.bin", zeros(100))), "a.obj");

    assertRefusal(refusal, Reason.SIZE, "b.bin", max + 101, max);
  }

  @Test
  void boundsAnAnnouncedContentBeforeItsBytesWithoutOverflowing() {
    long max = 64L << 20;
    assertNull(ContentCheck.checkAnnounced(Arrays.asList("a.obj", "b.bin"), new long[] {max - 10, 10}));
    assertRefusal(ContentCheck.checkAnnounced(Arrays.asList("a.obj", "b.bin", "c.bin"),
        new long[] {Long.MAX_VALUE, Long.MAX_VALUE, 1}), Reason.SIZE, "a.obj", Long.MAX_VALUE, max);
    List<String> names = new ArrayList<>();
    for (int i = 0; i < 257; i++) {
      names.add(String.valueOf(i));
    }
    assertRefusal(ContentCheck.checkAnnounced(names, new long[257]), Reason.ENTRIES, null, 257, 256);
    String name1025 = repeat("\u00e9", 512) + "a";
    assertRefusal(ContentCheck.checkAnnounced(Arrays.asList(name1025), new long[1]), Reason.NAME, name1025, 1025, 1024);
    assertRefusal(ContentCheck.checkAnnounced(Arrays.asList("a.obj", "a.obj"), new long[2]),
        Reason.NAME, "a.obj", -1, -1);
  }

  @Test
  void boundsEntryCount() throws IOException {
    assertNull(check(emptyEntries(256), "0"));
    assertRefusal(check(emptyEntries(257), "0"), Reason.ENTRIES, null, 257, 256);
  }

  @Test
  void boundsEntryNameInUtf8Bytes() throws IOException {
    String name1024 = repeat("\u00e9", 512);
    assertNull(check(entries(name1024, new byte[0]), name1024));

    String name1025 = name1024 + "a";
    assertRefusal(check(entries(name1025, new byte[0]), name1025), Reason.NAME, name1025, 1025, 1024);
  }

  @Test
  void refusesDuplicateEntryNames() throws IOException {
    assertRefusal(check(entries("a.obj", new byte[0], "a.obj", new byte[0]), "a.obj"),
        Reason.NAME, "a.obj", -1, -1);
  }

  @Test
  void boundsImagePixelsReadFromHeaderOfAnyEntry() throws IOException {
    assertNull(check(entries("m.obj", new byte[0], "tex.png", pngHeader(8192, 8192)), "m.obj"));
    assertRefusal(check(entries("m.obj", new byte[0], "tex.png", pngHeader(8192, 8193)), "m.obj"),
        Reason.PIXELS, "tex.png", 8192L * 8193, 1L << 26);
    assertRefusal(check(entries("wood.txt", jpeg(65000, 65000)), "wood.txt"),
        Reason.PIXELS, "wood.txt", 65000L * 65000, 1L << 26);
  }

  @Test
  void refusesImageWhoseHeaderCannotBeRead() throws IOException {
    byte[] truncated = Arrays.copyOf(pngHeader(16, 16), 12);
    assertRefusal(check(entries("icon.png", truncated), "icon.png"), Reason.UNREADABLE_IMAGE, "icon.png", -1, -1);
  }

  @Test
  void acceptsEntryThatNoImageReaderRecognizes() throws IOException {
    assertNull(check(entries("tex.png", "not an image".getBytes(UTF_8)), "tex.png"));
  }

  static final String DOCTYPE_DAE = "<?xml version='1.0'?>\n<!DOCTYPE c [<!ENTITY x SYSTEM 'file:/etc/passwd'>]>\n<c>&x;</c>";

  @Test
  void refusesDoctypeInPrimaryWhateverItsEncodingAndExtension() throws IOException {
    byte[][] encodings = {
        DOCTYPE_DAE.getBytes(UTF_8),
        concat(new byte[] {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF}, DOCTYPE_DAE.getBytes(UTF_8)),
        DOCTYPE_DAE.getBytes(UTF_16), // big endian with BOM
        concat(new byte[] {(byte) 0xFF, (byte) 0xFE}, DOCTYPE_DAE.getBytes(UTF_16LE)),
        DOCTYPE_DAE.getBytes(UTF_16LE),
    };
    for (byte[] dae : encodings) {
      assertRefusal(check(entries("model.obj", dae), "model.obj"), Reason.DOCTYPE, "model.obj", -1, -1);
    }
  }

  @Test
  void acceptsDoctypeTheJdkParserCannotDecode() throws IOException {
    // UTF-16 without BOM nor declaration: SH3D's parser stops at the first character, as ours does.
    byte[] dae = DOCTYPE_DAE.replace("<?xml version='1.0'?>\n", "").getBytes(UTF_16BE);
    assertNull(check(entries("model.dae", dae), "model.dae"));
  }

  @Test
  void ignoresDoctypeOutsidePrimary() throws IOException {
    assertNull(check(entries("m.obj", new byte[0], "readme.html", "<!DOCTYPE html><html/>".getBytes(UTF_8)), "m.obj"));
  }

  static final String[] ESCAPING = {
      "http://evil/x", "HTTP://evil/x", "https://evil/x", "ftp://evil/x", "url:http://evil/x",
      "file:/etc/passwd", "FILE:///etc/passwd", "file://evil/share/x", "jar:http://evil/x.zip!/a",
      "jar:file:/tmp/other.zip!/a", "jrt:/java.base", "mailto:a@b",
  };
  static final String[] CONFINED = {
      "tex.png", "sub/tex.png", "My%20Mat#1.mtl", "../../../etc/passwd", "/x.png", "//evil/share/x",
      "\\\\evil\\share\\x", "C:\\tex\\wood.jpg", "c:/tex/wood.jpg", "foo:bar", "x!/y.png", "#frag", "?q",
  };

  @Test
  void refusesObjMaterialLibrariesOutsideZipWhateverTheFormat() throws IOException {
    for (String ref : ESCAPING) {
      for (String obj : new String[] {"mtllib " + ref, "mtllib a.mtl\t" + ref, "v 1 2 3\r  MTLLIB a.mtl " + ref + " b"}) {
        assertRefusal(check(entries("m.obj", obj.getBytes(UTF_8)), "m.obj"), Reason.EXTERNAL_REFERENCE, "m.obj", ref);
      }
      byte[] dae = ("<?xml version='1.0'?>\n<COLLADA><!--\nmtllib " + ref + "\n--></COLLADA>").getBytes(UTF_8);
      assertRefusal(check(entries("model.dae", dae), "model.dae"), Reason.EXTERNAL_REFERENCE, "model.dae", ref);
    }
    for (String ref : CONFINED) {
      assertNull(check(entries("m.obj", ("mtllib " + ref + "\n").getBytes(UTF_8)), "m.obj"), ref);
    }
    assertNull(check(entries("m.obj", "mtllib My Mat.mtl\nxmtllib http://evil/x\n# mtllib\nhttp://evil/x".getBytes(UTF_8)), "m.obj"));
    assertNull(check(entries("m.obj", new byte[0], "notes.txt", "mtllib http://evil/x".getBytes(UTF_8)), "m.obj"));
  }

  @Test
  void refusesMtlTexturesOutsideZipInAnyEntry() throws IOException {
    for (String ref : ESCAPING) {
      byte[] mtl = ("newmtl m\nmap_Kd -bm 1 " + ref + "\n").getBytes(UTF_8);
      assertRefusal(check(entries("m.obj", "mtllib a.mtl".getBytes(UTF_8), "a.mtl", mtl), "m.obj"),
          Reason.EXTERNAL_REFERENCE, "a.mtl", ref);
      assertRefusal(check(entries("m.obj", new byte[0], "wood.jpg", mtl), "m.obj"),
          Reason.EXTERNAL_REFERENCE, "wood.jpg", ref);
    }
    for (String ref : CONFINED) {
      byte[] mtl = ("newmtl m\nmap_Kd -bm 1 " + ref + "\n").getBytes(UTF_8);
      assertNull(check(entries("m.obj", new byte[0], "a.mtl", mtl), "m.obj"), ref);
    }
  }

  @Test
  void refusesColladaImagesOutsideZip() throws IOException {
    for (String ref : ESCAPING) {
      for (String initFrom : new String[] {ref, "\n  " + ref + " "}) {
        byte[] dae = ("<?xml version='1.0'?>\n<COLLADA><library_images><image id='i'><init_from>" + initFrom
            + "</init_from></image></library_images><unclosed></COLLADA>").getBytes(UTF_8);
        assertRefusal(check(entries("model.obj", dae), "model.obj"), Reason.EXTERNAL_REFERENCE, "model.obj", ref);
      }
    }
    for (String ref : CONFINED) {
      byte[] dae = ("<COLLADA xmlns='http://www.collada.org/2005/11/COLLADASchema'><image id='i'><init_from>"
          + ref.replace("&", "&amp;") + "</init_from></image><a url='http://evil/x'/></COLLADA>").getBytes(UTF_8);
      assertNull(check(entries("model.dae", dae), "model.dae"), ref);
    }
  }

  @Test
  void refuses3dsTextureMapsOutsideZip() throws IOException {
    for (String ref : ESCAPING) {
      assertRefusal(check(entries("model.3ds", max3ds(ref)), "model.3ds"), Reason.EXTERNAL_REFERENCE, "model.3ds", ref);
    }
    for (String ref : CONFINED) {
      assertNull(check(entries("model.3ds", max3ds(ref)), "model.3ds"), ref);
    }
  }

  @Test
  void refusesAnyLightWaveScenePrimary() throws IOException {
    for (String lws : new String[] {"LWSC\n3\n", " \t\r\n\0LWSC", "LWSC"}) {
      assertRefusal(check(entries("model.obj", lws.getBytes(UTF_8)), "model.obj"), Reason.LWS, "model.obj", -1, -1);
    }
    assertNull(check(entries("model.obj", "xLWSC\n".getBytes(UTF_8)), "model.obj"));
    assertNull(check(entries("m.obj", new byte[0], "scene.lws", "LWSC\n".getBytes(UTF_8)), "m.obj"));
  }

  @Test
  void acceptsEveryModelOfDefaultCatalogue() throws IOException {
    URL catalogue = ContentCheckTest.class.getResource("/com/eteks/sweethome3d/io/DefaultFurnitureCatalog.properties");
    assertNotNull(catalogue, "SH3D jar on the test classpath");
    Properties properties = new Properties();
    try (InputStream in = catalogue.openStream()) {
      properties.load(in);
    }
    JarFile jar = ((JarURLConnection) catalogue.openConnection()).getJarFile();
    int models = 0;
    for (int i = 1; properties.containsKey("id#" + i); i++) {
      String model = properties.getProperty("model#" + i).substring(1);
      String dir = model.substring(0, model.lastIndexOf('/') + 1);
      List<Entry> entries = new ArrayList<>();
      // A multi-part resource travels with its whole folder, a single one alone.
      for (JarEntry e : Collections.list(jar.entries())) {
        if (e.getName().equals(model)
            || Boolean.parseBoolean(properties.getProperty("multiPartModel#" + i))
                && e.getName().startsWith(dir) && !e.isDirectory()) {
          entries.add(new Entry(e.getName().substring(dir.length()), jar.getInputStream(e)));
        }
      }
      assertNull(check(entries, model.substring(dir.length())), model);
      models++;
    }
    assertTrue(models >= 100, models + " models");
  }

  /** A 3DS fragment with a MATERIAL_MAPNAME chunk (0xA300, little endian) inside a MATERIAL_TEXMAP. */
  static byte[] max3ds(String mapName) {
    byte[] name = (mapName + "\0").getBytes(ISO_8859_1);
    return ByteBuffer.allocate(6 + 6 + 6 + name.length).order(ByteOrder.LITTLE_ENDIAN)
        .putShort((short) 0x4D4D).putInt(18 + name.length)
        .putShort((short) 0xA200).putInt(12 + name.length)
        .putShort((short) 0xA300).putInt(6 + name.length).put(name).array();
  }

  static void assertRefusal(Refusal refusal, Reason reason, String entry, String reference) {
    assertRefusal(refusal, reason, entry, -1, -1);
    assertEquals(reference, refusal.reference, "reference");
  }

  static Refusal check(List<Entry> entries, String primary) throws IOException {
    return ContentCheck.check(entries, primary, new ByteArrayOutputStream());
  }

  static void assertRefusal(Refusal refusal, Reason reason, String entry, long measured, long limit) {
    assertNotNull(refusal, "refusal");
    assertEquals(reason, refusal.reason, "reason");
    assertEquals(entry, refusal.entry, "entry");
    assertEquals(measured, refusal.measured, "measured");
    assertEquals(limit, refusal.limit, "limit");
  }

  static List<Entry> emptyEntries(int count) {
    List<Entry> entries = new ArrayList<>();
    for (int i = 0; i < count; i++) {
      entries.add(new Entry(String.valueOf(i), new ByteArrayInputStream(new byte[0])));
    }
    return entries;
  }

  static String repeat(String s, int count) {
    StringBuilder sb = new StringBuilder();
    for (int i = 0; i < count; i++) {
      sb.append(s);
    }
    return sb.toString();
  }

  static InputStream zeros(long size) {
    return new InputStream() {
      long left = size;

      @Override public int read() {
        return left-- > 0 ? 0 : -1;
      }

      @Override public int read(byte[] b, int off, int len) {
        if (left == 0) {
          return -1;
        }
        int n = (int) Math.min(len, left);
        Arrays.fill(b, off, off + n, (byte) 0);
        left -= n;
        return n;
      }
    };
  }

  /** A PNG cut after its IHDR chunk, enough for a reader to measure it. */
  static byte[] pngHeader(int width, int height) {
    ByteBuffer ihdr = ByteBuffer.allocate(17).put("IHDR".getBytes(US_ASCII))
        .putInt(width).putInt(height).put(new byte[] {8, 2, 0, 0, 0});
    CRC32 crc = new CRC32();
    crc.update(ihdr.array());
    return ByteBuffer.allocate(8 + 4 + 17 + 4)
        .put(new byte[] {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'})
        .putInt(13).put(ihdr.array()).putInt((int) crc.getValue()).array();
  }

  /** A real 16x16 JPEG whose SOF0 announces other dimensions. */
  static byte[] jpeg(int width, int height) throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    ImageIO.write(new BufferedImage(16, 16, BufferedImage.TYPE_INT_RGB), "jpg", out);
    byte[] jpeg = out.toByteArray();
    for (int i = 2; ; i += 2 + ((jpeg[i + 2] & 0xFF) << 8 | jpeg[i + 3] & 0xFF)) {
      if ((jpeg[i] & 0xFF) == 0xFF && (jpeg[i + 1] & 0xFF) == 0xC0) {
        ByteBuffer.wrap(jpeg, i + 5, 4).putShort((short) height).putShort((short) width);
        return jpeg;
      }
    }
  }

  static byte[] concat(byte[] a, byte[] b) {
    byte[] ab = Arrays.copyOf(a, a.length + b.length);
    System.arraycopy(b, 0, ab, a.length, b.length);
    return ab;
  }

  static List<Entry> entries(Object... nameThenBytes) {
    List<Entry> entries = new ArrayList<>();
    for (int i = 0; i < nameThenBytes.length; i += 2) {
      entries.add(new Entry((String) nameThenBytes[i],
          new ByteArrayInputStream((byte[]) nameThenBytes[i + 1])));
    }
    return entries;
  }

  static Map<String, byte[]> unzip(byte[] zip) throws IOException {
    Map<String, byte[]> entries = new LinkedHashMap<>();
    try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip))) {
      for (ZipEntry e; (e = in.getNextEntry()) != null; ) {
        entries.put(e.getName(), readAll(in));
      }
    }
    return entries;
  }

  static byte[] readAll(InputStream in) throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    byte[] buffer = new byte[8192];
    for (int n; (n = in.read(buffer)) != -1; ) {
      out.write(buffer, 0, n);
    }
    return out.toByteArray();
  }
}
