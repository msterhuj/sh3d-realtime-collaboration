package sh3drealtime.session;

import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** Runs a task on the EDT executor every {@code periodMs}, never queuing a second run behind a pending one. */
final class Ticker {
  private final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor(task -> {
    Thread thread = new Thread(task, "sh3drealtime-ticker");
    thread.setDaemon(true);
    return thread;
  });
  private final AtomicBoolean queued = new AtomicBoolean();

  Ticker(Executor edt, long periodMs, Runnable task) {
    timer.scheduleAtFixedRate(() -> {
      if (queued.compareAndSet(false, true)) {
        edt.execute(() -> {
          queued.set(false);
          task.run();
        });
      }
    }, periodMs, periodMs, TimeUnit.MILLISECONDS);
  }

  void stop() {
    timer.shutdownNow();
  }
}
