package com.example.durable.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import akka.javasdk.testkit.TestKitSupport;
import com.example.durable.domain.StepCounter;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

public class SequentialWorkflowIntegrationTest extends TestKitSupport {

  private void start(String id, int steps) {
    componentClient.forWorkflow(id).method(SequentialWorkflow::start).invoke(new SequentialWorkflow.Start(steps, 0));
  }

  private SequentialWorkflow.State awaitCompletion(String id) {
    return Awaitility.await()
        .atMost(10, TimeUnit.SECONDS)
        .until(
            () -> componentClient.forWorkflow(id).method(SequentialWorkflow::get).invoke(),
            SequentialWorkflow.State::allStepsCompleted);
  }

  @ParameterizedTest
  @ValueSource(ints = {1, 3, 10})
  public void runsEveryStep(int steps) {
    var id = UUID.randomUUID().toString();
    start(id, steps);

    var state = awaitCompletion(id);
    assertThat(state.completed()).isEqualTo(steps);
    assertThat(state.lastResult()).hasSize(128).startsWith("step-" + (steps - 1) + ":");
  }

  @Test
  public void repeatedStartRunsNothingAgain() {
    var id = UUID.randomUUID().toString();
    start(id, 3);
    awaitCompletion(id);

    var executions = StepCounter.executions();
    start(id, 3);

    Awaitility.await()
        .during(500, TimeUnit.MILLISECONDS)
        .atMost(2, TimeUnit.SECONDS)
        .untilAsserted(
            () -> {
              var state = componentClient.forWorkflow(id).method(SequentialWorkflow::get).invoke();
              assertThat(state.completed()).isEqualTo(3);
              assertThat(StepCounter.executions()).isEqualTo(executions);
            });
  }

  @Test
  public void refusesAnIdUsedForOtherWork() {
    var id = UUID.randomUUID().toString();
    start(id, 3);
    assertThatThrownBy(() -> start(id, 10)).hasMessageContaining("already used");
  }
}
