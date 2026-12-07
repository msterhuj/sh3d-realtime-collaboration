package sh3drealtime.content;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.eteks.sweethome3d.io.ContentDigestManager;
import com.eteks.sweethome3d.io.DefaultFurnitureCatalog;
import com.eteks.sweethome3d.model.Content;
import com.eteks.sweethome3d.tools.ResourceURLContent;
import com.eteks.sweethome3d.tools.TemporaryURLContent;
import com.eteks.sweethome3d.tools.URLContent;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;

/** The identity of a content is SH3D's own digest, recomputed without SH3D's io package. */
class ContentUnitTest {
  @Test
  void aMultiPartCatalogModelIsItsFolder() throws Exception {
    Content model = new ResourceURLContent(DefaultFurnitureCatalog.class,
        "/com/eteks/sweethome3d/io/resources/texturableBox/texturableBox.obj", true);
    ContentUnit unit = ContentUnit.of(model);

    assertArrayEquals(sh3dDigest(model), unit.sha1);
    assertEquals("texturableBox.obj", unit.primary);
    assertTrue(unit.names.size() > 1, unit.names.toString());
  }

  @Test
  void aSingleFileIsItsStream() throws Exception {
    Content icon = new ResourceURLContent(DefaultFurnitureCatalog.class, "/com/eteks/sweethome3d/io/resources/box.png");
    ContentUnit unit = ContentUnit.of(icon);

    assertArrayEquals(sh3dDigest(icon), unit.sha1);
    assertEquals(Arrays.asList("box.png"), unit.names);
  }

  @Test
  void anImportedZipIsTheWholeZipSortedWithItsLicenseOutOfTheDigest() throws Exception {
    File zip = Files.createTempFile("import", ".zip").toFile();
    try (ZipOutputStream out = new ZipOutputStream(new FileOutputStream(zip))) {
      put(out, "model/b.mtl", "newmtl m\n");
      put(out, "LICENSE.TXT", "free");
      put(out, "model/a.obj", "mtllib b.mtl\nv 0 0 0\n");
      put(out, "model/sub/LICENSE.txt", "free too");
    }
    Content model = new TemporaryURLContent(new URL("jar:" + zip.toURI().toURL() + "!/model/a.obj"));
    ContentUnit unit = ContentUnit.of(model);

    assertArrayEquals(sh3dDigest(model), unit.sha1);
    assertEquals("model/a.obj", unit.primary);
    assertEquals(Arrays.asList("LICENSE.TXT", "model/a.obj", "model/b.mtl", "model/sub/LICENSE.txt"), unit.names);
    assertEquals(4, unit.sizes[0]);
  }

  @Test
  void aPlainFileIsItsStream() throws Exception {
    File file = Files.createTempFile("texture", ".png").toFile();
    Files.write(file.toPath(), "not really an image".getBytes(StandardCharsets.US_ASCII));
    Content texture = new URLContent(file.toURI().toURL());

    assertArrayEquals(sh3dDigest(texture), ContentUnit.of(texture).sha1);
  }

  private static byte[] sh3dDigest(Content content) {
    return ContentDigestManager.getInstance().getContentDigest(content);
  }

  private static void put(ZipOutputStream out, String name, String data) throws IOException {
    out.putNextEntry(new ZipEntry(name));
    out.write(data.getBytes(StandardCharsets.US_ASCII));
    out.closeEntry();
  }
}
