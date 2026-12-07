package sh3drealtime.session;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;

/** A host that welcomes the first guest to connect, whatever its password, then cuts the link before its state. */
public final class WelcomingHost implements AutoCloseable {
  private final ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());

  public WelcomingHost() throws IOException {
    Thread thread = new Thread(this::welcome, "welcoming-host");
    thread.setDaemon(true);
    thread.start();
  }

  public int port() {
    return server.getLocalPort();
  }

  private void welcome() {
    try (Socket socket = server.accept()) {
      DataInputStream in = new DataInputStream(socket.getInputStream());
      DataOutputStream out = new DataOutputStream(socket.getOutputStream());
      skipFrame(in);
      writeFrame(out, Protocol.frame(Protocol.CHALLENGE, frame -> frame.write(new byte[32])));
      skipFrame(in);
      writeFrame(out, Protocol.frame(Protocol.WELCOME, frame -> {
        frame.writeInt(1);
        frame.writeLong(1);
        frame.writeFloat(250);
      }));
    } catch (IOException e) {
      // Closed.
    }
  }

  private static void skipFrame(DataInputStream in) throws IOException {
    in.readFully(new byte[in.readInt()]);
  }

  private static void writeFrame(DataOutputStream out, byte[] frame) throws IOException {
    out.writeInt(frame.length);
    out.write(frame);
    out.flush();
  }

  @Override
  public void close() throws IOException {
    server.close();
  }
}
