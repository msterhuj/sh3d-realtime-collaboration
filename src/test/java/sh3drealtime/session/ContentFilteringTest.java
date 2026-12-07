package sh3drealtime.session;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static sh3drealtime.session.SessionHarness.CHAIR;

import com.eteks.sweethome3d.io.ContentDigestManager;
import com.eteks.sweethome3d.model.CatalogTexture;
import com.eteks.sweethome3d.model.Content;
import com.eteks.sweethome3d.model.HomePieceOfFurniture;
import com.eteks.sweethome3d.model.HomeTexture;
import com.eteks.sweethome3d.model.Level;
import com.eteks.sweethome3d.tools.TemporaryURLContent;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import sh3drealtime.content.ContentCheck;

class ContentFilteringTest {
  private static final int GROUND_COLOR = 0xA0A0A0;
  private static final Consumer<SessionHarness.Participant> NOT_CHECKING = guest -> guest.checksOwnContents = false;

  @Test
  void aGuestWithdrawsItsOwnFaultyAdditionAndSendsNothing() throws Exception {
    Content faulty = faulty("sofa.obj");
    try (SessionHarness session = withChair(1)) {
      SessionHarness.Participant guest = session.guest(1);
      String id = add(guest, guest.importedPiece(faulty, null));

      assertEquals(Arrays.asList("joined", "withdrawn DOCTYPE Imported"), guest.awaitEvents(2));
      session.awaitCalm();
      assertNowhere(session, id);
      assertAllEqual(session.fingerprints());
    }
  }

  @Test
  void aGuestTakesBackItsOwnChangeToAFaultyTexture() throws Exception {
    Content image = image("grass.png");
    Content faulty = faulty("grass.png");
    try (SessionHarness session = withGround(1, image)) {
      SessionHarness.Participant guest = session.guest(1);
      guest.edit(home -> home.getEnvironment().setGroundTexture(texture(faulty)));

      assertEquals(Arrays.asList("joined", "withdrawn DOCTYPE HomeEnvironment"), guest.awaitEvents(2));
      session.awaitCalm();
      assertGroundTexture(session, image);
    }
  }

  @Test
  void theHostWithdrawsItsOwnFaultyAdditionAndSendsNothing() throws Exception {
    Content faulty = faulty("sofa.obj");
    try (SessionHarness session = withChair(1)) {
      SessionHarness.Participant host = session.host();
      String id = add(host, host.importedPiece(faulty, null));

      assertEquals(Collections.singletonList("withdrawn DOCTYPE Imported"), host.awaitEvents(1));
      session.awaitCalm();
      assertNowhere(session, id);
      assertAllEqual(session.fingerprints());
    }
  }

  @Test
  void theHostRefusesTheCreationOfAGuestThatDoesNotCheck() throws Exception {
    Content faulty = faulty("sofa.obj");
    try (SessionHarness session = withChair(2, NOT_CHECKING)) {
      SessionHarness.Participant guest = session.guest(1);
      String id = add(guest, guest.importedPiece(faulty, null));

      assertEquals(Arrays.asList("joined", "withdrawn DOCTYPE Imported"), guest.awaitEvents(2));
      session.awaitCalm();
      assertNowhere(session, id);
      assertEquals(2, session.hostGuestCount(), "the guest stays connected");
      assertEquals(Collections.singletonList("joined"), session.guest(2).awaitEvents(1));
      assertAllEqual(session.fingerprints());
    }
  }

  @Test
  void theHostRefusesAGuestChangingATextureToAFaultyOne() throws Exception {
    Content image = image("grass.png");
    Content faulty = faulty("grass.png");
    try (SessionHarness session = SessionHarness.start(2, ground(image), NOT_CHECKING)) {
      SessionHarness.Participant guest = session.guest(1);
      guest.edit(home -> home.getEnvironment().setGroundTexture(texture(faulty)));

      assertEquals(Arrays.asList("joined", "withdrawn DOCTYPE HomeEnvironment"), guest.awaitEvents(2));
      session.awaitCalm();
      assertGroundTexture(session, image);
      assertEquals(Collections.singletonList("joined"), session.guest(2).awaitEvents(1));
    }
  }

