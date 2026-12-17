# Feature Specification: Durable Execution Benchmark, Akka and Restate

**Feature Branch**: `002-durable-execution-benchmark`
**Created**: 2026-12-16
**Status**: Draft
**Input**: User description: "Durable-execution benchmark: an Akka implementation of the Restate durable-execution-benchmark workloads (W1a, W1b, W2a, W2b, W3a, W3b, W4, A1), with a local harness comparing Akka and Restate in memory and on disk. Document the existing implementation and the workload-to-Akka mapping for approval."
**User Interface**: no
**Modernization**: no

In this document, *the published benchmark* is <https://www.durable-execution-benchmarks.com/>, whose source is `github.com/restatedev/durable-execution-benchmark` at commit `33562be`. A *cell* is one system with one kind of storage, such as Akka in memory.

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Compare sequential workflows (Priority: P1)

The benchmark operator runs the 3-step and 10-step workflows on both systems, in memory and saved to disk, and receives the latency at each request rate and the highest rate each system sustains.

**Why this priority**: This is the published benchmark's first workload and the smallest comparison that answers whether Akka is competitive.

**Independent Test**: Run the 3-step workload on all four cells and confirm that each produces results from a low rate up to the first rate it fails.

**Acceptance Scenarios**:

1. **Given** a running system, **When** a request for a 3-step workflow arrives, **Then** three steps run in order, each result is stored before the next step starts, and the answer is the last step's 128-byte result.
2. **Given** a request that has already been answered, **When** the same request ID is sent again, **Then** the first result is returned and no step runs again.
3. **Given** the four cells, **When** the operator runs the comparison, **Then** both systems receive the same requests at the same times and share the same processors.

---

### User Story 2 - Compare remote and parallel work (Priority: P2)

The operator runs the workloads that hand steps to another workflow or run them in parallel, and receives the same measurements as for story 1.

**Why this priority**: These five workloads make up most of the published benchmark and show the cost of coordination.

**Independent Test**: Run the 8-parallel-steps workload on one Akka cell and confirm that 8 branches ran, were stored separately and were joined in one answer.

**Acceptance Scenarios**:

1. **Given** a request for 3 or 10 remote steps, **When** it runs, **Then** each step runs as its own durable unit and its result is stored before the next one starts.
2. **Given** a request for 8 parallel steps, **When** it runs, **Then** the steps run concurrently, each result is stored on its own, and the answer holds all 8.
3. **Given** a request for 8 parallel branches of 3 steps, **When** it runs, **Then** 24 steps run, each stored before the next in its branch, and the answer holds 8 results.
4. **Given** 8 parallel steps grouped inside one durable step, **When** the results are reported, **Then** they carry a separate label and are not used in the comparison with Restate.

---

### User Story 3 - Compare updates to keyed state (Priority: P3)

The operator sends counter updates to a million possible actors, a fifth of them to 100 busy ones, and receives the same measurements as for story 1.

**Why this priority**: It covers stateful actors, the published benchmark's remaining workload, and is independent of workflows.

**Independent Test**: Send the same update twice and a different one once to one actor, and confirm that the counter changed twice.

**Acceptance Scenarios**:

1. **Given** an actor, **When** it receives an update, **Then** the answer is the counter's new value, and the update is stored before the answer is sent.
2. **Given** an update already applied, **When** it is sent again with the same request ID within a minute, **Then** the first answer is returned and the counter does not change.

---

### User Story 4 - Trust the result (Priority: P1)

A reader who did not run the benchmark can see how each number was produced, what was checked and how the setup differs from the published one.

**Why this priority**: A comparison of a company's own product with a competitor's is worth nothing if its method cannot be checked.

**Independent Test**: Give the results to someone who was not involved and ask them to name the differences from the published benchmark and repeat one cell.

**Acceptance Scenarios**:

