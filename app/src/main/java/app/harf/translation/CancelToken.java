package app.harf.translation;

import java.util.concurrent.atomic.AtomicBoolean;

public final class CancelToken {
  private final AtomicBoolean stopped = new AtomicBoolean();
  private final java.util.List<Runnable> listeners = new java.util.ArrayList<>();

  public void cancel() {
    if (stopped.compareAndSet(false, true)) {
      java.util.List<Runnable> copy;
      synchronized (listeners) {
        copy = new java.util.ArrayList<>(listeners);
        listeners.clear();
      }
      for (Runnable action : copy)
        try {
          action.run();
        } catch (Exception ignored) {
        }
    }
  }

  public AutoCloseable onCancel(Runnable action) {
    synchronized (listeners) {
      if (stopped.get()) action.run();
      else listeners.add(action);
    }
    return () -> {
      synchronized (listeners) {
        listeners.remove(action);
      }
    };
  }

  public boolean cancelled() {
    return stopped.get() || Thread.currentThread().isInterrupted();
  }

  public void check() throws InterruptedException {
    if (cancelled()) throw new InterruptedException("Cancelled");
  }
}