  @Test
  void aGuestLeavesOnAFaultyContentFromAHostThatDoesNotCheck() throws Exception {
    Content faulty = faulty("sofa.obj");
    try (SessionHarness session =
        SessionHarness.start(0, host -> host.home.addPieceOfFurniture(host.importedPiece(faulty, null)))) {
      SessionHarness.Participant guest = session.join(SessionHarness.VERSION, "");

      assertEquals(Collections.singletonList("closed CONTENT_REFUSED"), guest.awaitEvents(1));
      assertEquals(0, (int) guest.call(home -> home.getFurniture().size()), "nothing refused is shown");
      long deadline = System.currentTimeMillis() + 5_000;
      while (session.hostGuestCount() > 0 && System.currentTimeMillis() < deadline) {
        Thread.sleep(20);
      }
      assertEquals(0, session.hostGuestCount(), "the guest said BYE");
    }
  }

  @Test
  void theHostRefusesWhatGoesBeyondTheBudgetOfTheSharedHome() throws Exception {
    Content first = ContentTransferTest.multiPartModel(1 << 10);
    Content second = ContentTransferTest.multiPartModel(2 << 10);
    try (SessionHarness session = withChair(1)) {
      session.limitBudget(session.host(), Long.MAX_VALUE, 1);
      SessionHarness.Participant guest = session.guest(1);
      String accepted = add(guest, guest.importedPiece(first, null));
      session.awaitCalm();
      String refused = add(guest, guest.importedPiece(second, null));

      assertEquals(Arrays.asList("joined", "withdrawn BUDGET Imported"), guest.awaitEvents(2));
      session.awaitCalm();
      for (SessionHarness.Participant participant : session.participants()) {
        assertNotNull(participant.piece(accepted), participant.name);
      }
      assertNowhere(session, refused);
      assertAllEqual(session.fingerprints());
    }
  }

  @Test
  void theHostRefusesAContentAnnouncedBeyondTheBoundsOfOneWithoutRequestingIt() throws Exception {
    List<String> names = new ArrayList<>();
    for (int i = 0; i < 257; i++) {
      names.add("part" + i + ".obj");
    }
    Content tooManyEntries = ContentTransferTest.zip(names);
    try (SessionHarness session = withChair(1, NOT_CHECKING)) {
      SessionHarness.Participant guest = session.guest(1);
      String refused = add(guest, guest.importedPiece(tooManyEntries, null));

      assertEquals(Arrays.asList("joined", "withdrawn ENTREES Imported"), guest.awaitEvents(2));
      session.awaitCalm();
      assertEquals(Collections.emptyList(), session.requests(guest), "requested of the guest");
      assertNowhere(session, refused);
    }
  }

  @Test
  void aGuestLeavesOnContentsFromAHostThatDoesNotCheckBeyondTheBudgetOfTheSharedHome() throws Exception {
    try (SessionHarness session = SessionHarness.start(1, host -> host.checksOwnContents = false)) {
      SessionHarness.Participant guest = session.guest(1);
      session.limitBudget(guest, Long.MAX_VALUE, 1);
      SessionHarness.Participant host = session.host();
      add(host, host.importedPiece(ContentTransferTest.multiPartModel(1 << 10), null));
      add(host, host.importedPiece(ContentTransferTest.multiPartModel(2 << 10), null));

      assertEquals(Arrays.asList("joined", "closed CONTENT_REFUSED"), guest.awaitEvents(2));
    }
  }

