package com.example.durable.domain;

import akka.javasdk.annotations.TypeName;

public sealed interface CounterEvent {

  @TypeName("added")
  record Added(String requestId, int index, long newValue, long atMillis) implements CounterEvent {}
}
