package com.example.durable.domain;

/** How far a sequence of steps has come. Zero steps means that it hasn't started. */
public record Sequence(int steps, int completed, String lastResult) {

  public static Sequence notStarted() {
    return new Sequence(0, 0, "");
  }

  public boolean started() {
    return steps > 0;
  }

  public boolean allStepsCompleted() {
    return started() && completed == steps;
  }

  public Sequence apply(SequenceEvent.StepCompleted event) {
    return new Sequence(event.steps(), event.index() + 1, event.result());
  }
}