  @Test
  void aTransferCutByAReconnectionCountsOnceInTheBudget() throws Exception {
    Content model = ContentTransferTest.multiPartModel(1 << 10);
    try (SessionHarness session = SessionHarness.start(0, host -> {})) {
      SessionHarness.Participant guest = session.joinThroughLink();
      session.awaitCalm();
      session.limitBudget(session.host(), Long.MAX_VALUE, 1);

      // The host gets the announcement and reserves, but its request never reaches the guest.
      guest.link.carry(true, false);
      String id = add(guest, guest.importedPiece(model, null));
      Thread.sleep(3 * Protocol.FLUSH_MS);
      guest.link.down();
      guest.awaitEvents(2);
      guest.link.up();

      assertEquals(Arrays.asList("joined", "reconnecting LOST", "reconnected"), guest.awaitEvents(3));
      session.awaitCalm();
      assertArrayEquals(digest(model), digest(session.host().piece(id).getModel()));
      assertAllEqual(session.fingerprints());
    }
  }

  @Test
  void aHomeOpensOnlyOnceEachOfItsContentsIsAccepted() throws Exception {
    Content faulty = faulty("sofa.obj");
    try (SessionHarness session = SessionHarness.start(0, host -> {
      host.home.addPieceOfFurniture(host.newPiece(CHAIR));
      Level level = new Level("Attic", 250, 12, 250);
      host.home.addLevel(level);
      HomePieceOfFurniture piece = host.importedPiece(faulty, null);
      host.home.addPieceOfFurniture(piece);
      piece.setLevel(level);
    })) {
      SessionHarness.Participant host = session.host();
      Opening opening = host.call(home -> new Opening(home, host.preferences));
      List<String> progress = new ArrayList<>();

      List<RefusedContent> refused = opening.check((done, total) -> progress.add(done + "/" + total));

      assertEquals(1, refused.size());
      assertEquals(ContentCheck.Reason.DOCTYPE, refused.get(0).refusal.reason);
      assertEquals("Attic", ((HomePieceOfFurniture) refused.get(0).object).getLevel().getName());
      assertEquals(Arrays.asList("0/2", "1/2"), progress, "stops at the first refused content");

      host.edit(home -> home.deletePieceOfFurniture(home.getFurniture().get(1)));
      progress.clear();
      assertEquals(Collections.emptyList(), host.call(home -> new Opening(home, host.preferences)).check(
          (done, total) -> progress.add(done + "/" + total)));
      assertEquals(Arrays.asList("0/1", "1/1"), progress);
    }
  }

  @Test
  void aHomeBeyondTheBudgetDoesNotOpen() throws Exception {
    Content first = ContentTransferTest.multiPartModel(1 << 10);
    Content second = ContentTransferTest.multiPartModel(2 << 10);
    try (SessionHarness session = SessionHarness.start(0, host -> {
      host.home.addPieceOfFurniture(host.importedPiece(first, null));
      host.home.addPieceOfFurniture(host.importedPiece(second, null));
    })) {
      SessionHarness.Participant host = session.host();
      Opening opening = host.call(home -> new Opening(home, host.preferences));
      opening.budget.maxContents = 1;

      List<RefusedContent> refused = opening.check((done, total) -> {});

      assertEquals(1, refused.size());
      assertEquals(ContentCheck.Reason.BUDGET, refused.get(0).refusal.reason);
      assertEquals(2, refused.get(0).refusal.measured);
    }
  }

  @Test
  void aCheckLongerThanTheSilenceLimitKeepsTheLinkAlive() throws Exception {
    Content model = ContentTransferTest.multiPartModel(1 << 10);
    try (SessionHarness session = withChair(2, NOT_CHECKING)) {
      SessionHarness.Participant guest = session.guest(1);
      CountDownLatch release = blockChecks();
      String id;
      try {
        id = add(guest, guest.importedPiece(model, null));
        Thread.sleep(Connection.SILENCE_MS + 1_000);
        assertEquals(2, session.hostGuestCount());
      } finally {
        release.countDown();
      }

      session.awaitCalm();
      for (SessionHarness.Participant participant : session.participants()) {
        assertArrayEquals(digest(model), digest(participant.piece(id).getModel()), participant.name);
      }
      assertEquals(Collections.singletonList("joined"), guest.awaitEvents(1));
    }
  }

