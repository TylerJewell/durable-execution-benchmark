package com.example.durable.application;

import akka.javasdk.annotations.Component;
import akka.javasdk.annotations.Consume;
import akka.javasdk.client.ComponentClient;
import akka.javasdk.consumer.Consumer;
import com.example.durable.domain.SequenceEvent;

/**
 * Finishes every sequence that has started, so that none depends on its caller surviving. The first
 * event is enough: it is delivered again until this handler has seen the sequence end.
 */
@Component(id = "sequence-recovery")
@Consume.FromEventSourcedEntity(SequenceEntity.class)
public class SequenceRecoveryConsumer extends Consumer {

  private final ComponentClient componentClient;

  public SequenceRecoveryConsumer(ComponentClient componentClient) {
    this.componentClient = componentClient;
  }

  public Effect onEvent(SequenceEvent event) {
    return switch (event) {
      case SequenceEvent.StepCompleted completed -> {
        if (completed.index() > 0 || completed.steps() == 1) {
          yield effects().ignore();
        }
        var id = messageContext().eventSubject().orElseThrow();
        SequenceRun.finish(componentClient, id, completed.steps());
        yield effects().done();
      }
    };
  }
}
