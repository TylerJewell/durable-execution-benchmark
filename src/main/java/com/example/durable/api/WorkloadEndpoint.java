package com.example.durable.api;

import akka.http.javadsl.model.HttpResponse;
import akka.javasdk.annotations.Acl;
import akka.javasdk.annotations.http.Get;
import akka.javasdk.annotations.http.HttpEndpoint;
import akka.javasdk.annotations.http.Post;
import akka.javasdk.client.ComponentClient;
import akka.javasdk.http.AbstractHttpEndpoint;
import akka.javasdk.http.HttpResponses;
import com.example.durable.application.CounterEntity;
import com.example.durable.application.FanOutRun;
import com.example.durable.application.FanOutWorkflow;
import com.example.durable.application.FanOutWorkflow.Branches;
import com.example.durable.application.LaneRun;
import com.example.durable.application.SequenceRun;
import com.example.durable.application.SequentialRun;
import com.example.durable.application.SequentialWorkflow;
import com.example.durable.domain.StepCounter;
import com.typesafe.config.Config;
import java.util.List;
import java.util.UUID;

/**
 * Serves the HTTP contract of the DBOS target in github.com/restatedev/durable-execution-benchmark
 * (loadgen/target_dbos.go), so its load generator runs unmodified with --system dbos. Each request
 * runs one workflow, whose ID is the request ID, and answers with its result.
 */
@HttpEndpoint
@Acl(allow = @Acl.Matcher(principal = Acl.Principal.INTERNET))
public class WorkloadEndpoint extends AbstractHttpEndpoint {

  public record AddRequest(int idx, long delta) {}

  private final ComponentClient componentClient;
  private final Config config;
  private final boolean sequentialOnEntity;
  private final boolean sequentialOnLane;

  public WorkloadEndpoint(ComponentClient componentClient, Config config) {
    this.componentClient = componentClient;
    this.config = config;
    this.sequentialOnEntity = config.getBoolean("benchmark.sequential-on-entity");
    this.sequentialOnLane = config.getBoolean("benchmark.sequential-on-lane");
  }

  /** W1a, W1b. */
  @Post("/w/seq/{steps}")
  public HttpResponse sequential(int steps) {
    if (steps < 1) {
      return HttpResponses.badRequest("steps must be at least 1");
    }
    if (sequentialOnLane) {
      return sequentialOnLane(steps);
    }
    if (sequentialOnEntity) {
      return sequentialOnEntity(steps);
    }
    return json(SequentialRun.start(componentClient, requestId(), new SequentialWorkflow.Start(steps, 0))
            .await());
  }

  /** W1a, W1b on an entity instead of a workflow. */
  @Post("/entity/w/seq/{steps}")
  public HttpResponse sequentialOnEntity(int steps) {
    if (steps < 1) {
      return HttpResponses.badRequest("steps must be at least 1");
    }
    return json(SequenceRun.finish(componentClient, requestId(), steps));
  }

  /** W1a, W1b on entities that hold many sequences each. */
  @Post("/lane/w/seq/{steps}")
  public HttpResponse sequentialOnLane(int steps) {
    if (steps < 1) {
      return HttpResponses.badRequest("steps must be at least 1");
    }
    return json(LaneRun.finish(componentClient, config, requestId(), steps));
  }

  /** W2a, W2b. */
  @Post("/w/seqRemote/{steps}")
  public HttpResponse sequentialRemote(int steps) {
    if (steps < 1) {
      return HttpResponses.badRequest("steps must be at least 1");
    }
    return json(fanOut(new FanOutWorkflow.Start(Branches.REMOTE, steps, 1, 1)).getFirst());
  }

  /** W3a. */
  @Post("/w/fanout")
  public HttpResponse parallelSteps() {
    return json(fanOut(new FanOutWorkflow.Start(Branches.CHILD_WORKFLOWS, 1, 8, 1)));
  }

  /** W3a with the 8 functions in one durable step. */
  @Post("/in-step/w/fanout")
  public HttpResponse parallelInStep() {
    return json(fanOut(new FanOutWorkflow.Start(Branches.IN_STEP, 1, 8, 1)));
  }

  /** W3b. */
  @Post("/w/fanoutLocal")
  public HttpResponse parallelSequences() {
    return json(fanOut(new FanOutWorkflow.Start(Branches.CHILD_WORKFLOWS, 1, 8, 3)));
  }

  /** W4. */
  @Post("/w/fanoutRemote")
  public HttpResponse parallelSubWorkflows() {
    return json(fanOut(new FanOutWorkflow.Start(Branches.REMOTE, 1, 8, 3)));
  }

  /** A1. */
  @Post("/counter/{entityId}/add")
  public HttpResponse add(String entityId, AddRequest request) {
    return json(
        componentClient
            .forEventSourcedEntity(entityId)
            .method(CounterEntity::add)
            .invoke(new CounterEntity.Add(requestId(), request.idx(), request.delta())));
  }

  /** The path and answer of Restate's counter, which the load generator's verify command reads. */
  @Post("/Counter/{entityId}/get")
  public List<Long> counters(String entityId) {
    return componentClient.forEventSourcedEntity(entityId).method(CounterEntity::get).invoke();
  }

  /** A remote branch, called by this service's first process. A repeated call joins the first by its ID. */
  @Post("/branch/{id}")
  public FanOutWorkflow.Result branch(String id, SequentialWorkflow.Start plan) {
    return new FanOutWorkflow.Result(SequentialRun.start(componentClient, id, plan).await());
  }

  /** How many steps this process has run. */
  @Get("/checks/steps")
  public long steps() {
    return StepCounter.executions();
  }

  private List<String> fanOut(FanOutWorkflow.Start plan) {
    return FanOutRun.run(componentClient, requestId(), plan);
  }

  private String requestId() {
    return requestContext()
        .requestHeader("idempotency-key")
        .map(header -> header.value())
        .orElseGet(() -> UUID.randomUUID().toString());
  }

  /** As an Object, a string is encoded as JSON, which the load generator expects, not as plain text. */
  private static HttpResponse json(Object result) {
    return HttpResponses.ok(result);
  }
}
