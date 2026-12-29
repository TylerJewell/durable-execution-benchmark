package com.example.durable.domain;

import akka.javasdk.annotations.TypeName;
import java.util.List;

public sealed interface LaneEvent {

  record Step(String id, int steps, int index, String result) {}

  /** One step each of one or more sequences, stored together. */
  @TypeName("lane-steps-completed")
  record StepsCompleted(long atMillis, List<Step> completed) implements LaneEvent {}
}
