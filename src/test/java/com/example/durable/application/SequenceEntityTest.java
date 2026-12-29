package com.example.durable.application;

import static org.assertj.core.api.Assertions.assertThat;

import akka.javasdk.testkit.EventSourcedTestKit;
import com.example.durable.domain.Sequence;
import com.example.durable.domain.SequenceEvent;
import com.example.durable.domain.StepCounter;
import org.junit.jupiter.api.Test;

public class SequenceEntityTest {

  private final EventSourcedTestKit<Sequence, SequenceEvent, SequenceEntity> sequence =
      EventSourcedTestKit.of("sequence-1", SequenceEntity::new);

  private Sequence runNextStep(int steps) {
    return sequence.method(SequenceEntity::runNextStep).invoke(steps).getReply();
  }

  @Test
  public void eachCommandStoresOneStep() {
    for (int i = 0; i < 3; i++) {
      var result = sequence.method(SequenceEntity::runNextStep).invoke(3);
      assertThat(result.getAllEvents()).hasSize(1);
      assertThat(result.getReply().completed()).isEqualTo(i + 1);
      assertThat(result.getReply().allStepsCompleted()).isEqualTo(i == 2);
      assertThat(result.getReply().lastResult()).hasSize(128).startsWith("step-" + i + ":");
    }
  }

  @Test
  public void aFinishedSequenceRunsNothingAgain() {
    for (int i = 0; i < 3; i++) {
      runNextStep(3);
    }
    var executions = StepCounter.executions();
    assertThat(runNextStep(3).lastResult()).startsWith("step-2:");
    assertThat(sequence.getAllEvents()).hasSize(3);
    assertThat(StepCounter.executions()).isEqualTo(executions);
  }

  @Test
  public void refusesOtherWorkAndAnEmptySequence() {
    assertThat(sequence.method(SequenceEntity::runNextStep).invoke(0).isError()).isTrue();
    runNextStep(3);
    assertThat(sequence.method(SequenceEntity::runNextStep).invoke(10).isError()).isTrue();
    assertThat(sequence.getAllEvents()).hasSize(1);
  }
}
