package com.example.durable.application;

import akka.Done;
import akka.javasdk.client.ComponentClient;
import java.util.Optional;
import java.util.concurrent.CompletionStage;

/** A started {@link SequentialWorkflow}. Several can be started before the first is awaited. */
public final class SequentialRun {

  private final ComponentClient componentClient;
  private final String workflowId;
  private final CompletionStage<Done> started;

  private SequentialRun(ComponentClient componentClient, String workflowId, SequentialWorkflow.Start plan) {
    this.componentClient = componentClient;
    this.workflowId = workflowId;
    this.started =
        componentClient.forWorkflow(workflowId).method(SequentialWorkflow::start).invokeAsync(plan);
  }

  public static SequentialRun start(
      ComponentClient componentClient, String workflowId, SequentialWorkflow.Start plan) {
    return new SequentialRun(componentClient, workflowId, plan);
  }

  /** The last step's result. */
  public String await() {
    try {
      started.toCompletableFuture().join();
    } catch (RuntimeException e) {
      throw e.getCause() instanceof RuntimeException cause ? cause : e;
    }
    return WorkflowResults.await(
        () ->
            Optional.of(componentClient.forWorkflow(workflowId).method(SequentialWorkflow::get).invoke())
                .filter(SequentialWorkflow.State::allStepsCompleted)
                .map(SequentialWorkflow.State::lastResult));
  }
}
