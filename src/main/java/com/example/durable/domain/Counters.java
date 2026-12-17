package com.example.durable.domain;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Ten counters, and the additions of the last minute by request ID, oldest first, so that a repeated
 * request isn't applied twice. A minute is twice as long as the load generator retries a request.
 */
public record Counters(List<Long> values, Map<String, Applied> recent) {

  public static final int SIZE = 10;
  static final long REMEMBERED_MILLIS = 60_000;

  public record Applied(long newValue, long atMillis) {}

  public static Counters zero() {
    return new Counters(Collections.nCopies(SIZE, 0L), Map.of());
  }

  public Optional<Long> resultOf(String requestId) {
    return Optional.ofNullable(recent.get(requestId)).map(Applied::newValue);
  }

  public Counters apply(CounterEvent.Added added) {
    var newValues = new ArrayList<>(values);
    newValues.set(added.index(), added.newValue());
    var newRecent = new LinkedHashMap<>(recent);
    newRecent.values().removeIf(a -> a.atMillis() < added.atMillis() - REMEMBERED_MILLIS);
    newRecent.put(added.requestId(), new Applied(added.newValue(), added.atMillis()));
    return new Counters(newValues, newRecent);
  }
}
