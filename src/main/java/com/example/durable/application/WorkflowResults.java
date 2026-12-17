package com.example.durable.application;

import java.time.Duration;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Waits for a workflow's result by reading its stored state. A read writes nothing, whereas
 * subscribing to a workflow's notifications persists the subscription and its end.
 */
final class WorkflowResults {

  private static final Duration TIMEOUT = Duration.ofSeconds(30);
  private static final long MIN_PAUSE_NANOS = Duration.ofMillis(2).toNanos();
  private static final long MAX_PAUSE_NANOS = Duration.ofMillis(250).toNanos();

  private WorkflowResults() {}

  /** Returns the result once {@code stored} has it. */
  static <T> T await(Supplier<Optional<T>> stored) {
    return await(stored, TIMEOUT);
  }

  static <T> T await(Supplier<Optional<T>> stored, Duration timeout) {
    var started = System.nanoTime();
    try {
      while (true) {
        var waited = System.nanoTime() - started;
        if (waited > timeout.toNanos()) {
          throw new IllegalStateException("no result after " + timeout);
        }
        // In proportion to the wait, so that slow workflows don't multiply the reads under overload.
        Thread.sleep(Duration.ofNanos(Math.clamp(waited / 15, MIN_PAUSE_NANOS, MAX_PAUSE_NANOS)));
        var value = stored.get();
        if (value.isPresent()) {
          return value.get();
        }
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(e);
    }
  }
}