  @Test
  void aMoveKeepsGoingWhileAnotherContentIsChecked() throws Exception {
    Content model = ContentTransferTest.multiPartModel(1 << 10);
    try (SessionHarness session = withChair(1)) {
      SessionHarness.Participant guest = session.guest(1);
      String chair = guest.call(home -> home.getFurniture().get(0).getId());
      CountDownLatch release = blockChecks();
      String id;
      try {
        id = add(guest, guest.importedPiece(model, null));
        guest.edit(home -> home.getFurniture().get(0).setX(321));

        await(() -> session.host().piece(chair).getX() == 321);
        assertNull(session.host().piece(id), "waits for its check");
      } finally {
        release.countDown();
      }

      session.awaitCalm();
      assertArrayEquals(digest(model), digest(session.host().piece(id).getModel()));
      assertAllEqual(session.fingerprints());
    }
  }

  @Test
  void aChangeTakenBackGivesWayToTheOthersMadeDuringItsCheck() throws Exception {
    Content image = image("grass.png");
    Content faulty = faulty("grass.png");
    try (SessionHarness session = withGround(1, image)) {
      SessionHarness.Participant guest = session.guest(1);
      CountDownLatch release = blockChecks();
      try {
        guest.edit(home -> home.getEnvironment().setGroundTexture(texture(faulty)));
        long seq = session.hostSeq();
        session.host().edit(home -> home.getEnvironment().setGroundColor(0x123456));
        await(() -> guest.lastSeq() > seq);
      } finally {
        release.countDown();
      }

      assertEquals(Arrays.asList("joined", "withdrawn DOCTYPE HomeEnvironment"), guest.awaitEvents(2));
      session.awaitCalm();
      assertGroundTexture(session, image);
      assertGroundColor(session, 0x123456);
    }
  }

  @Test
  void aChangeAcceptedAfterItsCheckWinsOverTheOthersMadeDuringIt() throws Exception {
    Content image = image("grass.png");
    Content sand = file("sand.dat", new byte[] {7, 8, 9});
    try (SessionHarness session = withGround(1, image)) {
      SessionHarness.Participant guest = session.guest(1);
      CountDownLatch release = blockChecks();
      try {
        guest.edit(home -> home.getEnvironment().setGroundTexture(texture(sand)));
        long seq = session.hostSeq();
        session.host().edit(home -> home.getEnvironment().setGroundColor(0x123456));
        await(() -> guest.lastSeq() > seq);
      } finally {
        release.countDown();
      }

      session.awaitCalm();
      assertGroundTexture(session, sand);
      assertGroundColor(session, GROUND_COLOR);
    }
  }

  @Test
  void aGroupWaitsForTheCheckOfItsNewPiece() throws Exception {
    Content model = ContentTransferTest.multiPartModel(1 << 10);
    try (SessionHarness session = withChair(1)) {
      SessionHarness.Participant guest = session.guest(1);
      String chair = guest.call(home -> home.getFurniture().get(0).getId());
      HomePieceOfFurniture piece = guest.importedPiece(model, null);
      CountDownLatch release = blockChecks();
      try {
        guest.edit(home -> {
          home.addPieceOfFurniture(piece);
          FurnitureGroupTest.group(guest, home, chair, piece.getId());
        });
        guest.edit(home -> home.getEnvironment().setGroundColor(0x123456));

        await(() -> session.host().call(home -> home.getEnvironment().getGroundColor()) == 0x123456);
        assertEquals(chair, FurnitureGroupTest.structure(session.host()), "waits for its check");
      } finally {
        release.countDown();
      }

      session.awaitCalm();
      for (SessionHarness.Participant participant : session.participants()) {
        assertEquals("(" + chair + "," + piece.getId() + ")", FurnitureGroupTest.structure(participant));
      }
      assertAllEqual(session.fingerprints());
    }
  }

