package com.example.durable.application;

import akka.javasdk.annotations.Component;
import akka.javasdk.client.ComponentClient;
import akka.javasdk.timedaction.TimedAction;
import akka.javasdk.timer.TimerScheduler;
import com.typesafe.config.Config;
import java.time.Duration;

/** Finishes sequences on lanes whose caller has stopped. Healthy sequences cost it nothing. */
@Component(id = "lane-recovery")
public class LaneRecovery extends TimedAction {

  /** Longer than a live caller leaves between two steps. */
  private static final Duration STALLED_AFTER = Duration.ofSeconds(10);

  private static final Duration INTERVAL = Duration.ofSeconds(10);
  private static final int LANES_PER_SWEEP = 32;

  private final ComponentClient componentClient;
  private final TimerScheduler timers;
  private final Config config;

  public LaneRecovery(ComponentClient componentClient, TimerScheduler timers, Config config) {
    this.componentClient = componentClient;
    this.timers = timers;
    this.config = config;
  }

  /** Every instance may call this: a timer replaces the one of the same name. */
  static void start(ComponentClient client, TimerScheduler timers, int lanes) {
    for (int first = 0; first < lanes; first += LANES_PER_SWEEP) {
      schedule(client, timers, first);
    }
  }

  private static void schedule(ComponentClient client, TimerScheduler timers, int first) {
    timers.createSingleTimer(
        "lane-recovery-" + first,
        INTERVAL,
        client.forTimedAction().method(LaneRecovery::sweep).deferred(first));
  }

  public Effect sweep(Integer first) {
    var lanes = config.getInt("benchmark.lanes");
    for (int lane = first; lane < Math.min(first + LANES_PER_SWEEP, lanes); lane++) {
      var stalled =
          componentClient
              .forEventSourcedEntity("lane-" + lane)
              .method(LaneEntity::stalled)
              .invoke(STALLED_AFTER.toMillis());
      stalled.sequences().forEach(s -> LaneRun.finish(componentClient, config, s.id(), s.steps()));
    }
    // A failure above leaves this timer in place, and it is retried.
    schedule(componentClient, timers, first);
    return effects().done();
  }
}
