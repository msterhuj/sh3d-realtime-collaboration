package sh3drealtime.session;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static sh3drealtime.session.SessionHarness.CHAIR;

import com.eteks.sweethome3d.model.Home;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.Socket;
import java.util.Arrays;
import java.util.Collections;
import org.junit.jupiter.api.Test;

class HandshakeTest {
  @Test
  void aGuestWithTheRightPasswordJoins() throws Exception {
    try (SessionHarness session = SessionHarness.withPassword("s3cret")) {
      session.host().edit(home -> home.addPieceOfFurniture(session.host().newPiece(CHAIR)));

      SessionHarness.Participant guest = session.join(SessionHarness.VERSION, "s3cret");

      assertEquals(Arrays.asList("joined"), guest.awaitEvents(1));
      assertEquals(1, guest.call(Home::getFurniture).size());
    }
  }

  @Test
  void aWrongPasswordEndsTheArrivalAfterASecondWithNothingOfTheHome() throws Exception {
    try (SessionHarness session = SessionHarness.withPassword("s3cret")) {
      session.host().edit(home -> home.addPieceOfFurniture(session.host().newPiece(CHAIR)));
      long start = System.nanoTime();

      SessionHarness.Participant guest = session.join(SessionHarness.VERSION, "secret");

      assertEquals(Arrays.asList("closed WRONG_PASSWORD"), guest.awaitEvents(1));
      assertTrue(System.nanoTime() - start >= 1_000_000_000L, "answered before a second");
      assertEquals(Collections.emptyList(), guest.call(Home::getFurniture));
      assertEquals(0, session.hostGuestCount());
    }
  }

  @Test
  void aGuestWithoutPasswordIsRefusedByAProtectedHome() throws Exception {
    try (SessionHarness session = SessionHarness.withPassword("s3cret")) {
      assertEquals(Arrays.asList("closed WRONG_PASSWORD"), session.join(SessionHarness.VERSION, "").awaitEvents(1));
    }
  }

  @Test
  void anotherPluginVersionOrFileFormatIsRefusedWithTheHostsVersions() throws Exception {
    try (SessionHarness session = SessionHarness.start(0, host -> {})) {
      SessionHarness.Participant newerPlugin = session.join(new Version("other", Home.CURRENT_VERSION), "");
      SessionHarness.Participant newerFormat = session.join(new Version("test", Home.CURRENT_VERSION + 1), "");

      String hostVersion = "refused test/" + Home.CURRENT_VERSION;
      assertEquals(Arrays.asList(hostVersion), newerPlugin.awaitEvents(1));
      assertEquals(Arrays.asList(hostVersion), newerFormat.awaitEvents(1));
    }
  }

  /** HELLO and the version refusal keep this form forever, so that any two versions understand each other's. */
  @Test
  void helloAndTheVersionRefusalHaveAFixedForm() throws Exception {
    try (SessionHarness session = SessionHarness.start(0, host -> {});
        Socket socket = connect(session)) {
      DataOutputStream out = new DataOutputStream(socket.getOutputStream());
      writeFrame(out, frame -> {
        frame.writeByte(1);
        frame.writeUTF("sh3d-realtime");
        frame.writeUTF("0.0.1-old");
        frame.writeLong(6000);
        frame.writeUTF("Eve");
        frame.writeInt(0);
      });

      DataInputStream in = new DataInputStream(socket.getInputStream());
      DataInputStream refusal = readFrame(in);
      assertEquals(0, refusal.readUnsignedByte());
      assertEquals("test", refusal.readUTF());
      assertEquals(Home.CURRENT_VERSION, refusal.readLong());
      assertEquals(-1, in.read());
    }
  }

  @Test
  void aFrameBeyondTheHandshakeBoundBeforeAuthCutsTheConnectionWithoutReadingIt() throws Exception {
    try (SessionHarness session = SessionHarness.start(0, host -> {});
        Socket socket = connect(session)) {
      new DataOutputStream(socket.getOutputStream()).writeInt(Host.HANDSHAKE_FRAME + 1);

      assertEquals(-1, socket.getInputStream().read());
    }
  }

  @Test
  void anythingButHelloFirstCutsTheConnectionWithNothingOfTheHome() throws Exception {
    try (SessionHarness session = SessionHarness.start(0, host -> host.home.addPieceOfFurniture(host.newPiece(CHAIR)));
        Socket socket = connect(session)) {
      writeFrame(new DataOutputStream(socket.getOutputStream()), frame -> {
        frame.writeByte(Protocol.OPS);
        frame.writeLong(1);
        frame.writeInt(0);
      });

      assertEquals(-1, socket.getInputStream().read());
    }
  }

  private static Socket connect(SessionHarness session) throws Exception {
    Socket socket = new Socket(InetAddress.getLoopbackAddress(), session.port());
    socket.setSoTimeout(5_000);
    return socket;
  }

  private static void writeFrame(DataOutputStream out, Protocol.Body body) throws IOException {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    body.write(new DataOutputStream(bytes));
    out.writeInt(bytes.size());
    bytes.writeTo(out);
    out.flush();
  }

  private static DataInputStream readFrame(DataInputStream in) throws IOException {
    int length;
    do {
      length = in.readInt();
    } while (length == 0);
    byte[] frame = new byte[length];
    in.readFully(frame);
    return Protocol.read(frame);
  }
}
