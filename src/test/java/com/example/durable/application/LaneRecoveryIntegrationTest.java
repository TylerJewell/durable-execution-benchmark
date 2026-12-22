package com.example.durable.application;

import static org.assertj.core.api.Assertions.assertThat;

import akka.javasdk.testkit.TestKit;
import akka.javasdk.testkit.TestKitSupport;
import com.example.durable.application.LaneEntity.NextStep;
import com.example.durable.application.LaneEntity.NextSteps;
import com.example.durable.domain.StepCounter;
import com.typesafe.config.ConfigFactory;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.Test;

public class LaneRecoveryIntegrationTest extends TestKitSupport {

  private final com.typesafe.config.Config config = ConfigFactory.load();

  @Override
  protected TestKit.Settings testKitSettings() {
    // Recovery runs only when /w/seq is served by lanes.
    return TestKit.Settings.DEFAULT.withAdditionalConfig("benchmark.sequential-on-lane = true");
  }

  @Test
  public void finishesASequenceWhoseCallerStoppedAfterTheFirstStep() {
    var id = UUID.randomUUID().toString();
    var lane = LaneRun.laneOf(id, config.getInt("benchmark.lanes"));
    var before = StepCounter.executions();
    componentClient
        .forEventSourcedEntity(lane)
        .method(LaneEntity::runNextSteps)
        .invoke(new NextSteps(List.of(new NextStep(id, 10))));

    Awaitility.await()
        .atMost(60, TimeUnit.SECONDS)
        .until(() -> StepCounter.executions() - before == 10
            && componentClient.forEventSourcedEntity(lane).method(LaneEntity::stalled).invoke(0L).sequences().isEmpty());
  }

  @Test
  public void overlappingCallersRunEachStepOnce() {
    var ids = IntStream.range(0, 200).mapToObj(i -> UUID.randomUUID().toString()).toList();
    var before = StepCounter.executions();
    var callers =
        IntStream.range(0, 400)
            .mapToObj(i -> CompletableFuture.supplyAsync(() -> LaneRun.finish(componentClient, config, ids.get(i % 200), 3)))
            .toList();
    assertThat(callers).allSatisfy(c -> assertThat(c.join()).startsWith("step-2:"));
    assertThat(StepCounter.executions() - before).isEqualTo(600);
  }
}
