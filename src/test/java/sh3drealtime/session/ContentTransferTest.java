package sh3drealtime.session;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static sh3drealtime.session.SessionHarness.CHAIR;

import com.eteks.sweethome3d.io.ContentDigestManager;
import com.eteks.sweethome3d.io.HomeFileRecorder;
import com.eteks.sweethome3d.model.Content;
import com.eteks.sweethome3d.model.Home;
import com.eteks.sweethome3d.model.HomePieceOfFurniture;
import com.eteks.sweethome3d.tools.TemporaryURLContent;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;

class ContentTransferTest {
  @Test
  void aMultiPartModelImportedDuringAContinuousMoveReachesEveryone() throws Exception {
    try (SessionHarness session =
        SessionHarness.start(2, host -> host.home.addPieceOfFurniture(host.newPiece(CHAIR)))) {
      String moved = session.host().call(home -> home.getFurniture().get(0).getId());
      Content model = multiPartModel(4 << 20);
      Thread mover = new Thread(() -> {
        try {
          for (int x = 1; x <= 100; x++) {
            int value = x;
            session.guest(2).edit(home -> home.getFurniture().get(0).setX(value));
            Thread.sleep(5);
          }
        } catch (Exception e) {
          throw new IllegalStateException(e);
        }
      });
      mover.start();
      Thread.sleep(100);
      String imported = session.guest(1).call(home -> {
        HomePieceOfFurniture piece = session.guest(1).importedPiece(model, null);
        home.addPieceOfFurniture(piece);
        return piece.getId();
      });
      Thread.sleep(2 * Protocol.FLUSH_MS);
      session.guest(1).edit(home -> home.getFurniture().get(1).setX(33));
      mover.join();
      session.awaitCalm();

      for (SessionHarness.Participant participant : session.participants()) {
        assertEquals(100, participant.piece(moved).getX(), participant.name);
        assertEquals(33, participant.piece(imported).getX(),
            "a later move waits for the content at " + participant.name);
        Content received = participant.piece(imported).getModel();
        assertArrayEquals(digest(model), digest(received), participant.name);
        if (participant != session.guest(1)) {
          assertTrue(received instanceof TemporaryURLContent, "recreated like an import at " + participant.name);
        }
      }
      assertAllEqual(session.fingerprints());
    }
  }

  @Test
  void aGuestArrivingRequestsOnlyTheContentsItMisses() throws Exception {
    Content model = multiPartModel(1 << 10);
    Content otherChairModel = multiPartModel(2 << 10);
    Content icon = imageFile();
    try (SessionHarness session = SessionHarness.start(0, host -> {
      host.home.addPieceOfFurniture(host.newPiece(CHAIR));
      host.home.addPieceOfFurniture(host.importedPiece(model, icon));
      host.home.addPieceOfFurniture(host.importedPiece(model, icon));
      HomePieceOfFurniture modifiedChair = host.newPiece(CHAIR);
      modifiedChair.setModel(otherChairModel);
      host.home.addPieceOfFurniture(modifiedChair);
    })) {
      session.join();
      session.awaitCalm();

      assertEquals(sorted(hex(digest(model)), hex(digest(otherChairModel)), hex(digest(icon))),
          sorted(session.requests(session.host()).toArray(new String[0])));
      assertAllEqual(session.fingerprints());
    }
  }

  @Test
  void aGuestHomeSavedThenReadBackKeepsItsContents() throws Exception {
    Content model = multiPartModel(1 << 10);
    Content icon = imageFile();
    String[] id = new String[1];
    try (SessionHarness session = SessionHarness.start(1, host -> {
      HomePieceOfFurniture piece = host.importedPiece(model, icon);
      host.home.addPieceOfFurniture(piece);
      id[0] = piece.getId();
    })) {
      File saved = Files.createTempFile("guest", ".sh3d").toFile();
      HomeFileRecorder recorder = new HomeFileRecorder(0, false, session.guest(1).preferences, false, true, true);
      session.guest(1).edit(home -> {
        try {
          recorder.writeHome(home, saved.getPath());
        } catch (Exception e) {
          throw new IllegalStateException(e);
        }
      });

      Home reread = recorder.readHome(saved.getPath());
      HomePieceOfFurniture piece =
          reread.getFurniture().stream().filter(p -> p.getId().equals(id[0])).findFirst().get();
      assertArrayEquals(digest(model), digest(piece.getModel()));
      assertArrayEquals(digest(icon), digest(piece.getIcon()));
    }
  }

  /** An OBJ in a folder of an imported zip, with its MTL and a texture padded to {@code textureBytes}. */
  static Content multiPartModel(int textureBytes) throws IOException {
    File zip = Files.createTempFile("import", ".zip").toFile();
    byte[] texture = new byte[textureBytes];
    new Random(textureBytes).nextBytes(texture);
    try (ZipOutputStream out = new ZipOutputStream(new FileOutputStream(zip))) {
      put(out, "box/box.obj", "mtllib box.mtl\nv 0 0 0\nv 1 0 0\nv 0 1 0\nvt 0 0\nusemtl wood\nf 1/1 2/1 3/1\n"
          .getBytes(StandardCharsets.US_ASCII));
      put(out, "box/box.mtl", "newmtl wood\nmap_Kd wood.png\n".getBytes(StandardCharsets.US_ASCII));
      put(out, "box/wood.png", texture);
    }
    return new TemporaryURLContent(new java.net.URL("jar:" + zip.toURI().toURL() + "!/box/box.obj"));
  }

  /** A model of empty entries named {@code names}, the first its primary. */
  static Content zip(List<String> names) throws IOException {
    File zip = Files.createTempFile("import", ".zip").toFile();
    try (ZipOutputStream out = new ZipOutputStream(new FileOutputStream(zip))) {
      for (String name : names) {
        put(out, name, new byte[0]);
      }
    }
    return new TemporaryURLContent(new java.net.URL("jar:" + zip.toURI().toURL() + "!/" + names.get(0)));
  }

  private static Content imageFile() throws IOException {
    File file = Files.createTempFile("icon", ".png").toFile();
    byte[] bytes = new byte[300];
    new Random(300).nextBytes(bytes);
    Files.write(file.toPath(), bytes);
    return new TemporaryURLContent(file.toURI().toURL());
  }

  private static void put(ZipOutputStream out, String name, byte[] data) throws IOException {
    out.putNextEntry(new ZipEntry(name));
    out.write(data);
    out.closeEntry();
  }

  private static byte[] digest(Content content) {
    return ContentDigestManager.getInstance().getContentDigest(content);
  }

  private static String hex(byte[] bytes) {
    StringBuilder hex = new StringBuilder();
    for (byte b : bytes) {
      hex.append(String.format("%02x", b));
    }
    return hex.toString();
  }

  private static List<String> sorted(String... values) {
    return Arrays.stream(values).sorted().collect(Collectors.toList());
  }

  private static void assertAllEqual(List<String> fingerprints) {
    assertEquals(Collections.nCopies(fingerprints.size(), fingerprints.get(0)), fingerprints);
  }
}
