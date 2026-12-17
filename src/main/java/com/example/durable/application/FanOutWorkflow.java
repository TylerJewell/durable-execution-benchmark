package com.example.durable.application;

import akka.Done;
import akka.javasdk.annotations.Component;
import akka.javasdk.annotations.StepName;
import akka.javasdk.client.ComponentClient;
import akka.javasdk.http.HttpClient;
import akka.javasdk.http.HttpClientProvider;
import akka.javasdk.workflow.Workflow;
import com.example.durable.domain.StepCounter;
import com.typesafe.config.Config;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.stream.IntStream;

/**
 * Runs rounds of parallel branches, each round joined and persisted before the next starts. These
 * are the workloads of github.com/restatedev/durable-execution-benchmark that send work elsewhere or
 * run it in parallel:
 *
 * <ul>
 *   <li>W2a, W2b: 3 or 10 rounds of one remote branch with one step
 *   <li>W3a: one round of 8 child workflows with one step each
 *   <li>W3b: one round of 8 child workflows with 3 steps each
 *   <li>W4: one round of 8 remote branches with 3 steps each
 * </ul>
 *
 * <p>Branches are workflows of their own because a step's result is persisted as a whole: with
 * branches inside one step, a crash before the join repeats the ones that had finished. {@link
 * Branches#IN_STEP} runs them that way, for comparison.
 */
@Component(id = "fan-out")
public class FanOutWorkflow extends Workflow<FanOutWorkflow.State> {

  public enum Branches {
    /** Function calls inside the workflow's own step. */
    IN_STEP,
    /** Child workflows in this service. */
    CHILD_WORKFLOWS,
    /** Workflows in the second process of this service. */
    REMOTE
  }

  public record Start(Branches kind, int rounds, int branches, int stepsPerBranch) {}

  /** A remote branch's answer. */
  public record Result(String value) {}

  public record State(Start plan, int completedRounds, List<String> results) {
    State withRound(List<String> roundResults) {
      return new State(plan, completedRounds + 1, roundResults);
    }

    public boolean allRoundsCompleted() {
      return completedRounds == plan.rounds();
    }
  }

  private static final Duration STEP_TIMEOUT = Duration.ofSeconds(60);

  private final ComponentClient componentClient;
  private final HttpClient branchService;

  public FanOutWorkflow(
      ComponentClient componentClient,
      HttpClientProvider httpClients,
      Config config) {
    this.componentClient = componentClient;
    this.branchService = httpClients.httpClientFor(config.getString("benchmark.branch-url"));
  }

  @Override
  public WorkflowSettings settings() {
    // A round waits for its children, so its time is theirs.
    return WorkflowSettings.builder().defaultStepTimeout(STEP_TIMEOUT).build();
  }

  public Effect<Done> start(Start plan) {
    if (currentState() != null) {
      if (!currentState().plan().equals(plan)) {
        return effects().error("request ID already used for other work");
      }
      return effects().reply(Done.getInstance());
    }
    return effects()
        .updateState(new State(plan, 0, List.of()))
        .transitionTo(FanOutWorkflow::runRound)
        .thenReply(Done.getInstance());
  }

  public ReadOnlyEffect<State> get() {
    if (currentState() == null) {
      return effects().error("workflow not started");
    }
    return effects().reply(currentState());
  }

  @StepName("round")
  private StepEffect runRound() {
    var plan = currentState().plan();
    var results =
        switch (plan.kind()) {
          case IN_STEP -> runInStep(plan);
          case CHILD_WORKFLOWS -> runChildren(plan);
          case REMOTE -> runRemote(plan);
        };
    var next = currentState().withRound(results);
    var effect = stepEffects().updateState(next);
    return next.allRoundsCompleted()
        ? effect.thenEnd()
        : effect.thenTransitionTo(FanOutWorkflow::runRound);
  }

  private List<String> runChildren(Start plan) {
    var children =
        IntStream.range(0, plan.branches())
            .mapToObj(i -> SequentialRun.start(componentClient, branchId(i), branchPlan(plan, i)))
            .toList();
    return children.stream().map(SequentialRun::await).toList();
  }

  private List<String> runRemote(Start plan) {
    var calls =
        IntStream.range(0, plan.branches())
            .mapToObj(
                i ->
                    branchService
                        .POST("/branch/" + branchId(i))
                        .withRequestBody(branchPlan(plan, i))
                        .withTimeout(STEP_TIMEOUT)
                        .responseBodyAs(Result.class)
                        .invokeAsync()
                        .toCompletableFuture())
            .toList();
    return calls.stream().map(call -> call.join().body().value()).toList();
  }

  private List<String> runInStep(Start plan) {
    var branches =
        IntStream.range(0, plan.branches())
            .mapToObj(i -> CompletableFuture.supplyAsync(() -> StepCounter.runStep(i)))
            .toList();
    return branches.stream().map(CompletableFuture::join).toList();
  }

  /** Derived from this workflow's ID, so a retried round finds the branches it started. */
  private String branchId(int branch) {
    return commandContext().workflowId() + "-" + currentState().completedRounds() + "-" + branch;
  }

  /** With one branch per round, the round names the step; with several, the branch does. */
  private SequentialWorkflow.Start branchPlan(Start plan, int branch) {
    return new SequentialWorkflow.Start(plan.stepsPerBranch(), currentState().completedRounds() + branch);
  }
}
