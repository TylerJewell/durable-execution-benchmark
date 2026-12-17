package com.example.durable.application;

import akka.javasdk.annotations.Component;
import akka.javasdk.eventsourcedentity.EventSourcedEntity;
import com.example.durable.domain.CounterEvent;
import com.example.durable.domain.Counters;
import java.util.List;

/** Workload A1 of github.com/restatedev/durable-execution-benchmark: an actor holding 10 counters. */
@Component(id = "counter")
public class CounterEntity extends EventSourcedEntity<Counters, CounterEvent> {

  public record Add(String requestId, int index, long delta) {}

  @Override
  public Counters emptyState() {
    return Counters.zero();
  }

  /** Adds to one counter, once per request ID, and answers with its new value. */
  public Effect<Long> add(Add command) {
    if (command.index() < 0 || command.index() >= Counters.SIZE) {
      return effects().error("index must be 0 to 9");
    }
    var earlier = currentState().resultOf(command.requestId());
    if (earlier.isPresent()) {
      return effects().reply(earlier.get());
    }
    var newValue = currentState().values().get(command.index()) + command.delta();
    return effects()
        .persist(
            new CounterEvent.Added(
                command.requestId(), command.index(), newValue, System.currentTimeMillis()))
        .thenReply(state -> newValue);
  }

  /** The ten counters. An actor never written holds zeros. */
  public ReadOnlyEffect<List<Long>> get() {
    return effects().reply(currentState().values());
  }

  @Override
  public Counters applyEvent(CounterEvent event) {
    return switch (event) {
      case CounterEvent.Added added -> currentState().apply(added);
    };
  }
}
