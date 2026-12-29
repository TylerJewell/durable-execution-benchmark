package com.example.durable.domain;

import akka.javasdk.annotations.TypeName;

public sealed interface SequenceEvent {

  /** One durable step. The length of the sequence is repeated so that any event is enough to continue it. */
  @TypeName("step-completed")
  record StepCompleted(int steps, int index, String result) implements SequenceEvent {}
}
