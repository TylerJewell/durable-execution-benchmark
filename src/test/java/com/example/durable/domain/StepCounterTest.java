package com.example.durable.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

public class StepCounterTest {

  @Test
  public void returns128BytesThatNameTheStep() {
    assertThat(StepCounter.runStep(0)).hasSize(128).startsWith("step-0:x");
    assertThat(StepCounter.runStep(12)).hasSize(128).startsWith("step-12:x");
  }

  @Test
  public void countsEveryRun() {
    var before = StepCounter.executions();
    StepCounter.runStep(1);
    StepCounter.runStep(1);
    assertThat(StepCounter.executions() - before).isEqualTo(2);
  }
}
