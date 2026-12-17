package com.example.durable.application;

import akka.javasdk.client.ComponentClient;
import java.util.List;
import java.util.Optional;

/** Runs a {@link FanOutWorkflow} to its end. */
public final class FanOutRun {

  private FanOutRun() {}

  /** The last round's results. */
  public static List<String> run(
      ComponentClient componentClient, String workflowId, FanOutWorkflow.Start plan) {
    var workflow = componentClient.forWorkflow(workflowId);
    workflow.method(FanOutWorkflow::start).invoke(plan);
    return WorkflowResults.await(
        () ->
            Optional.of(workflow.method(FanOutWorkflow::get).invoke())
                .filter(FanOutWorkflow.State::allRoundsCompleted)
                .map(FanOutWorkflow.State::results));
  }
}
