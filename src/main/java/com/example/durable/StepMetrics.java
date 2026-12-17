package com.example.durable;

import akka.javasdk.ServiceSetup;
import akka.javasdk.annotations.Setup;
import com.example.durable.domain.StepCounter;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

/**
 * Serves this process's step count where the published benchmark's orchestrator reads it: in
 * Prometheus format, on a port of its own. Off unless STEP_METRICS_PORT is set.
 */
@Setup
public class StepMetrics implements ServiceSetup {

  @Override
  public void onStartup() {
    var port = System.getenv("STEP_METRICS_PORT");
    if (port == null) {
      return;
    }
    try {
      var server = HttpServer.create(new InetSocketAddress(Integer.parseInt(port)), 0);
      server.createContext(
          "/metrics",
          exchange -> {
            var body = ("# TYPE bench_step_executions_total counter\n"
                    + "bench_step_executions_total " + StepCounter.executions() + "\n")
                .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "text/plain; version=0.0.4");
            exchange.sendResponseHeaders(200, body.length);
            try (var out = exchange.getResponseBody()) {
              out.write(body);
            }
          });
      server.start();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
