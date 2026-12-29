package com.example.durable.api;

import static org.assertj.core.api.Assertions.assertThat;

import akka.http.javadsl.model.StatusCodes;
import akka.javasdk.testkit.TestKit;
import akka.javasdk.testkit.TestKitSupport;
import com.example.durable.application.SequenceEntity;
import java.util.UUID;
import org.junit.jupiter.api.Test;

public class SequentialOnEntityIntegrationTest extends TestKitSupport {

  @Override
  protected TestKit.Settings testKitSettings() {
    return TestKit.Settings.DEFAULT.withAdditionalConfig("benchmark.sequential-on-entity = true");
  }

  @Test
  public void thePublishedPathRunsOnTheEntity() {
    var id = UUID.randomUUID().toString();
    var response =
        httpClient
            .POST("/w/seq/3")
            .addHeader("idempotency-key", id)
            .responseBodyAs(String.class)
            .invoke();
    assertThat(response.status()).isEqualTo(StatusCodes.OK);
    assertThat(response.body()).contains("step-2:");

    var sequence = componentClient.forEventSourcedEntity(id).method(SequenceEntity::get).invoke();
    assertThat(sequence.completed()).isEqualTo(3);
  }
}