1. **Given** finished results, **When** a reader opens them, **Then** every figure names its cell, workload, rate and run, and failed rates are shown with the passing ones.
2. **Given** a cell whose answers or step counts are wrong, **When** results are reported, **Then** the cell is reported as failed, whatever its speed.

### Edge Cases

- A system falls behind: the rate fails, the ramp for that cell stops, and the other cells still run.
- The load generator itself falls behind: the rate is marked invalid and is not counted against the system.
- A cell does not start or the run is interrupted: finished cells are kept, and the run continues with the next unfinished cell.
- The lowest rate fails: the cell is reported as having no sustained rate.
- A workflow's completion signal is lost: the result is read from stored state, so the request still completes.

## Requirements *(mandatory)*

### Functional Requirements

- **FR-001** (constrained, documented): The benchmark MUST run the published workloads: 3 and 10 steps in sequence (W1a, W1b), 3 and 10 remote steps (W2a, W2b), 8 parallel steps (W3a), 8 parallel branches of 3 steps (W3b), 8 parallel sub-workflows of 3 steps (W4), and counter updates (A1).
- **FR-002** (constrained, documented): Each step MUST return 128 bytes and do no input or output.
- **FR-003** (constrained, documented): A step's result MUST be stored before the next step in its sequence starts, and a finished step MUST NOT run again after a crash.
- **FR-004** (constrained, documented): A repeated request with the same ID MUST return the first result without running the work again.
- **FR-005** (constrained, documented): Parallel steps and branches MUST run concurrently, be stored separately and be joined before the answer is sent.
- **FR-006** (constrained, documented): Updates to one actor MUST be applied one at a time, and once per request ID.
- **FR-007**: The benchmark MUST also measure 8 parallel steps grouped in one durable step on Akka, under its own label, because that form repeats finished steps after a crash and so does not meet FR-003.
- **FR-008**: Each workload MUST run on four cells: Akka and Restate, each in memory and saved to disk.
- **FR-009**: Cells saved to disk MUST flush every stored step to disk before it counts as stored. In-memory cells MUST NOT wait for a disk.
- **FR-010**: Both systems MUST share the same set of processors, separate from the load generator's, including any database or application process they need, and each cell MUST start from empty storage.
- **FR-011**: Restate MUST run the published benchmark's own application and server version, and both systems MUST receive load from the published benchmark's own load generator, unmodified.
- **FR-012**: Each system MUST keep one configuration for all workloads, with its default performance settings, and the configuration MUST be recorded with the results.
- **FR-013** (constrained, documented): Requests MUST be sent at scheduled times whatever the system's speed, and latency MUST be counted from the scheduled time.
- **FR-014**: The request rate MUST rise in steps until one fails. A rate passes when at least 99% of requests succeed, none fails or is dropped, and 99% are answered within 1 second.
- **FR-015**: The highest rate that passes MUST be confirmed by a second run from empty storage. If the second run fails, both outcomes MUST be reported.
- **FR-016** (constrained, documented): After each rate, the number of steps run MUST be compared with the number the completed requests need, and for A1 the counters with the sum of acknowledged updates. A mismatch MUST fail the cell.
- **FR-017**: Results MUST record, for each rate, requests sent, succeeded, failed and retried, the median, 99th percentile and longest latency, and the processors used.
- **FR-018**: The report MUST list every difference from the published benchmark next to the results.

### Key Entities

- **Workload**: One of the published request shapes, with its number of steps and branches.
- **Cell**: A system and its kind of storage.
- **Rate step**: One workload on one cell at one request rate, with its measurements and whether it passed.
- **Workflow run**: One request's durable work, identified by the request ID.
- **Actor**: Ten counters and the request IDs applied in the last minute.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: All 8 workloads have a result on all 4 cells: a highest sustained rate, or a statement that the lowest rate failed.
- **SC-002**: Every reported highest rate has two runs from empty storage behind it.
- **SC-003**: No reported passing rate has a wrong answer, a missing step or a repeated step.
- **SC-004**: The load generator sends 99% of requests within 100 milliseconds of their scheduled time at every reported rate.
- **SC-005**: A person with the same computer can repeat any cell with one command.

