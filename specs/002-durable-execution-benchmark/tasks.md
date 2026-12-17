# Tasks: Durable Execution Benchmark, Akka and Restate

**Input**: Design documents from `/specs/002-durable-execution-benchmark/`
**Prerequisites**: plan.md, spec.md, research.md, data-model.md, contracts/
**Tests**: Included, because the constitution requires a test for every component and behavioural change.
**Organization**: Grouped by user story. Ticked tasks were built before this list and are checked by T014.

Java paths are below `durable-execution/src/main/java/com/example/durable/`, shortened to `main/`, and `durable-execution/src/test/java/com/example/durable/`, shortened to `test/`. Scripts are in `durable-execution/bench/`.

## Group 1: Setup

**Purpose**: The service builds, and both systems start on this laptop.

- [x] T001 [Ph1] Create the Maven project on Akka SDK 3.7.4 in durable-execution/pom.xml and its port in durable-execution/src/main/resources/application.conf
- [x] T002 [Ph2] Start both systems and the load generator in containers with separate processors in bench/compare.py
- [X] T003 [Ph2] Run Akka from the production image with PostgreSQL on a memory file system (`fsync=off`) or a volume, on port 9000, in bench/compare.py (research R-7)

---

## Group 2: Foundational (Blocking Prerequisites)

**Purpose**: No rate is measured on a system that is cold or still working off a backlog.

- [X] T004 [Ph2] Warm up for 60 seconds at the lowest rate, and before each rate wait for three readings in a row below 1 core, at most 2 minutes, in bench/compare.py (research R-1)
- [X] T005 [P] [Ph1] Create the step counter in main/domain/StepCounter.java with its unit test in test/domain/StepCounterTest.java

**Checkpoint**: A cell can be measured without distortion.

---

## Group 3: User Story 1 - Compare sequential workflows (Priority: P1) 🎯 MVP

**Goal**: The 3-step and 10-step workflows run on all four cells.

**Independent Test**: Run w1a on all four cells and confirm results from the lowest rate to the first that fails.

- [x] T006 [P] [Ph1] [US1] Test the workflow in test/application/SequentialWorkflowIntegrationTest.java
- [x] T007 [Ph1] [US1] Implement the workflow in main/application/SequentialWorkflow.java, with its client in main/application/SequentialRun.java and main/application/WorkflowResults.java
- [x] T008 [Ph1] [US1] Serve `/w/seq/{steps}` in main/api/WorkloadEndpoint.java
- [X] T009 [Ph1] [US1] Count each run step, and not the publish step, in main/application/SequentialWorkflow.java, serve `GET /checks/steps` in main/api/WorkloadEndpoint.java, and test in test/api/WorkloadEndpointIntegrationTest.java that a repeated request adds no steps

**Checkpoint**: Story 1 works on its own.

---

## Group 4: User Story 4 - Trust the result (Priority: P1)

**Goal**: A wrong, distorted or lucky result is never reported as a pass, and a reader can see how each result was produced.

**Independent Test**: Give a cell a wrong expected step count and confirm the verdict `wrong`; give the report to someone not involved and ask them to repeat one cell.

- [X] T010 [Ph2] [US4] Compare steps run with steps expected for each rate on both systems, with the verdict `wrong` on a mismatch, in bench/compare.py (research R-4)
- [X] T011 [Ph2] [US4] Mark a passing rate `invalid` when the 99th percentile send lag is above 100 ms, in bench/compare.py (research R-6)
- [X] T012 [Ph2] [US4] Confirm the highest passing rate with a second run from empty storage that climbs through the same lower rates first, so that the Java process is as warm as in the first run, and record both outcomes, in bench/compare.py (FR-015)
- [X] T013 [Ph2] [US4] Record each system's versions and configuration beside its results in bench/compare.py (FR-012)
- [x] T014 [Ph1] [US4] Review the existing service in durable-execution/src/ with /akka:review (findings: T033 to T038)
- [X] T033 [Ph2] [US4] Record a load generator that ends without a summary as `invalid`, with its exit code and log, and do not mark its cell done, in bench/compare.py and bench/run-all.sh
- [X] T034 [Ph1] [US4] End the wait for a result after 30 seconds, read the stored result when the notification stream fails, and stop the stream when the stored result is used, with a test of each, in main/application/WorkflowResults.java
- [X] T035 [Ph2] [US4] Replace a cell's earlier rows when it runs again, in bench/compare.py
- [X] T015 [Ph4] [US4] Render one local HTML file from results.jsonl, with the differences from the published benchmark, in bench/report.py (FR-018)

**Checkpoint**: Story 1's results can be shown to someone else.

---

## Group 5: User Story 2 - Compare remote and parallel work (Priority: P2)

