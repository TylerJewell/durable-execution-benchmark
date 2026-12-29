package com.example.durable.application;

import akka.javasdk.client.ComponentClient;
import com.example.durable.domain.Sequence;

/** Drives a {@link SequenceEntity} to its end, from wherever it is. */
public final class SequenceRun {

  private SequenceRun() {}

  /** Returns the last step's result. */
  public static String finish(ComponentClient componentClient, String id, int steps) {
    Sequence sequence;
    do {
      sequence =
          componentClient.forEventSourcedEntity(id).method(SequenceEntity::runNextStep).invoke(steps);
    } while (!sequence.allStepsCompleted());
    return sequence.lastResult();
  }
}
