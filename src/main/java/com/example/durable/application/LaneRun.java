package com.example.durable.application;

import akka.javasdk.client.ComponentClient;
import com.example.durable.application.LaneEntity.NextStep;
import com.example.durable.application.LaneEntity.NextSteps;
import com.example.durable.domain.Sequence;
import com.typesafe.config.Config;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Drives sequences on {@link LaneEntity}. This process has one command at a time on its way to a
 * lane; the steps that arrive meanwhile share the next one. A step alone is sent at once.
 */
public final class LaneRun {

  /** By client as well as lane, so that a runtime that stopped while sending leaves nothing behind for the next. */
  private record BatcherKey(ComponentClient client, String lane) {}

  private static final Map<BatcherKey, Batcher> BATCHERS = new ConcurrentHashMap<>();

  private LaneRun() {}

  public static String finish(ComponentClient client, Config config, String id, int steps) {
    var lane = laneOf(id, config.getInt("benchmark.lanes"));
    var maxBatch = config.getInt("benchmark.lane-batch");
    var next = new NextStep(id, steps);
    Sequence sequence;
    do {
      sequence =
          maxBatch == 1
              ? send(client, lane, List.of(next)).getFirst()
              : BATCHERS.computeIfAbsent(new BatcherKey(client, lane), key -> new Batcher(key.lane())).run(client, next, maxBatch);
      if (sequence.steps() != steps) {
        throw new IllegalArgumentException("request ID already used for other work");
      }
    } while (!sequence.allStepsCompleted());
    return sequence.lastResult();
  }

  public static String laneOf(String id, int lanes) {
    return "lane-" + Math.floorMod(id.hashCode(), lanes);
  }

  private static List<Sequence> send(ComponentClient client, String lane, List<NextStep> steps) {
    return client
        .forEventSourcedEntity(lane)
        .method(LaneEntity::runNextSteps)
        .invoke(new NextSteps(steps))
        .sequences();
  }

  private static final class Batcher {
    private record Waiting(NextStep step, CompletableFuture<Sequence> result) {}

    private final String lane;
    private final Queue<Waiting> queue = new ArrayDeque<>();
    private boolean sending;

    Batcher(String lane) {
      this.lane = lane;
    }

    Sequence run(ComponentClient client, NextStep step, int maxBatch) {
      var waiting = new Waiting(step, new CompletableFuture<>());
      if (enqueue(waiting)) {
        Thread.startVirtualThread(() -> sendAll(client, maxBatch));
      }
      try {
        return waiting.result().join();
      } catch (CompletionException e) {
        throw e.getCause() instanceof RuntimeException cause ? cause : e;
      }
    }

    /** Whether the caller has to start sending. */
    private synchronized boolean enqueue(Waiting waiting) {
      queue.add(waiting);
      var start = !sending;
      sending = true;
      return start;
    }

    private synchronized List<Waiting> take(int maxBatch) {
      var batch = new ArrayList<Waiting>();
      while (batch.size() < maxBatch && !queue.isEmpty()) {
        batch.add(queue.poll());
      }
      sending = !batch.isEmpty();
      return batch;
    }

    private void sendAll(ComponentClient client, int maxBatch) {
      for (var batch = take(maxBatch); !batch.isEmpty(); batch = take(maxBatch)) {
        try {
          var results = send(client, lane, batch.stream().map(Waiting::step).toList());
          for (int i = 0; i < batch.size(); i++) {
            batch.get(i).result().complete(results.get(i));
          }
        } catch (Throwable failure) {
          batch.forEach(waiting -> waiting.result().completeExceptionally(failure));
        }
      }
    }
  }
}
