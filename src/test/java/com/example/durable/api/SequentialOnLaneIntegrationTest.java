package com.example.durable.api;

import static org.assertj.core.api.Assertions.assertThat;

import akka.http.javadsl.model.StatusCodes;
import akka.javasdk.testkit.TestKit;
import akka.javasdk.testkit.TestKitSupport;
import com.example.durable.application.LaneEntity;
import com.example.durable.application.LaneRun;
import com.typesafe.config.ConfigFactory;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

public class SequentialOnLaneIntegrationTest extends TestKitSupport {

  @Override
  protected TestKit.Settings testKitSettings() {
    return TestKit.Settings.DEFAULT.withAdditionalConfig("benchmark.sequential-on-lane = true\nbenchmark.warm-up = 2s");
  }

  @Test
  public void thePublishedPathRunsOnALane() {
    var id = UUID.randomUUID().toString();
    var response =
        httpClient
            .POST("/w/seq/3")
            .addHeader("idempotency-key", id)
            .responseBodyAs(String.class)
            .invoke();
    assertThat(response.status()).isEqualTo(StatusCodes.OK);
    assertThat(response.body()).contains("step-2:");

    var lane = LaneRun.laneOf(id, ConfigFactory.load().getInt("benchmark.lanes"));
    var again =
        componentClient
            .forEventSourcedEntity(lane)
            .method(LaneEntity::runNextSteps)
            .invoke(new LaneEntity.NextSteps(List.of(new LaneEntity.NextStep(id, 3))));
    assertThat(again.sequences().getFirst().completed()).isEqualTo(3);
  }
}
