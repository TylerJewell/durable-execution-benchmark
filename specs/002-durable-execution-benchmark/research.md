# Research: Durable Execution Benchmark

Measurements are from 2026-12-16 on the benchmark laptop (Intel Ultra 7 155H, Docker Desktop).

## R-1: Warm-up and settling between rates

- **Decision**: Warm up for 60 seconds at the lowest rate. Before every measured rate, wait until the system's containers use less than 1 core in three readings in a row, for at most 2 minutes.
- **Rationale**: A warm-up at 100 requests/s starts up to 900 workflows/s on the parallel workloads, and the backlog is then measured as latency. A short gentle warm-up measures a Java process that is still compiling its code. Akka on disk, 8 parallel branches, 20 requests/s:

  | Warm-up | p50 | p99 | Failed |
  |---|---|---|---|
  | 10 s at 100/s, first run | 25,936 ms | 29,082 ms | 76 of 93 |
  | 10 s at 100/s, second run | 16,319 ms | 23,118 ms | 0 of 93 |
  | 10 s at 5/s | 2,769 ms | 6,119 ms | 0 of 93 |
  | 60 s at 20/s | 133 ms | 474 ms | 0 of 427 |
  | The same process, next measurement | 111 ms | 506 ms | 0 of 427 |

  The published benchmark also waits for a quiet system between rates.
- **Alternatives considered**: Restarting before every rate (adds a warm-up to each); a fixed pause (too short after an overload, wasteful otherwise).

## R-2: Parallel work in an Akka workflow

- **Decision**: Parent workflow that starts child workflows with `invokeAsync` and joins them.
- **Rationale**: SDK 3.7.4 has no call that starts several steps of one workflow. Its documentation gives two forms: several calls inside one step, and parallel child workflows. A step's result is persisted as a whole, so only children keep a finished branch after a crash (FR-003).
- **Alternatives considered**: Parallel calls inside one step, measured under its own label (FR-007).

## R-3: Returning the result to the caller

- **Decision**: Read the workflow's stored state until it is complete, first every 2 ms and then less often in proportion to the wait, up to every 250 ms.
- **Rationale**: A read writes nothing. A three-step workflow then makes 4 commits: its start and its three steps.
- **Alternatives considered**: The workflow's notification stream. The runtime persists each subscription and its end, and the result needs a step of its own to be published after it is stored, which makes 7 commits. A workflow's command handler can't delay its reply in SDK 3.7.4.

## R-4: Counting steps

- **Decision**: Each system counts step executions in process. The script reads the count before and after each rate and compares the difference with steps per workflow x completed requests.
- **Rationale**: It is the published method. Restate's application already exposes `bench_step_executions_total`; Akka gets an equivalent counter in a plain class.
- **Alternatives considered**: Counting journal rows (different in each system, and it misses a step that ran twice but was stored once).

## R-5: Checking the counters (A1)

- **Decision**: Use the load generator's own `verify` command with the acknowledgement files of every run against the cell. Akka serves the read path that `verify` calls on Restate, `POST /Counter/{id}/get`.
- **Rationale**: The same check, unmodified, for both systems.
- **Alternatives considered**: `verify --system dbos`, which reads the DBOS database directly.

## R-6: When the load generator falls behind

- **Decision**: A passing rate with a 99th percentile send lag above 100 ms is invalid and is not counted. A failed rate with such a lag is reported as failed with the lag shown.
- **Rationale**: A slow system holds connections open and can overload the load generator, so a lag at a failed rate is usually a consequence.
- **Alternatives considered**: The published second-by-second rule, which needs per-second processor readings.

## R-7: Configuration of each system

- **Decision**: Every Akka cell runs the self-managed production runtime (D-1), from the image built with `mvn install -Pstandalone`, as a single node (`STANDALONE_SINGLE_NODE=true`), with PostgreSQL 18. Both systems keep their default performance settings (D-3). Storage is matched:

  | | Akka | Restate |
  |---|---|---|
  | In memory | PostgreSQL on a memory file system, `fsync=off` | Data directory on a memory file system, flushing off |
  | On disk | PostgreSQL on a volume, flushing on (its default) | Data directory on a volume, flushing on (its default) |

- **Rationale**: The production runtime has no in-memory store, and needs PostgreSQL. Keeping the database in memory gives the same treatment as Restate's own store gets. Checked on 2026-12-16: the image answers a workflow 7 seconds after it starts, on port 9000, and was still running after 8 minutes without a license key.
- **License**: None is used (owner, 2026-12-16). The runtime logs "Dev use only". Whether it runs for a whole cell without a key is checked in T027 and T028.
- **Earlier results**: Everything measured before this decision used dev mode and is not comparable.
- **Alternatives considered**: Dev mode, with its in-memory H2 store or its PostgreSQL configuration file, which is not documented.

## R-8: Database work per workflow on Akka

- **Finding**: PostgreSQL counted about 135 transactions per request with 8 parallel branches (9 workflows) and about 154 with 10 remote steps (11 workflows), so 14 to 15 per workflow. The count includes reads and background work.
- **Use**: A child runs 1 or 3 steps, so this is more than its steps explain. It is the first place to look if disk throughput is low. It changes no design choice now.

## R-9: Remote steps on Akka

- **Decision**: W2a, W2b and W4 send their work over HTTP to a second process of the same service, which has its own database. Each call starts a workflow there whose ID comes from the parent's, and answers with its result.
- **Rationale**: The published rules require another process. A repeated call joins the workflow that the first one started, so a crash of either process repeats no finished step. Checked on 2026-12-16: workflows whose second process was down finished after it started, with the exact number of steps.
- **Alternatives considered**: Two nodes of one cluster (Akka chooses the node, so some steps would stay in the parent's process); gRPC (the same call over a protocol definition of its own, worth testing in the tuned run if connections are the limit).

## R-10: PostgreSQL settings

- **Decision**: PostgreSQL keeps its defaults (D-3), except `fsync=off` in memory. The first measurements used 2 GB of shared buffers.
