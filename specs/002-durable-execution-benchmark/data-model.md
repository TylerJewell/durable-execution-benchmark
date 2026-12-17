# Data Model: Durable Execution Benchmark

## Service

| Type | Kind | Fields | Rules |
|---|---|---|---|
| `SequentialWorkflow.State` | Workflow state | `steps`, `completed`, `lastResult` | `steps` is at least 1. `completed` rises by one per persisted step. Done when `completed == steps`. |
| `FanOutWorkflow.Start` | Command, kept in the state | `rounds`, `branches`, `stepsPerBranch` | `stepsPerBranch` 0 means that branches are functions inside the parent's step (FR-007). |
| `FanOutWorkflow.State` | Workflow state | `plan`, `completedRounds`, `results` | `results` holds the last round's results. Done when `completedRounds == plan.rounds`. |
| `Counters` | Entity state, domain | `values` (10), `recent` (request ID to `newValue`, `atMillis`) | `recent` drops entries older than one minute when an update is applied. |
| `CounterEvent.Added` | Event, domain | `requestId`, `index`, `newValue`, `atMillis` | `index` is 0 to 9. |
| `StepCounter` | Plain class, in memory | one count | Adds one each time a step's function runs. |

**Identity**: A workflow's ID is the request ID. A child's ID is `<parent>-<round>-<branch>`, so a repeated round finds the children it already started. An entity's ID is the actor's name.

**Transitions**: `SequentialWorkflow`: start, run (repeated), end. `FanOutWorkflow`: start, round (repeated), end.

## Results

One JSON line per measured rate in `results.jsonl`:

| Field | Meaning |
|---|---|
| `workload`, `cell`, `rate`, `run` | What was measured. `run` is `ramp` or `confirm`. |
| `scheduled`, `ok`, `failed`, `dropped`, `retries` | Requests |
| `p50_ms`, `p99_ms`, `p999_ms`, `max_ms` | Latency from the scheduled time |
| `send_lag_p99_ms` | How late the load generator sent |
| `cores` | Processor cores in use, by container |
| `steps_expected`, `steps_run` | Step check; for A1, `counters_ok` instead |
| `verdict` | `pass`, `fail`, `invalid` (load generator late) or `wrong` (a check failed) |
