# Implementation Plan: Durable Execution Benchmark, Akka and Restate

**Branch**: `002-durable-execution-benchmark` | **Date**: 2026-12-16 | **Spec**: [spec.md](spec.md)
**Input**: Feature specification from `/specs/002-durable-execution-benchmark/spec.md`
**Discovery**: none

## Summary

The service in `durable-execution/` already runs all the workloads, and its component choices stand. The remaining work is in the measurement: a warm-up that does not distort results, checks that the work was done once, a confirming second run, and a report. The long run starts after that.

## Technical Context

**Language/Version**: Java 25; Python 3 (standard library only) and Bash for the scripts
**Primary Dependencies**: Akka SDK 3.7.4; Restate 1.8.2-rc.1 and the published application; the published load generator (Go)
**Storage**: Akka: PostgreSQL 18, on a memory file system or a volume. Restate: its own store, on a memory file system or a volume
**Testing**: JUnit with `TestKitSupport`; the script's own checks on every rate
**Target Platform**: Linux containers on Docker Desktop, on one Windows laptop
**Project Type**: One Akka service with scripts
**Performance Goals**: None. The benchmark measures what each system reaches
**Constraints**: 14 processor threads shared by each system's containers, 6 for the load generator; the same limits for both systems
**Scale/Scope**: 34 combinations: 8 workloads on 4 cells, and the grouped form of W3a on 2

## Constitution Check

| Principle | Before research | After design |
|---|---|---|
| I. Akka SDK First | Pass: workflows, an entity and an endpoint. PostgreSQL, Docker and the load generator are test equipment, not service dependencies | Pass |
| II. Design Principles | Pass: `Counters` has no Akka imports; the endpoint answers strings, arrays and numbers | Pass: each choice below names its alternative |
| III. Test Coverage | Gap: `CounterEntity` is tested only through the endpoint, and `FanOutWorkflow` likewise | Pass once Phase 1 adds the entity's unit test and the workflow's integration test |
| IV. Simplicity | Pass | Pass: one parent workflow serves five workloads by its parameters |

## Project Structure

```text
durable-execution/
├── pom.xml
├── bench/
│   ├── compare.py          # One workload on one cell
│   ├── run-all.sh          # Every combination
│   └── report.py           # To add
├── results/                # Measurements
└── src/
    ├── main/java/com/example/durable/
    │   ├── api/            # WorkloadEndpoint
    │   ├── application/    # SequentialWorkflow, FanOutWorkflow, CounterEntity, SequentialRun, WorkflowResults
    │   └── domain/         # Counters, CounterEvent, StepCounter (to add)
    └── test/java/com/example/durable/
```

**Structure Decision**: The service is its own Maven project inside this repository, next to the agent benchmark, which stays on its own SDK version and port. Both share the specs, the constitution and the idea record at the repository root.

## Component Architecture

| Domain concept / process | Component | Why this component | Rejected alternative and why not (close-call decisions) |
|---|---|---|---|
| Steps in sequence (W1a, W1b) | Workflow `SequentialWorkflow` | Several steps, each persisted before the next, with a status to read | Consumer chain: no one place holds the progress or the result |
| Remote and parallel steps (W2 to W4) | Workflow `FanOutWorkflow` that starts child workflows | Waits for durable children, and a repeated round finds them again | All branches inside one step: a crash repeats finished branches. Measured separately (FR-007) |
| One remote or parallel step (W2a, W2b, W3a) | `SequentialWorkflow` with one step | The benchmark requires each step to be its own durable unit, and the workflow ID removes duplicates | Direct call, which the decision guide prefers for a single step: its result is not durable until the parent's step ends. Entity holding the result: the same durability, but a second way to run a step |
| Actor (A1) | Event Sourced Entity `CounterEntity` | Each update writes one small event | Key Value Entity, usual when only the latest value matters: here the state holds a minute of request IDs, and it would rewrite all of them on each update |
| Reading a result | Repeated reads of the workflow's state | See R-3 | View: the lookup is by ID, and it lags behind the write |
| HTTP interface | HTTP Endpoint `WorkloadEndpoint` | The load generator sends HTTP and JSON | |

