package com.example.durable.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

public class CountersTest {

  private static final long T = 1_000_000;

  @Test
  public void remembersRequestsForOneToTwoMinutes() {
    var counters =
        Counters.zero()
            .apply(new CounterEvent.Added("a", 0, 3, T))
            .apply(new CounterEvent.Added("b", 1, 4, T + 60_000));
    assertThat(counters.resultOf("a")).contains(3L);
    assertThat(counters.resultOf("b")).contains(4L);

    var later = counters.apply(new CounterEvent.Added("c", 0, 5, T + 120_000));
    assertThat(later.resultOf("a")).isEmpty();
    assertThat(later.resultOf("b")).contains(4L);
    assertThat(later.resultOf("c")).contains(5L);
    assertThat(later.values()).startsWith(5L, 4L).hasSize(10);
  }

  @Test
  public void forgetsEverythingAfterTwoQuietMinutes() {
    var counters =
        Counters.zero()
            .apply(new CounterEvent.Added("a", 0, 3, T))
            .apply(new CounterEvent.Added("b", 0, 4, T + 120_000));
    assertThat(counters.resultOf("a")).isEmpty();
    assertThat(counters.resultOf("b")).contains(4L);
    assertThat(counters.previous()).isEmpty();
  }

  @Test
  public void anAdditionLeavesTheEarlierStateUnchanged() {
    var counters = Counters.zero().apply(new CounterEvent.Added("a", 0, 1, T));
    var next = counters.apply(new CounterEvent.Added("b", 0, 2, T + 1));
    assertThat(next.current()).hasSize(2);
    assertThat(counters.current()).hasSize(1);
  }
}
