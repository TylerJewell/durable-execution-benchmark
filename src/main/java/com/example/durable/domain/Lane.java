package com.example.durable.domain;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Many sequences kept together: the unfinished ones, and by the minute they ended, those that
 * finished recently enough for a repeated request to get their result.
 */
public record Lane(Map<String, Open> open, Map<Long, Map<String, Sequence>> finished) {

  /** A repeated request ID is recognised for at least this many minutes after its sequence ended. */
  static final long REMEMBERED_MINUTES = 2;

  public record Open(Sequence sequence, long lastStepAtMillis) {}

  public static Lane empty() {
    return new Lane(Map.of(), Map.of());
  }

  public Sequence sequence(String id) {
    return Optional.ofNullable(open.get(id))
        .map(Open::sequence)
        .or(() -> finished.values().stream().filter(m -> m.containsKey(id)).map(m -> m.get(id)).findFirst())
        .orElseGet(Sequence::notStarted);
  }

  public Lane apply(LaneEvent.StepsCompleted event) {
    var nowOpen = new HashMap<>(open);
    var ended = new HashMap<String, Sequence>();
    for (var step : event.completed()) {
      var sequence = new Sequence(step.steps(), step.index() + 1, step.result());
      if (sequence.allStepsCompleted()) {
        nowOpen.remove(step.id());
        ended.put(step.id(), sequence);
      } else {
        nowOpen.put(step.id(), new Open(sequence, event.atMillis()));
      }
    }
    return new Lane(nowOpen, ended.isEmpty() ? finished : remember(ended, event.atMillis() / 60_000));
  }

  private Map<Long, Map<String, Sequence>> remember(Map<String, Sequence> ended, long minute) {
    var remembered = new HashMap<>(finished);
    remembered.keySet().removeIf(m -> m < minute - REMEMBERED_MINUTES);
    var thisMinute = new HashMap<>(remembered.getOrDefault(minute, Map.of()));
    thisMinute.putAll(ended);
    remembered.put(minute, thisMinute);
    return remembered;
  }
}
