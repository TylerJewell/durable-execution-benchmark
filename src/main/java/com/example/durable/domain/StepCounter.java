package com.example.durable.domain;

import java.util.concurrent.atomic.LongAdder;

/** The benchmark's step, and how often this process has run it. A step run twice counts twice. */
public final class StepCounter {

  private static final int RESULT_LENGTH = 128;
  private static final LongAdder EXECUTIONS = new LongAdder();

  private StepCounter() {}

  /** Returns 128 bytes that name the step, and does no I/O. */
  public static String runStep(int index) {
    EXECUTIONS.increment();
    var head = "step-" + index + ":";
    return head + "x".repeat(RESULT_LENGTH - head.length());
  }

  public static long executions() {
    return EXECUTIONS.sum();
  }
}
