package com.example.durable.application;

import static org.assertj.core.api.Assertions.assertThat;

import akka.javasdk.testkit.EventSourcedTestKit;
import com.example.durable.application.LaneEntity.NextStep;
import com.example.durable.application.LaneEntity.NextSteps;
import com.example.durable.domain.Lane;
import com.example.durable.domain.LaneEvent;
import com.example.durable.domain.Sequence;
import com.example.durable.domain.StepCounter;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

public class LaneEntityTest {

  private final EventSourcedTestKit<Lane, LaneEvent, LaneEntity> lane = EventSourcedTestKit.of("lane-0", LaneEntity::new);

  private List<Sequence> run(NextStep... steps) {
    return lane.method(LaneEntity::runNextSteps).invoke(new NextSteps(List.of(steps))).getReply().sequences();
  }

  @Test
  public void oneCommandStoresOneStepOfEachSequenceInOneEvent() {
    var a = new NextStep("a", 3);
    var b = new NextStep("b", 2);
    assertThat(run(a, b)).extracting(Sequence::completed).containsExactly(1, 1);
    assertThat(run(a, b)).extracting(Sequence::allStepsCompleted).containsExactly(false, true);
    assertThat(run(b, a)).extracting(Sequence::allStepsCompleted).containsExactly(true, true);
    assertThat(lane.getAllEvents()).hasSize(3);
    assertThat(lane.getState().open()).isEmpty();
  }

  @Test
  public void twoCallersOfOneSequenceInOneCommandRunOneStep() {
    var before = StepCounter.executions();
    var a = new NextStep("a", 3);
    assertThat(run(a, a)).extracting(Sequence::completed).containsExactly(1, 1);
    assertThat(StepCounter.executions() - before).isEqualTo(1);
  }

  @Test
  public void aRepeatedRequestGetsItsResultAndRunsNothing() {
    var a = new NextStep("a", 1);
    var first = run(a);
    var before = StepCounter.executions();
    assertThat(run(a)).isEqualTo(first);
    assertThat(run(new NextStep("a", 5)).getFirst().steps()).isEqualTo(1);
    assertThat(StepCounter.executions()).isEqualTo(before);
  }

  @Test
  public void forgetsSequencesThatEndedLongAgo() {
    var lane = Lane.empty().apply(ended("old", 0)).apply(ended("recent", 60_000 * 9)).apply(ended("new", 60_000 * 10));
    assertThat(Stream.of("old", "recent", "new").map(id -> lane.sequence(id).started())).containsExactly(false, true, true);
  }

  private static LaneEvent.StepsCompleted ended(String id, long at) {
    return new LaneEvent.StepsCompleted(at, List.of(new LaneEvent.Step(id, 1, 0, "r")));
  }
}