## Traceability *(mandatory)*

| Requirement | Source | Test |
|-------------|--------|------|
| FR-001 | User Stories 1, 2 and 3; the published benchmark's workload document | User Story 1, scenario 1; User Story 2, scenarios 1 to 3; User Story 3, scenario 1 |
| FR-002 | The published benchmark's workload document | User Story 1, scenario 1 |
| FR-003 | The published benchmark's workload document | User Story 1, scenario 1; User Story 2, scenario 1 |
| FR-004 | The published benchmark's workload document | User Story 1, scenario 2 |
| FR-005 | The published benchmark's workload document | User Story 2, scenarios 2 and 3 |
| FR-006 | The published benchmark's workload document | User Story 3, scenarios 1 and 2 |
| FR-007 | User Story 2 | User Story 2, scenario 4 |
| FR-008 | User input | User Story 1, scenario 3 |
| FR-009 | User input | User Story 1, scenario 3 |
| FR-010 | User Story 1 | User Story 1, scenario 3 |
| FR-011 | User Story 4 | User Story 1, scenario 3 |
| FR-012 | User Story 4 | User Story 4, scenario 1 |
| FR-013 | The published benchmark's workload document | User Story 1, scenario 3 |
| FR-014 | User Story 1 | User Story 4, scenario 1 |
| FR-015 | User Story 4 | User Story 4, scenario 1 |
| FR-016 | The published benchmark's workload document | User Story 4, scenario 2 |
| FR-017 | User Story 1 | User Story 4, scenario 1 |
| FR-018 | User Story 4 | User Story 4, scenario 1 |
| SC-001 | User Stories 1, 2 and 3 | User Story 4, scenario 1 |
| SC-002 | User Story 4 | User Story 4, scenario 1 |
| SC-003 | User Story 4 | User Story 4, scenario 2 |
| SC-004 | User Story 4 | User Story 4, scenario 1 |
| SC-005 | User Story 4 | User Story 4, independent test |

## Assumptions

- The work runs on one laptop, so nothing is copied to a second machine. The published benchmark used three servers in three zones, and stored each step in two.
- The published stability and failure tests (soak, overload, adding servers, lost application processes, lost zone) are out of scope. They need several machines.
- Steps are measured for 30 seconds after a 15-second warm-up. The published benchmark held its maximum for 10 minutes.
- The 1-second limit is the published rule for a system whose unloaded median is under 100 milliseconds. Cells slower than that get the same limit here, so the rule is simpler and can be stricter.
- Actors are not created in advance. Both systems treat an unknown actor as ten zeros. The published benchmark created a million first.
- An update is recognised as repeated for one minute, twice as long as the load generator retries here.
- Restate's application is written in TypeScript and Akka's in Java, so a difference between the systems includes a difference between the languages.
- Remote steps and sub-workflows run in a second application process on both systems, on the same machine as the first.

### Existing implementation, given for approval

The service in `durable-execution/` was written before this specification. `/akka:plan` confirms or changes these choices.

| Workload | On Akka | On Restate (published application) |
|---|---|---|
| W1a, W1b | One workflow; each step stores its result and moves to the next | One handler with durable steps |
| W2a, W2b | A parent workflow that calls a second process once per step, in order; each call is a workflow there | One call to a second service per step |
| W3a | A parent workflow that starts 8 one-step child workflows together | 8 durable steps started together |
| W3a, grouped (FR-007) | One workflow step that runs the 8 functions together | Not run |
| W3b | A parent workflow that starts 8 three-step child workflows together | 8 durable coroutines in one handler |
| W4 | A parent workflow that calls a second process 8 times together; each call is a three-step workflow there | 8 calls to a second service |
| A1 | One event sourced entity per actor, which remembers recent request IDs | One virtual object per actor |