**Goal**: W2a, W2b, W3a, W3b and W4 run on all four cells, and the grouped form of W3a on Akka's two.

**Independent Test**: Run w3a on one Akka cell and confirm 8 separately stored branches in one answer.

- [x] T016 [Ph1] [US2] Implement the parent workflow in main/application/FanOutWorkflow.java
- [x] T017 [Ph1] [US2] Serve the five workloads, remote ones in the parent's process, and the grouped form in main/api/WorkloadEndpoint.java, with tests in test/api/WorkloadEndpointIntegrationTest.java
- [x] T018 [P] [Ph2] [US2] Run Restate's second service in its own container in bench/compare.py
- [X] T019 [P] [Ph1] [US2] Test that a repeated start reuses its children, and that a round is persisted before the next, in test/application/FanOutWorkflowIntegrationTest.java
- [X] T020 [Ph1] [US2] Count the grouped form's 8 functions in main/application/FanOutWorkflow.java
- [X] T036 [Ph1] [US2] Run the steps of W2a, W2b and W4 in a second process, as the published rules require, in main/api/WorkloadEndpoint.java and bench/compare.py
- [X] T037 [P] [Ph1] [US2] Return a different result from each of W3a's 8 branches, and refuse a request ID reused for another workload, in main/application/FanOutWorkflow.java

**Checkpoint**: Stories 1, 2 and 4 work.

---

## Group 6: User Story 3 - Compare updates to keyed state (Priority: P3)

**Goal**: A1 runs on all four cells and its counters are checked.

**Independent Test**: Send one update twice and another once to one actor, and confirm that the counter changed twice.

- [x] T021 [P] [Ph1] [US3] Create the counters and their event in main/domain/Counters.java and main/domain/CounterEvent.java, with the unit test in test/domain/CountersTest.java
- [x] T022 [Ph1] [US3] Implement the entity in main/application/CounterEntity.java and serve `/counter/{id}/add` in main/api/WorkloadEndpoint.java
- [X] T023 [P] [Ph1] [US3] Test the entity with `EventSourcedTestKit`: an update, a repeated update and an index out of range, in test/application/CounterEntityTest.java
- [X] T024 [Ph1] [US3] Serve `POST /Counter/{id}/get` from a read-only handler in main/application/CounterEntity.java and main/api/WorkloadEndpoint.java (research R-5)
- [X] T025 [Ph2] [US3] Run the load generator's `verify` with every acknowledgement file of the cell, with the verdict `wrong` on a mismatch, in bench/compare.py

**Checkpoint**: All workloads run and are checked.

---

## Group 7: Polish & Cross-Cutting Concerns

- [x] T026 [Ph2] Run every combination, skipping finished ones, in bench/run-all.sh
- [X] T038 [Ph4] State in bench/report.py that Akka stores one extra step per workflow to publish its result, and uses 8 child workflows for W3a where the published rules count 8 steps
- [ ] T027 [Ph2] Run all 34 combinations at 10 requests/s and confirm that every check passes, with results in durable-execution/results/check/
- [ ] T028 [Ph3] Run every combination on default settings, with results in durable-execution/results/default/
- [ ] T029 [Ph4] Compare every figure in durable-execution/results/default/report.html with results.jsonl
- [ ] T030 [Ph5] Profile both systems at their first failing rate and record one documented configuration for each in specs/002-durable-execution-benchmark/research.md
- [ ] T031 [Ph5] Repeat the full run with those settings, with results in durable-execution/results/tuned/, and add it to bench/report.py under its own label
- [ ] T032 [Ph4] Follow specs/002-durable-execution-benchmark/quickstart.md from an empty results folder and correct what does not work

---

## Dependencies & Execution Order

### Group Dependencies

- Setup, then Foundational, then the user stories, then Polish.
- T027 needs every earlier task except T015. T028 needs T027. T030 and T031 need T028.

### User Story Dependencies

- **US1**: none (can start after Foundational, Group 2)
- **US4**: US1 (checks and reports what story 1 measures)
- **US2**: US1 (child workflows are story 1's workflow)
- **US3**: none (uses no workflow; its check T025 extends the script of story 4)

### Parallel Opportunities

- T005 can run beside T003 and T004; T019 and T023 can run beside each other.
- T015 can be written against the results of T027 while T028 runs.
- Tasks in bench/compare.py change the same file and run in order.

## Parallel Examples

- **User Story 1**: none left; T009 is one change.
- **User Story 4**: T014 beside T010 to T013, because they change different folders.
- **User Story 2**: T019 beside T020.
- **User Story 3**: T023 beside T024's endpoint change.

## Implementation Strategy

1. **MVP**: Groups 1 to 4 give a trustworthy comparison of the sequential workflows.
2. Add stories 2 and 3, then T027 over everything.
3. Run on defaults and report. Tune only after that.
