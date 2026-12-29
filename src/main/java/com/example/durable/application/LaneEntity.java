package com.example.durable.application;

import akka.javasdk.annotations.Component;
import akka.javasdk.eventsourcedentity.EventSourcedEntity;
import com.example.durable.domain.Lane;
import com.example.durable.domain.LaneEvent;
import com.example.durable.domain.Sequence;
import com.example.durable.domain.StepCounter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Runs steps of many sequences. A command runs at most one step of each sequence, and answers once all are stored. */
@Component(id = "lane")
public class LaneEntity extends EventSourcedEntity<Lane, LaneEvent> {

  public record NextSteps(List<NextStep> sequences) {}

  public record NextStep(String id, int steps) {}

  /** Where each sequence is, in the order of the request. */
  public record Progress(List<Sequence> sequences) {}

  public record Stalled(List<NextStep> sequences) {}

  @Override
  public Lane emptyState() {
    return Lane.empty();
  }

  public Effect<Progress> runNextSteps(NextSteps command) {
    // By ID, because two callers of one sequence in the same command must not run two steps before the first is stored.
    var steps = new LinkedHashMap<String, LaneEvent.Step>();
    for (var next : command.sequences()) {
      var sequence = currentState().sequence(next.id());
      if (!sequence.started() || (sequence.steps() == next.steps() && !sequence.allStepsCompleted())) {
        steps.computeIfAbsent(
            next.id(),
            id -> new LaneEvent.Step(id, next.steps(), sequence.completed(), StepCounter.runStep(sequence.completed())));
      }
    }
    if (steps.isEmpty()) {
      return effects().reply(progress(currentState(), command));
    }
    return effects()
        .persist(new LaneEvent.StepsCompleted(System.currentTimeMillis(), List.copyOf(steps.values())))
        .thenReply(state -> progress(state, command));
  }

  /** Sequences whose last step is at least this old. */
  public ReadOnlyEffect<Stalled> stalled(Long millis) {
    var before = System.currentTimeMillis() - millis;
    return effects()
        .reply(
            new Stalled(
                currentState().open().entrySet().stream()
                    .filter(e -> e.getValue().lastStepAtMillis() <= before)
                    .map(e -> new NextStep(e.getKey(), e.getValue().sequence().steps()))
                    .toList()));
  }

  @Override
  public Lane applyEvent(LaneEvent event) {
    return switch (event) {
      case LaneEvent.StepsCompleted completed -> currentState().apply(completed);
    };
  }

  private static Progress progress(Lane lane, NextSteps command) {
    return new Progress(command.sequences().stream().map(next -> lane.sequence(next.id())).toList());
  }
}
