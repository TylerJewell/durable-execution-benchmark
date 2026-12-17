package com.example.durable.application;

import akka.Done;
import akka.javasdk.annotations.Component;
import akka.javasdk.annotations.StepName;
import akka.javasdk.workflow.Workflow;
import com.example.durable.domain.StepCounter;

/**
 * Runs N durable steps in sequence: workloads W1a (N = 3) and W1b (N = 10) of
 * github.com/restatedev/durable-execution-benchmark. Each step returns 128 bytes and does no I/O.
 */
@Component(id = "sequential")
public class SequentialWorkflow extends Workflow<SequentialWorkflow.State> {

  /** The first step's index is part of every result, so that the branches of a parent differ. */
  public record Start(int steps, int firstIndex) {}

  public record State(Start plan, int completed, String lastResult) {
    State withStepResult(String result) {
      return new State(plan, completed + 1, result);
    }

    int nextIndex() {
      return plan.firstIndex() + completed;
    }

    public boolean allStepsCompleted() {
      return completed == plan.steps();
    }
  }

  /** The workflow ID is the request ID, so a repeated start finds the running or finished workflow. */
  public Effect<Done> start(Start plan) {
    if (plan.steps() < 1) {
      return effects().error("steps must be at least 1");
    }
    if (currentState() != null) {
      if (!currentState().plan().equals(plan)) {
        return effects().error("request ID already used for other work");
      }
      return effects().reply(Done.getInstance());
    }
    return effects()
        .updateState(new State(plan, 0, ""))
        .transitionTo(SequentialWorkflow::runStep)
        .thenReply(Done.getInstance());
  }

  public ReadOnlyEffect<State> get() {
    if (currentState() == null) {
      return effects().error("workflow not started");
    }
    return effects().reply(currentState());
  }

  @StepName("run")
  private StepEffect runStep() {
    var next = currentState().withStepResult(StepCounter.runStep(currentState().nextIndex()));
    var effect = stepEffects().updateState(next);
    return next.allStepsCompleted()
        ? effect.thenEnd()
        : effect.thenTransitionTo(SequentialWorkflow::runStep);
  }
}
