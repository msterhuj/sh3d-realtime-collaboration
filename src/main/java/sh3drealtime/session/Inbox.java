package sh3drealtime.session;

import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Hands what reader threads receive to the EDT executor: one task takes everything waiting, so a receiver slower
 * than its senders handles a growing backlog in one go instead of falling further behind.
 */
final class Inbox<T> {
  private final Queue<T> items = new ConcurrentLinkedQueue<>();
  private final AtomicBoolean queued = new AtomicBoolean();
  private final Executor edt;
  private final Consumer<List<T>> drain;

  Inbox(Executor edt, Consumer<List<T>> drain) {
    this.edt = edt;
    this.drain = drain;
  }

  /** Call from any thread. */
  void add(T item) {
    items.add(item);
    if (queued.compareAndSet(false, true)) {
      edt.execute(() -> {
        queued.set(false);
        List<T> all = new ArrayList<>();
        for (T next; (next = items.poll()) != null; ) {
          all.add(next);
        }
        if (!all.isEmpty()) {
          drain.accept(all);
        }
      });
    }
  }
}