## Delivery Phases

**Critical path**: Phase 1, Phase 2, Phase 3, Phase 4, Phase 5

### Phase 1: Service checks

- **Goal**: The service can show how many steps ran and what every counter holds.
- **Steps**: Add `StepCounter` and its endpoint; add the counter read path; add the missing component tests; run `/akka:review` and fix what it finds.
- **Parallel with**: none
- **Acceptance test**: `mvn verify` passes, including a test that a repeated request adds no steps.
- **Gate**: none
- **Risk**: The counter slows the service. It is one in-memory addition per step.
- **Rollback**: Remove the counter and both paths; no workload depends on them.
- **Size**: S

### Phase 2: Trustworthy measurement

- **Goal**: A wrong, distorted or lucky result cannot be reported as a pass.
- **Steps**: Run Akka from its production image (R-7); gentle warm-up and settling (R-1); step check (R-4); counter check (R-5); send lag rule (R-6); confirming run from empty storage.
- **Parallel with**: none
- **Acceptance test**: All 34 combinations complete at 10 requests/s with correct step counts or counters. A deliberately wrong expected step count yields the verdict `wrong`.
- **Gate**: none
- **Risk**: Restate's step count also covers requests still running when it is read. The script reads it after the load generator has drained.
- **Rollback**: Return to the previous `compare.py`.
- **Size**: S

### Phase 3: Full run

- **Goal**: On default settings, every combination has a confirmed highest rate, or a statement that the lowest rate failed.
- **Steps**: Run every combination at 10, 25, 50, 100, 250, 500, 1,000, 1,500, 2,000, 3,000, 4,000 and 6,000 requests/s until one fails, then confirm.
- **Parallel with**: none; the laptop must be otherwise idle
- **Acceptance test**: `results.jsonl` holds a ramp and a confirming run for all 34 combinations, and no verdict `wrong`.
- **Gate**: none
- **Risk**: Other work on the laptop disturbs some cells. The confirming run shows it.
- **Rollback**: Delete the affected cell's folder and run again; finished cells are kept.
- **Size**: S, about 6 to 8 hours unattended

### Phase 4: Report

- **Goal**: A reader can see each result, how it was produced and how it differs from the published benchmark.
- **Steps**: Write `report.py`, which renders one local HTML file from `results.jsonl`.
- **Parallel with**: Phase 3, against the results of Phase 2
- **Acceptance test**: Every figure in the report matches `results.jsonl`, and the differences in the spec's Assumptions all appear.
- **Gate**: none
- **Risk**: Readers quote laptop figures against the published cluster figures. The report shows them in separate tables.
- **Rollback**: Delete the file.
- **Size**: S

### Phase 5: Tuned run

- **Goal**: The report shows what documented tuning changes, next to the results on defaults.
- **Steps**: Profile each system where it stopped rising; choose one configuration per system from documented settings; record it; repeat the full run under the label `tuned`; add it to the report.
- **Parallel with**: none
- **Acceptance test**: Both labels appear separately in the report, each with its configuration. No default result has changed.
- **Gate**: none
- **Risk**: One system gets more tuning effort than the other. Both get the same profiling and the same rule for which settings are allowed.
- **Rollback**: Delete the tuned results.
- **Size**: M, with a second unattended run of 6 to 8 hours

## Decisions Log

| ID | Decision | Recommendation | Owner | Status |
|---|---|---|---|---|
| D-1 | Does Akka on disk run in dev mode or on the self-managed production runtime? The production runtime for every Akka cell, in memory as well as on disk | The recommendation was dev mode for now | Benchmark owner | decided 2026-12-16 |
| D-2 | Does PostgreSQL share the processors given to Akka? | Yes: Restate's share includes its own store (FR-010) | Benchmark owner | decided 2026-12-16 |
| D-3 | Are Akka's settings tuned? Defaults first; tuning second, as its own labelled run | Defaults for both systems (FR-012) | Benchmark owner | decided 2026-12-16 |
