package com.example.durable.api;

import static org.assertj.core.api.Assertions.assertThat;

import akka.http.javadsl.model.StatusCodes;
import akka.javasdk.JsonSupport;
import akka.javasdk.testkit.TestKit;
import akka.javasdk.testkit.TestKitSupport;
import com.example.durable.application.FanOutWorkflow;
import com.example.durable.application.SequentialWorkflow;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

public class WorkloadEndpointIntegrationTest extends TestKitSupport {

  /** Remote branches call this same process here: 19390 is the test kit's port. */
  @Override
  protected TestKit.Settings testKitSettings() {
    return TestKit.Settings.DEFAULT.withAdditionalConfig(
        "benchmark.branch-url = \"http://127.0.0.1:19390\"");
  }

  private long stepsRun() {
    return httpClient.GET("/checks/steps").responseBodyAs(Long.class).invoke().body();
  }

  private static String newId() {
    return UUID.randomUUID().toString();
  }

  /** Decoded here because the test HTTP client returns a string body as is. */
  private <T> T post(String path, String id, Object body, Class<T> resultType) throws Exception {
    var request = httpClient.POST(path).addHeader("idempotency-key", id);
    if (body != null) {
      request = request.withRequestBody(body);
    }
    var response = request.responseBodyAs(String.class).invoke();
    assertThat(response.status()).isEqualTo(StatusCodes.OK);
    return JsonSupport.getObjectMapper().readValue(response.body(), resultType);
  }

  private SequentialWorkflow.State child(String parentId, int round, int branch) {
    return componentClient
        .forWorkflow(parentId + "-" + round + "-" + branch)
        .method(SequentialWorkflow::get)
        .invoke();
  }

  @ParameterizedTest
  @ValueSource(strings = {"/w/seq/", "/entity/w/seq/"})
  public void sequentialAnswersWithTheLastStepResult(String path) throws Exception {
    assertThat(post(path + 3, newId(), null, String.class)).hasSize(128).startsWith("step-2:");
    assertThat(post(path + 10, newId(), null, String.class)).hasSize(128).startsWith("step-9:");
  }

  @ParameterizedTest
  @ValueSource(strings = {"/w/seq/3", "/entity/w/seq/3"})
  public void repeatedRequestReturnsTheFirstResult(String path) throws Exception {
    var id = newId();
    var first = post(path, id, null, String.class);
    var steps = stepsRun();
    assertThat(post(path, id, null, String.class)).isEqualTo(first);
    assertThat(stepsRun()).isEqualTo(steps);
  }

  @Test
  public void sequentialRemoteRunsEachStepInItsOwnChild() throws Exception {
    var id = newId();
    assertThat(post("/w/seqRemote/3", id, null, String.class)).hasSize(128);
    for (int round = 0; round < 3; round++) {
      assertThat(child(id, round, 0).completed()).isEqualTo(1);
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"/w/fanout", "/w/fanoutLocal", "/w/fanoutRemote"})
  public void parallelWorkloadsJoinEightChildren(String path) throws Exception {
    var id = newId();
    var results = post(path, id, null, String[].class);
    assertThat(results).hasSize(8).doesNotHaveDuplicates().allSatisfy(r -> assertThat(r).hasSize(128));
    var steps = path.equals("/w/fanout") ? 1 : 3;
    for (int branch = 0; branch < 8; branch++) {
      assertThat(child(id, 0, branch).completed()).isEqualTo(steps);
    }
  }

  @Test
  public void parallelInStepPersistsAllResultsTogether() throws Exception {
    var id = newId();
    assertThat(post("/in-step/w/fanout", id, null, String[].class)).hasSize(8);
    var state = componentClient.forWorkflow(id).method(FanOutWorkflow::get).invoke();
    assertThat(state.completedRounds()).isEqualTo(1);
    assertThat(state.results()).hasSize(8);
  }

  @Test
  public void counterAppliesEachRequestOnce() throws Exception {
    var entity = "/counter/" + newId() + "/add";
    var id = newId();
    var body = new WorkloadEndpoint.AddRequest(4, 5);
    assertThat(post(entity, id, body, Long.class)).isEqualTo(5);
    assertThat(post(entity, id, body, Long.class)).isEqualTo(5);
    assertThat(post(entity, newId(), body, Long.class)).isEqualTo(10);

    var read = entity.replace("/counter/", "/Counter/").replace("/add", "/get");
    assertThat(post(read, newId(), null, Long[].class))
        .containsExactly(0L, 0L, 0L, 0L, 10L, 0L, 0L, 0L, 0L, 0L);
  }

  @ParameterizedTest
  @CsvSource({
    "/w/seq/3, 3", "/w/seq/10, 10", "/entity/w/seq/3, 3", "/entity/w/seq/10, 10", "/w/seqRemote/3, 3", "/w/seqRemote/10, 10",
    "/w/fanout, 8", "/in-step/w/fanout, 8", "/w/fanoutLocal, 24", "/w/fanoutRemote, 24"
  })
  public void runsEveryStepOnce(String path, int expected) throws Exception {
    var before = stepsRun();
    post(path, newId(), null, Object.class);
    assertThat(stepsRun() - before).isEqualTo(expected);
  }
}
