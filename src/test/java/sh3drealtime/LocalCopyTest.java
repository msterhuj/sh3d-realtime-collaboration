package sh3drealtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.eteks.sweethome3d.model.Home;
import com.eteks.sweethome3d.model.HomeRecorder;
import com.eteks.sweethome3d.model.RecorderException;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LocalCopyTest {
  private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 7, 9, 5);

  @TempDir
  Path folder;

  /** What the recorder writes next, or null to fail after writing part of it. */
  private volatile String content = "new";
  private volatile boolean outOfMemory;

  private final HomeRecorder recorder = new HomeRecorder() {
    @Override
    public void writeHome(Home home, String name) throws RecorderException {
      try {
        Files.write(new File(name).toPath(), (content == null ? "partial" : content).getBytes(StandardCharsets.UTF_8));
      } catch (IOException e) {
        throw new RecorderException(e.toString());
      }
      if (content == null) {
        throw new RecorderException("disk full");
      }
      if (outOfMemory) {
        throw new OutOfMemoryError();
      }
    }

    @Override
    public Home readHome(String name) {
      throw new UnsupportedOperationException();
    }

    @Override
    public boolean exists(String name) {
      return new File(name).exists();
    }
  };

  @Test
  void isNamedAfterTheHostsFileAndTheTimeWithoutEverReplacingAFile() throws Exception {
    File first = LocalCopy.reserve(folder.toFile(), "Villa", "Shared home", NOW);
    Files.write(first.toPath(), "kept".getBytes(StandardCharsets.UTF_8));
    File second = LocalCopy.reserve(folder.toFile(), "Villa", "Shared home", NOW);
    File third = LocalCopy.reserve(folder.toFile(), "Villa", "Shared home", NOW);

    assertEquals("Villa 2026-12-07 09h05.sh3d", first.getName());
    assertEquals("Villa 2026-12-07 09h05 (2).sh3d", second.getName());
    assertEquals("Villa 2026-12-07 09h05 (3).sh3d", third.getName());
    assertEquals("kept", read(first));
    assertTrue(second.exists(), "reserved, so that another window can't take it");
  }

  @Test
  void anUnsavedHostHomeOrAnUnusableNameTakesTheDefaultName() throws Exception {
    assertEquals("Shared home 2026-12-07 09h05.sh3d", LocalCopy.reserve(folder.toFile(), "", "Shared home", NOW).getName());
    assertEquals("Shared home 2026-12-07 09h05 (2).sh3d",
        LocalCopy.reserve(folder.toFile(), " .. ", "Shared home", NOW).getName());
  }

  @Test
  void aNameFromTheNetworkStaysInTheFolder() throws Exception {
    File copy = LocalCopy.reserve(folder.toFile(), "../..\\x/a:b*c?", "Shared home", NOW);

    assertEquals(folder.toFile(), copy.getParentFile());
    assertEquals("a_b_c_ 2026-12-07 09h05.sh3d", copy.getName());
  }

  @Test
  void createsItsFolder() throws Exception {
    File copy = LocalCopy.reserve(new File(folder.toFile(), "a/b"), "Villa", "Shared home", NOW);

    assertTrue(copy.isFile());
  }

  @Test
  void aFolderThatCantBeCreatedMakesWritesFail() throws Exception {
    File notAFolder = Files.createFile(folder.resolve("file")).toFile();
    Home home = new Home();
    home.setName(LocalCopy.reserve(notAFolder, "Villa", "Shared home", NOW).getPath());
    home.setModified(true);
    LocalCopy copy = onEdt(() -> new LocalCopy(home, recorder, new ModifiedFlag(home)::mark));

    write(copy);

    assertNotNull(onEdt(copy::failure));
    assertTrue(onEdt(home::isModified));
    onEdt(() -> {
      copy.endAndWait();
      return null;
    });
  }

  @Test
  void aWriteReplacesTheCopyAtOnceAndLeavesNoOtherFile() throws Exception {
    Home home = home("old");
    LocalCopy copy = onEdt(() -> new LocalCopy(home, recorder, new ModifiedFlag(home)::mark));

    write(copy);

    assertEquals("new", read(new File(home.getName())));
    assertEquals(Arrays.asList("Villa.sh3d"), Arrays.asList(folder.toFile().list()));
    assertNull(onEdt(copy::failure));
    assertFalse(onEdt(home::isModified));
    onEdt(() -> {
      copy.endAndWait();
      return null;
    });
  }

  @Test
  void aFailedWriteKeepsThePreviousCopyAndTheHomeModifiedThenTheNextTickRetries() throws Exception {
    Home home = home("old");
    LocalCopy copy = onEdt(() -> new LocalCopy(home, recorder, new ModifiedFlag(home)::mark));
    content = null;

    write(copy);

    assertEquals("old", read(new File(home.getName())));
    assertEquals(Arrays.asList("Villa.sh3d"), Arrays.asList(folder.toFile().list()));
    assertNotNull(onEdt(copy::failure));
    assertTrue(onEdt(home::isModified));

    content = "new";
    awaitWrite(copy, copy::tick);
    assertEquals("new", read(new File(home.getName())));
    assertNull(onEdt(copy::failure));
    assertFalse(onEdt(home::isModified));
    onEdt(() -> {
      copy.endAndWait();
      return null;
    });
  }

  @Test
  void runningOutOfMemoryFailsAWriteLikeAnyOtherError() throws Exception {
    Home home = home("old");
    LocalCopy copy = onEdt(() -> new LocalCopy(home, recorder, new ModifiedFlag(home)::mark));
    outOfMemory = true;

    write(copy);

    assertEquals("old", read(new File(home.getName())));
    assertNotNull(onEdt(copy::failure));
    assertTrue(onEdt(home::isModified));
    onEdt(() -> {
      copy.endAndWait();
      return null;
    });
  }

  @Test
  void endingWritesBeforeReturning() throws Exception {
    Home home = home("old");
    LocalCopy copy = onEdt(() -> new LocalCopy(home, recorder, new ModifiedFlag(home)::mark));

    onEdt(() -> {
      copy.endAndWait();
      return null;
    });

    assertEquals("new", read(new File(home.getName())));
  }

  private Home home(String existing) throws IOException {
    File file = folder.resolve("Villa.sh3d").toFile();
    Files.write(file.toPath(), existing.getBytes(StandardCharsets.UTF_8));
    Home home = new Home();
    home.setName(file.getPath());
    home.setModified(true);
    return home;
  }

  private static void write(LocalCopy copy) throws Exception {
    awaitWrite(copy, copy::write);
  }

  private static void awaitWrite(LocalCopy copy, Runnable write) throws Exception {
    CountDownLatch written = new CountDownLatch(1);
    onEdt(() -> {
      copy.onWritten(written::countDown);
      write.run();
      return null;
    });
    assertTrue(written.await(10, TimeUnit.SECONDS), "never written");
  }

  private static String read(File file) throws IOException {
    return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
  }

  private static <T> T onEdt(Callable<T> task) throws Exception {
    AtomicReference<T> result = new AtomicReference<>();
    AtomicReference<Exception> failure = new AtomicReference<>();
    SwingUtilities.invokeAndWait(() -> {
      try {
        result.set(task.call());
      } catch (Exception e) {
        failure.set(e);
      }
    });
    if (failure.get() != null) {
      throw failure.get();
    }
    return result.get();
  }
}
