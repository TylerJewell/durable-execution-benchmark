package com.example.durable.domain;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Ten counters, and the results of recent additions by request ID, so that a repeated request isn't applied twice.
 * Additions are kept in two generations of a minute each, so a request is remembered for one to two minutes: at
 * least twice as long as the load generator retries it. An addition copies only the current generation, and a
 * request ID is kept as a 64-bit hash, so the state stays small on an actor that takes thousands of writes a minute.
 */
public record Counters(
    List<Long> values, long generationStart, Map<Long, Long> current, Map<Long, Long> previous) {

  public static final int SIZE = 10;
  static final long GENERATION_MILLIS = 60_000;

  public static Counters zero() {
    return new Counters(Collections.nCopies(SIZE, 0L), 0, Map.of(), Map.of());
  }

  public Optional<Long> resultOf(String requestId) {
    var key = hash(requestId);
    return Optional.ofNullable(current.get(key)).or(() -> Optional.ofNullable(previous.get(key)));
  }

  public Counters apply(CounterEvent.Added added) {
    var newValues = new ArrayList<>(values);
    newValues.set(added.index(), added.newValue());
    var start = generationStart;
    var older = previous;
    var newer = new HashMap<>(current);
    if (added.atMillis() >= generationStart + GENERATION_MILLIS) {
      // After a gap of two generations, the current one is too old to keep.
      older = added.atMillis() >= generationStart + 2 * GENERATION_MILLIS ? Map.of() : current;
      newer = new HashMap<>();
      start = added.atMillis();
    }
    newer.put(hash(added.requestId()), added.newValue());
    return new Counters(newValues, start, newer, older);
  }

  /** FNV-1a over the ID's characters. */
  static long hash(String requestId) {
    long h = 0xcbf29ce484222325L;
    for (int i = 0; i < requestId.length(); i++) {
      h = (h ^ requestId.charAt(i)) * 0x100000001b3L;
    }
    return h;
  }
}
