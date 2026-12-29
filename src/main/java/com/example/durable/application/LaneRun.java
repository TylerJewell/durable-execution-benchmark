package com.example.durable.application;

import akka.javasdk.client.ComponentClient;
import com.example.durable.application.LaneEntity.NextStep;
import com.example.durable.application.LaneEntity.NextSteps;
import com.example.durable.domain.Sequence;
import com.typesafe.config.Config;
import java.util.List;

/** Drives a sequence on its {@link LaneEntity} to its end, one step per command, from wherever it is. */
public final class LaneRun {

  private LaneRun() {}

  /** Returns the last step's result. */
  public static String finish(ComponentClient client, Config config, String id, int steps) {
    var lane = client.forEventSourcedEntity(laneOf(id, config.getInt("benchmark.lanes")));
    var next = new NextSteps(List.of(new NextStep(id, steps)));
    Sequence sequence;
    do {
      sequence = lane.method(LaneEntity::runNextSteps).invoke(next).sequences().getFirst();
      if (sequence.steps() != steps) {
        throw new IllegalArgumentException("request ID already used for other work");
      }
    } while (!sequence.allStepsCompleted());
    return sequence.lastResult();
  }

  public static String laneOf(String id, int lanes) {
    return "lane-" + Math.floorMod(id.hashCode(), lanes);
  }
}
