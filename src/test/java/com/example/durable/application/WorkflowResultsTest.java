package com.example.durable.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.Optional;
import org.junit.jupiter.api.Test;

public class WorkflowResultsTest {

  @Test
  public void readsUntilTheResultIsStored() {
    var reads = new int[1];
    assertThat(WorkflowResults.await(() -> ++reads[0] < 3 ? Optional.empty() : Optional.of("stored")))
        .isEqualTo("stored");
    assertThat(reads[0]).isEqualTo(3);
  }

  @Test
  public void readsLessOftenTheLongerItWaits() {
    var reads = new int[1];
    assertThatThrownBy(
            () ->
                WorkflowResults.await(
                    () -> {
                      reads[0]++;
                      return Optional.empty();
                    },
                    Duration.ofMillis(600)))
        .hasMessageContaining("no result");
    assertThat(reads[0]).isBetween(3, 100);
  }
}
