package com.example.durable.application;

import akka.javasdk.annotations.Component;
import akka.javasdk.eventsourcedentity.EventSourcedEntity;
import com.example.durable.domain.Sequence;
import com.example.durable.domain.SequenceEvent;
import com.example.durable.domain.StepCounter;

/**
 * Workloads W1a and W1b of github.com/restatedev/durable-execution-benchmark on an entity: each
 * command runs one step and answers once its result is stored. The entity takes one command at a
 * time, so several callers can drive a sequence together without running a step twice. {@link
 * SequentialWorkflow} is the same work on a workflow.
 */
@Component(id = "sequence")
public class SequenceEntity extends EventSourcedEntity<Sequence, SequenceEvent> {

  @Override
  public Sequence emptyState() {
    return Sequence.notStarted();
  }

  /** Runs the next step of a sequence with this many steps. Does nothing once all have run. */
  public Effect<Sequence> runNextStep(Integer steps) {
    if (steps < 1) {
      return effects().error("steps must be at least 1");
    }
    if (currentState().started() && currentState().steps() != steps) {
      return effects().error("request ID already used for other work");
    }
    if (currentState().allStepsCompleted()) {
      return effects().reply(currentState());
    }
    var index = currentState().completed();
    return effects()
        .persist(new SequenceEvent.StepCompleted(steps, index, StepCounter.runStep(index)))
        .thenReply(state -> state);
  }

  public ReadOnlyEffect<Sequence> get() {
    return effects().reply(currentState());
  }

  @Override
  public Sequence applyEvent(SequenceEvent event) {
    return switch (event) {
      case SequenceEvent.StepCompleted completed -> currentState().apply(completed);
    };
  }
}
