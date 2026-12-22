package com.example.durable;

import akka.javasdk.ServiceSetup;
import akka.javasdk.annotations.Setup;
import akka.javasdk.client.ComponentClient;
import akka.javasdk.timer.TimerScheduler;
import com.example.durable.application.SequenceRecoveryConsumer;
import com.example.durable.application.Startup;
import com.typesafe.config.Config;
import java.util.Set;

@Setup
public class Bootstrap implements ServiceSetup {

  private final ComponentClient componentClient;
  private final TimerScheduler timers;
  private final Config config;

  public Bootstrap(ComponentClient componentClient, TimerScheduler timers, Config config) {
    this.componentClient = componentClient;
    this.timers = timers;
    this.config = config;
  }

  @Override
  public void onStartup() {
    StepMetrics.start();
    Startup.run(componentClient, timers, config);
  }

  @Override
  public Set<Class<?>> disabledComponents() {
    return config.getBoolean("benchmark.sequence-recovery") ? Set.of() : Set.of(SequenceRecoveryConsumer.class);
  }
}
