package com.example.durable.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import akka.javasdk.testkit.TestKitSupport;
import com.example.durable.application.FanOutWorkflow.Branches;
import com.example.durable.domain.StepCounter;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

public class FanOutWorkflowIntegrationTest extends TestKitSupport {

  private String id;

  @BeforeEach
  public void newId() {
    id = UUID.randomUUID().toString();
  }

  private void start(int rounds, int branches, int steps) {
    componentClient
        .forWorkflow(id)
        .method(FanOutWorkflow::start)
        .invoke(new FanOutWorkflow.Start(Branches.CHILD_WORKFLOWS, rounds, branches, steps));
  }

  private FanOutWorkflow.State state() {
    return componentClient.forWorkflow(id).method(FanOutWorkflow::get).invoke();
  }

  private FanOutWorkflow.State awaitCompletion() {
    return Awaitility.await()
        .atMost(20, TimeUnit.SECONDS)
        .until(this::state, FanOutWorkflow.State::allRoundsCompleted);
  }

  @Test
  public void repeatedStartRunsNothingAgain() {
    start(1, 4, 2);
    awaitCompletion();
    var executions = StepCounter.executions();

    start(1, 4, 2);

    Awaitility.await()
        .during(500, TimeUnit.MILLISECONDS)
        .atMost(2, TimeUnit.SECONDS)
        .untilAsserted(() -> assertThat(StepCounter.executions()).isEqualTo(executions));
  }

  @Test
  public void joinsABranchThatHadAlreadyFinished() {
    var finished = new SequentialWorkflow.Start(2, 1);
    SequentialRun.start(componentClient, id + "-0-1", finished).await();
    var executions = StepCounter.executions();

    start(1, 4, 2);

    assertThat(awaitCompletion().results()).hasSize(4).doesNotHaveDuplicates();
    assertThat(StepCounter.executions() - executions).isEqualTo(3 * 2);
  }

  /** The second round can't start its branch, whose ID is taken, so only the first one is stored. */
  @Test
  public void storesARoundBeforeTheNextFinishes() {
    componentClient
        .forWorkflow(id + "-1-0")
        .method(SequentialWorkflow::start)
        .invoke(new SequentialWorkflow.Start(5, 99));

    start(2, 1, 1);

    Awaitility.await()
        .atMost(10, TimeUnit.SECONDS)
        .untilAsserted(() -> assertThat(state().completedRounds()).isEqualTo(1));
    assertThat(state().results()).hasSize(1).allSatisfy(r -> assertThat(r).startsWith("step-0:"));
    componentClient.forWorkflow(id).terminate(FanOutWorkflow.class);
  }

  @Test
  public void refusesAnIdUsedForOtherWork() {
    start(1, 4, 2);
    assertThatThrownBy(() -> start(1, 4, 3)).hasMessageContaining("already used");
  }
}
