package sh3drealtime.session;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static sh3drealtime.session.SessionHarness.CHAIR;

import com.eteks.sweethome3d.model.HomePieceOfFurniture;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class ConnectionHealthTest {
  @Test
  void aSilentLinkIsDeadAfter15SecondsWhileAnIdleOneLives() throws Exception {
    try (SessionHarness session = SessionHarness.start(1, host -> {})) {
      SessionHarness.Participant idle = session.guest(1);
      SessionHarness.Participant cut = session.joinThroughLink();
      assertEquals(2, session.hostGuestCount());

      cut.link.carry(false, false);
      long start = System.nanoTime();
      assertEquals(Arrays.asList("joined", "closed LOST"), cut.awaitEvents(2));
      long elapsedMs = (System.nanoTime() - start) / 1_000_000;

      // Silence counts from the last frame received, at most a ping period before the link stopped.
      assertTrue(elapsedMs >= Connection.SILENCE_MS - Connection.PING_MS, elapsedMs + " ms");
      assertTrue(elapsedMs < Connection.SILENCE_MS + 1_000, elapsedMs + " ms");
      long deadline = System.currentTimeMillis() + 3_000;
      while (session.hostGuestCount() != 1 && System.currentTimeMillis() < deadline) {
        Thread.sleep(20);
      }
      assertEquals(1, session.hostGuestCount());
      assertEquals(Arrays.asList("joined"), idle.awaitEvents(1), "pings keep an idle link alive");
    }
  }

  @Test
  void aGuestThatCantKeepUpIsCutWithBye() throws Exception {
    try (SessionHarness session = SessionHarness.start(0, host -> {
      for (int i = 0; i < 3000; i++) {
        host.home.addPieceOfFurniture(host.newPiece(CHAIR));
      }
    })) {
      SessionHarness.Participant slow = session.joinThroughLink();
      session.awaitCalm();

      slow.link.carry(true, false);
      long deadline = System.currentTimeMillis() + 10_000;
      for (int step = 1; session.hostGuestCount() == 1; step++) {
        assertTrue(System.currentTimeMillis() < deadline, "never cut");
        float x = step;
        session.host().edit(home -> {
          for (HomePieceOfFurniture piece : home.getFurniture()) {
            piece.setX(x);
          }
        });
        Thread.sleep(Protocol.FLUSH_MS);
      }
      slow.link.carry(true, true);

      assertEquals(Arrays.asList("joined", "closed SLOW"), slow.awaitEvents(2));
    }
  }

  @Test
  void uploadedChunksDontCountAgainstTheWriteQueueBound() throws Exception {
    InetAddress loopback = InetAddress.getLoopbackAddress();
    try (ServerSocket server = new ServerSocket(0, 1, loopback);
        Socket client = new Socket(loopback, server.getLocalPort());
        Socket stalled = server.accept()) {
      Connection connection = new Connection(client, "test", Connection.MAX_FRAME);
      connection.start(new Connection.Handler() {
        @Override
        public void onFrame(byte[] frame) {}

        @Override
        public void onClosed(Bye reason) {}
      });
      byte[] chunk = new byte[64 << 10];
      AtomicInteger chunks = new AtomicInteger((int) (4 * Connection.QUEUE_LIMIT / chunk.length));
      connection.upload(new Connection.Upload() {
        @Override
        public byte[] next() {
          return chunks.getAndDecrement() > 0 ? chunk : null;
        }

        @Override
        public void close() {}
      });
      Thread.sleep(1_000);
      assertTrue(chunks.get() > 0, "the peer must stall the upload");

      // Exactly the bound in frames, then one byte past it: any chunk byte counted either way shows.
      byte[] frame = new byte[1 << 20];
      for (int i = 0; i < Connection.QUEUE_LIMIT / frame.length; i++) {
        connection.send(frame);
      }
      connection.send(new byte[1]);
      assertFalse(connection.isEnding(), "cut before the frames passed the bound");
      connection.send(new byte[1]);
      assertTrue(connection.isEnding(), "not cut once the frames passed the bound");
      connection.close();
    }
  }
}
