package com.example.durable.application;

import static org.assertj.core.api.Assertions.assertThat;

import akka.javasdk.testkit.EventSourcedTestKit;
import com.example.durable.domain.CounterEvent;
import com.example.durable.domain.Counters;
import org.junit.jupiter.api.Test;

public class CounterEntityTest {

  private final EventSourcedTestKit<Counters, CounterEvent, CounterEntity> counter =
      EventSourcedTestKit.of("actor-1", CounterEntity::new);

  private long add(String requestId, int index, long delta) {
    return counter
        .method(CounterEntity::add)
        .invoke(new CounterEntity.Add(requestId, index, delta))
        .getReply();
  }

  @Test
  public void addsToOneCounter() {
    assertThat(add("a", 2, 5)).isEqualTo(5);
    assertThat(add("b", 2, 4)).isEqualTo(9);
    assertThat(counter.method(CounterEntity::get).invoke().getReply())
        .containsExactly(0L, 0L, 9L, 0L, 0L, 0L, 0L, 0L, 0L, 0L);
  }

  @Test
  public void answersARepeatedRequestWithTheFirstResultAndStoresNothing() {
    add("a", 2, 5);
    add("b", 2, 4);
    assertThat(add("a", 2, 5)).isEqualTo(5);
    assertThat(counter.getAllEvents()).hasSize(2);
  }

  @Test
  public void refusesAnIndexOutOfRange() {
    for (int index : new int[] {-1, 10}) {
      var result = counter.method(CounterEntity::add).invoke(new CounterEntity.Add("a", index, 1));
      assertThat(result.isError()).isTrue();
    }
    assertThat(counter.getAllEvents()).isEmpty();
  }
}