  @Test
  void aGroupLosesItsFaultyNewPieceAndKeepsTheOthers() throws Exception {
    Content faulty = faulty("sofa.obj");
    try (SessionHarness session = withChair(1)) {
      SessionHarness.Participant guest = session.guest(1);
      String chair = guest.call(home -> home.getFurniture().get(0).getId());
      HomePieceOfFurniture piece = guest.importedPiece(faulty, null);
      guest.edit(home -> {
        home.addPieceOfFurniture(piece);
        FurnitureGroupTest.group(guest, home, chair, piece.getId());
      });

      assertEquals(Arrays.asList("joined", "withdrawn DOCTYPE Imported"), guest.awaitEvents(2));
      session.awaitCalm();
      for (SessionHarness.Participant participant : session.participants()) {
        assertEquals("(" + chair + ")", FurnitureGroupTest.structure(participant));
      }
      assertAllEqual(session.fingerprints());
    }
  }

  /** Blocks {@link Contents#CHECKS}, where every content is checked, until the returned latch is released. */
  private static CountDownLatch blockChecks() throws InterruptedException {
    CountDownLatch checking = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    Contents.CHECKS.execute(() -> {
      checking.countDown();
      try {
        release.await();
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      }
    });
    checking.await();
    return release;
  }

  interface Condition {
    boolean holds() throws Exception;
  }

  private static void await(Condition condition) throws Exception {
    long deadline = System.currentTimeMillis() + 10_000;
    while (!condition.holds()) {
      if (System.currentTimeMillis() > deadline) {
        throw new AssertionError("condition never met");
      }
      Thread.sleep(20);
    }
  }

  private static SessionHarness withChair(int guests) throws Exception {
    return withChair(guests, guest -> {});
  }

  private static SessionHarness withChair(int guests, Consumer<SessionHarness.Participant> guestSetup)
      throws Exception {
    return SessionHarness.start(guests, host -> host.home.addPieceOfFurniture(host.newPiece(CHAIR)), guestSetup);
  }

  private static SessionHarness withGround(int guests, Content image) throws Exception {
    return SessionHarness.start(guests, ground(image));
  }

  private static Consumer<SessionHarness.Participant> ground(Content image) {
    return host -> {
      host.home.getEnvironment().setGroundColor(GROUND_COLOR);
      host.home.getEnvironment().setGroundTexture(texture(image));
    };
  }

  private static String add(SessionHarness.Participant participant, HomePieceOfFurniture piece) throws Exception {
    participant.edit(home -> home.addPieceOfFurniture(piece));
    return piece.getId();
  }

  /** A file whose text declares a DOCTYPE, which every participant refuses whatever its name. */
  private static Content faulty(String name) throws IOException {
    String doctype = "<?xml version=\"1.0\"?><!DOCTYPE x [<!ENTITY e \"e\">]><x/>";
    return file(name, doctype.getBytes(StandardCharsets.US_ASCII));
  }

  private static Content image(String name) throws IOException {
    return file(name, new byte[] {1, 2, 3});
  }

  private static Content file(String name, byte[] bytes) throws IOException {
    File file = new File(Files.createTempDirectory("content").toFile(), name);
    Files.write(file.toPath(), bytes);
    return new TemporaryURLContent(file.toURI().toURL());
  }

  private static HomeTexture texture(Content image) {
    return new HomeTexture(new CatalogTexture("Grass", image, 100, 100));
  }

  private static void assertGroundTexture(SessionHarness session, Content image) throws Exception {
    for (SessionHarness.Participant participant : session.participants()) {
      assertArrayEquals(digest(image),
          digest(participant.call(home -> home.getEnvironment().getGroundTexture().getImage())), participant.name);
    }
    assertAllEqual(session.fingerprints());
  }

  private static void assertGroundColor(SessionHarness session, int color) throws Exception {
    for (SessionHarness.Participant participant : session.participants()) {
      assertEquals(color, (int) participant.call(home -> home.getEnvironment().getGroundColor()), participant.name);
    }
  }

  private static void assertNowhere(SessionHarness session, String id) throws Exception {
    for (SessionHarness.Participant participant : session.participants()) {
      assertNull(participant.piece(id), participant.name);
    }
  }

  private static byte[] digest(Content content) {
    return ContentDigestManager.getInstance().getContentDigest(content);
  }

  private static void assertAllEqual(List<String> fingerprints) {
    assertEquals(Collections.nCopies(fingerprints.size(), fingerprints.get(0)), fingerprints);
  }
}
