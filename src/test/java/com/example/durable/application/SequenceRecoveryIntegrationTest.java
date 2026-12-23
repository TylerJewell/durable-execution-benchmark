package com.example.durable.application;

import static org.assertj.core.api.Assertions.assertThat;

import akka.javasdk.testkit.TestKitSupport;
import com.example.durable.domain.Sequence;
import com.example.durable.domain.StepCounter;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.Test;

public class SequenceRecoveryIntegrationTest extends TestKitSupport {

  private Sequence get(String id) {
    return componentClient.forEventSourcedEntity(id).method(SequenceEntity::get).invoke();
  }

  @Test
  public void finishesASequenceWhoseCallerStoppedAfterTheFirstStep() {
    var id = UUID.randomUUID().toString();
    var before = StepCounter.executions();
    componentClient.forEventSourcedEntity(id).method(SequenceEntity::runNextStep).invoke(10);

    var sequence =
        Awaitility.await().atMost(20, TimeUnit.SECONDS).until(() -> get(id), Sequence::allStepsCompleted);
    assertThat(sequence.lastResult()).startsWith("step-9:");
    assertThat(StepCounter.executions() - before).isEqualTo(10);
  }

  @Test
  public void callersThatOverlapRunEachStepOnce() {
    var id = UUID.randomUUID().toString();
    var before = StepCounter.executions();
    var callers =
        IntStream.range(0, 8)
            .mapToObj(i -> CompletableFuture.supplyAsync(() -> SequenceRun.finish(componentClient, id, 10)))
            .toList();

    assertThat(callers).allSatisfy(c -> assertThat(c.join()).startsWith("step-9:"));
    assertThat(StepCounter.executions() - before).isEqualTo(10);
  }
}
