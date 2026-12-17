package com.example.durable.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

public class CountersTest {

  @Test
  public void remembersRequestsForOneMinute() {
    var counters =
        Counters.zero()
            .apply(new CounterEvent.Added("a", 0, 3, 0))
            .apply(new CounterEvent.Added("b", 1, 4, 60_000));
    assertThat(counters.resultOf("a")).contains(3L);

    var later = counters.apply(new CounterEvent.Added("c", 0, 5, 60_001));
    assertThat(later.resultOf("a")).isEmpty();
    assertThat(later.resultOf("b")).contains(4L);
    assertThat(later.values()).startsWith(5L, 4L).hasSize(10);
  }
}
