package com.example.durable.application;

import akka.javasdk.client.ComponentClient;
import akka.javasdk.timer.TimerScheduler;
import com.typesafe.config.Config;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.Executors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** What an instance does before it reports itself ready. */
public final class Startup {

  private static final Logger logger = LoggerFactory.getLogger(Startup.class);
  private static final int WARMUP_CALLERS = 16;
  private static final int WARMUP_STEPS = 3;

  private Startup() {}

  public static void run(ComponentClient client, TimerScheduler timers, Config config) {
    if (config.getBoolean("benchmark.sequential-on-lane")) {
      LaneRecovery.start(client, timers, config.getInt("benchmark.lanes"));
    }
    warmUp(client, config, config.getDuration("benchmark.warm-up"));
  }

  /** Runs sequences for a while, in the form that /w/seq serves, so that the first requests don't meet uncompiled code and unopened connections. */
  private static void warmUp(ComponentClient client, Config config, Duration time) {
    var onLanes = config.getBoolean("benchmark.sequential-on-lane");
    if (time.isZero()) {
      return;
    }
    var end = System.nanoTime() + time.toNanos();
    try (var callers = Executors.newVirtualThreadPerTaskExecutor()) {
      for (int i = 0; i < WARMUP_CALLERS; i++) {
        callers.submit(
            () -> {
              while (System.nanoTime() < end) {
                try {
                  var id = "warm-up-" + UUID.randomUUID();
                  if (onLanes) {
                    LaneRun.finish(client, config, id, WARMUP_STEPS);
                  } else {
                    SequenceRun.finish(client, id, WARMUP_STEPS);
                  }
                } catch (RuntimeException e) {
                  // The cluster may still be forming. Warming up is optional, so it doesn't stop the instance.
                  logger.debug("warm-up call failed", e);
                }
              }
            });
      }
    }
  }
}
