# Akka on the durable execution benchmark

This repository holds an Akka implementation of Restate's [durable execution benchmark](https://github.com/restatedev/durable-execution-benchmark) (commit `33562be`), the scripts that run it on AWS, and the raw results of every run. It is published for review: please challenge the method as well as the numbers. Restate, DBOS and Temporal have not reviewed it.

**The main open question:** what causes the slow seconds under load? They remain after the database moved to much faster disks, and nothing we recorded identifies the cause.

- [Untuned results with lanes](#untuned-results-with-lanes)
- [Results](#results)
- [Laptop runs of Akka and Restate](#laptop-runs-of-akka-and-restate)
- [Limits of the comparison](#limits-of-the-comparison)
- [What the data shows](#what-the-data-shows)
- [Questions for review](#questions-for-review)
- [What was not recorded](#what-was-not-recorded)
- [Every AWS statistic](docs/STATS.md): 45 measurements, with per-second analysis
- [Every laptop result](docs/LAPTOP.md)

## Untuned results with lanes

W1a, on gp3 disks with the published pod layout (18 pods of 2 CPUs), the published database and Akka's default settings. Nothing is tuned: the changes are all in the service's code, which uses only the public Akka SDK. Batch `lanes-8192-final`, run on 2026-12-22 (UTC).

| | Restate (published) | Akka, lanes | DBOS (published) |
|---|---|---|---|
| **Maximum, workflows/s** | 20,198 | **7,834** | 2,849 |
| **100/s:** p50 / p99 / p99.9, ms | 10.7 / 13.2 / 14.5 | 11.2 / 17.1 / 26.0 | 17.6 / 22.9 / 39.3 |
| **75% of maximum:** rate | 15,149/s | 5,876/s | 2,137/s |
| p50 / p99 / p99.9, ms | 28.2 / 53.8 / 81.6 | 15.1 / 38.6 / 62.2 | 23.8 / 40.5 / 67.8 |

Akka's maximum is 2.75 times that of DBOS and 39% of Restate's. No request failed in any step of the search, and every workflow ran exactly 3 steps. The 75% rows compare different rates: Akka carries 39% of Restate's load there.

W1b, 10 steps, on the same layout. Batch `lanes-8192-w1b` for the maximum and 100/s, and batch `w1b-high2` for 75% of the maximum, both run on 2026-12-22 (UTC).

| | Restate (published) | Akka, lanes | DBOS (published) |
|---|---|---|---|
| **Maximum, workflows/s** | 11,751 | **2,532** | 1,419 |
| **100/s:** p50 / p99 / p99.9, ms | 21.7 / 27.1 / 28.9 | 31.2 / 40.6 / 69.8 | 48.1 / 61.2 / 71.9 |
| **75% of maximum:** rate | 8,813/s | 1,899/s | 1,064/s |
| p50 / p99 / p99.9, ms | 63.0 / 122 / 170 | 44.5 / 94.7 / 125.5 | 61.9 / 97.5 / 225 |

Akka's maximum is 1.8 times that of DBOS and 22% of Restate's. No request failed in any step, and every workflow ran exactly 10 steps. In batch `w1b-crash2`, 3 of the 18 pods were deleted under 2,000/s: every request succeeded, and the journal held 10 steps for each workflow and no more.

### The design

[`/w/seq`](src/main/java/com/example/durable/api/WorkloadEndpoint.java) runs each workflow on a **lane**, an Event Sourced Entity that holds many workflows at once. A workflow's ID picks one of 8,192 lanes. Each command runs one step of one workflow and stores it as one event, and the caller sends the next command once the reply arrives. So each step is durable before the next one starts, as the rules require, at about 3 commits per workflow.

- **Fewer, smaller writes.** One entity per workflow ([`SequenceEntity`](src/main/java/com/example/durable/application/SequenceEntity.java), batch `entity-untuned`) cost about 13 commits per workflow, counting the entity's start and its recovery bookkeeping. With 8,192 lanes, each lane's snapshot averaged 38 KB. With 256 lanes it averaged 694 KB, and the write-ahead log grew at about 41 MB/s. PostgreSQL's checkpoints coincided with the slowest seconds.
- **Recovery.** A timer, [`LaneRecovery`](src/main/java/com/example/durable/application/LaneRecovery.java), asks each lane every 10 s for workflows whose last step is older than 10 s, and finishes them. `bench/crash.py lane` kills the service under load. In its last run, 49 workflows were unfinished at the kill, and all of them finished within 19 s of the restart, each with exactly 10 steps.
- **Warm-up.** Each pod runs workflows for 30 s before it reports itself ready ([`Startup`](src/main/java/com/example/durable/application/Startup.java)). Without it, fresh pods timed out commands for about a minute, and the backlog reached the measured window.
- **Repeated request IDs.** A lane remembers a finished workflow for about 2 minutes. A request that repeats an ID within that time gets the stored result. Later, the ID starts a new workflow. One entity per workflow remembers it for as long as the journal is kept.

Steps of several workflows were also batched into one command. Batching lost at every rate tried (batch `short-lanes-batched`) and was removed.

### Fixed-rate comparison of the forms

Fresh pods, 60 s warm-up, then 5 minutes measured, p50 / p99 / p99.9 in ms:

| Batch | Form | 5,342/s | 7,122/s |
|---|---|---|---|
| `short-entity` | One entity per workflow | 18.0 / 73.5 / 5,820 | collapsed |
| `short-entity-warm` | The same, with warm-up | 17.7 / 54.7 / 137 | 21.4 / 4,334 / 4,776 |
| `short-lanes` | 1,024 lanes | 14.7 / 36.6 / 100 | 17.4 / 127 / 2,603 |
| `short-lanes-batched` | 256 lanes, batched | 20.0 / 114 / 210 | 44.7 / 625 / 832 |
| `short-lanes-1024-warm` | 1,024 lanes, warm-up | 15.0 / 42.7 / 160 | 17.5 / 1,295 / 5,780 |
| `short-lanes-8192-warm` | 8,192 lanes, warm-up | 14.6 / 35.5 / 62.6 | 16.1 / 88.9 / 202 |

A second run of 8,192 lanes at 5,342/s (`short-lanes-8192-warm-r2`) gave 14.7 / 36.2 / 56.9.

The sections below describe the earlier, tuned version, which ran each workflow on Akka's Workflow component.

## Results

Workload W1a: a workflow of 3 sequential durable steps, each returning 128 bytes. The caller waits for the result. The maximum is the highest rate held for 10 minutes with no failures and a p99 of at most 1 s.

| | Akka, NVMe disks | Akka, gp3 disks | DBOS, gp3 (published) | Restate, gp3 (published) |
|---|---|---|---|---|
| **Maximum, workflows/s** | **9,282** | **7,172** | 2,849 | 20,198 |
| **100/s:** p50 / p99 / p99.9, ms | 18.9 / 27.5 / 33.2 | 23.7 / 30.9 / 38.6 | 17.6 / 22.9 / 39.3 | 10.7 / 13.2 / 14.5 |
| **75% of maximum:** rate | 6,962/s | 5,379/s | 2,137/s | 15,149/s |
| p50 / p99 / p99.9, ms | 31.0 / 292 / 376 | 40.9 / 122 / 214 | 23.8 / 40.5 / 67.8 | 28.2 / 53.8 / 81.6 |

The gp3 column is the one on the same disk type as the published results. There, Akka's maximum is 2.5 times that of DBOS and 36% of Restate's. DBOS and Restate have lower p50 and p99 than Akka at both load points.

Every passing run completed all its workflows, with exactly 3 step executions per workflow.

The published report also has Temporal, on the same gp3 disks:

| | Temporal, 6 server nodes | Temporal, 3 server nodes |
|---|---|---|
| **Maximum, workflows/s** | 977 | 522 |
| **100/s:** p50 / p99 / p99.9, ms | 131 / 221 / 263 | 140 / 220 / 286 |
| **75% of maximum:** rate | 733/s | 392/s |
| p50 / p99 / p99.9, ms | 136 / 302 / 769 | 169 / 385 / 575 |

### The same rate on both disk types

One-minute steps, p50 / p99 / p99.9 in ms:

| Rate | gp3 | NVMe |
|---|---|---|
| 2,000/s | 31.9 / 48.8 / 70.5 | 24.0 / 38.3 / 67.1 |
| 3,000/s | 34.0 / 63.5 / 85.5 | 25.3 / 56.7 / 215 |
| 4,500/s | 37.0 / 77.0 / 93.0 | 26.7 / 74.9 / 275 |
| 6,750/s | 48.9 / 293 / 507 | 30.0 / 119 / 299 |

### How the configuration got here

All on gp3 disks. The trials ran for 5 minutes at each fixed rate. Each trial adds to the one before, except that D drops C's `commit_delay`.

| Batch | Change | Outcome |
|---|---|---|
| `akka-w1a-18pods` | 18 pods of 2 CPUs, like DBOS | p99 4.5 s at 2,532/s |
| `trial-a` | 3 pods of 12 CPUs, the same 36 in total | 2,532/s passes, p99 83 ms |
| `trial-b` | `max_wal_size=64GB`, `checkpoint_timeout=30min`, `wal_compression=lz4` | p99 75 ms at 2,532/s; 3,300/s fails |
| `trial-c` | `commit_delay=300` | 3,300/s fails; not kept |
| `trial-d` | 120 database connections per pod instead of 20 | 3,300/s passes |
| `trial-e` | Two PostgreSQL primaries, split by workflow ID; Akka metrics off | 5,000/s passes; 6,500/s fails, p99 1.3 s |
| `tuned-final` | The same settings, full procedure | Maximum 7,172/s |
| `nvme-full` | NVMe disks | Maximum 9,282/s |

## Laptop runs of Akka and Restate

Both systems ran on one laptop as single nodes, without replication. This isolates the cost of flushing to disk before each acknowledgement. W1a, median latency in ms; each setting ran twice:

| Rate | Akka, flush on | Akka, flush off | Restate, flush on | Restate, flush off |
|---|---|---|---|---|
| 100/s | 28.8, 30.2 | 10.7, 9.7 | 40.3, 90.2 | 8.2, 8.6 |
| 500/s | failed, failed | 13.2, 11.8 | 60.3, 52.2 | 83.0, 9.3 |
| 1,000/s | failed, failed | 59.5, 42.4 | 146, 75.1 | 57.6, 12.2 |

Repeats differ by up to nine times, so only the large effects mean anything. Turning the flush off is not a safe setting for PostgreSQL; it was done only to measure the cost. On AWS the same effect was much smaller, about 5 ms per workflow.

[Every laptop result](docs/LAPTOP.md) also covers a first comparison in memory and a check of all eight workloads at 10 requests/s. In that check, two disk runs did not pass because they were too slow, with every step still run exactly once: W3b on Akka (p99 7.5 s) and W3a on Restate (p99 2.1 s).

## Limits of the comparison

1. **Each result comes from one run.** We have no measure of variation between runs, so small differences may be noise.
2. **The NVMe column is not like for like.** Nobody has published Restate or DBOS on these disks, and they might gain too.
3. **Akka was tuned.** It uses two PostgreSQL primaries and changed PostgreSQL settings. DBOS ran on one primary with the published settings, and might gain from the same changes.
4. **Durability differs.** Restate acknowledges once two zones have the record, without an fsync. PostgreSQL, under Akka and DBOS, also fsyncs on the primary first. The published rules allow this difference.
5. **"75% of maximum" is a different rate for each system.** Those rows do not compare equal load.
6. **Only W1a ran on AWS.** The other seven workloads, the 2-hour soak, overload, scale-out and failover tests have not been run there for Akka.
7. **Restate and DBOS were not rerun.** Their figures are from the published report of 2026-12-10.

## What the data shows

**The slow seconds barely move the median at moderate load, but matter near the maximum.** If every second were as calm as the ones with a p99 under 100 ms, the typical p50 would change as follows on NVMe:

| Rate | p50, all seconds | p50, calm seconds |
|---|---|---|
| 100/s | 18.9 ms | 18.9 ms |
| 6,962/s | 30.8 ms | 29.2 ms |
| 8,438/s | 72.1 ms | 38.4 ms |
| 9,282/s | 142 ms | 42.2 ms |

This is a correlation. At 8,438/s only 17 of 602 seconds were calm, and at 9,282/s only 2 of 601. It suggests that whatever causes the slow seconds also limits throughput. It does not explain the 18.9 ms at low load.

**Low-load latency is not mainly disk.** An fdatasync took about 20 µs on the NVMe disks, measured by hand and not stored here, yet p50 only fell from 23.7 to 18.9 ms. The rest is the round trip to a standby in another zone, PostgreSQL, Akka and the wait for the result.

**Latency is higher when almost idle.** On NVMe, p50 was 28.8 ms at 10/s and 18.9 ms at 100/s.

**On NVMe, p99 at 6,750/s switches between two levels.** In the 10-minute run, most 20-second windows have a p99 near 120 ms or near 300 ms, while p50 stays at 31 to 37 ms until the last window. See section 4 of the [statistics](docs/STATS.md).

**The slow seconds affect every load generator alike.** In each passing run, the three generators report similar p99s, so one bad zone or client is unlikely. The generators were not saturated in any passing run.

**Cold starts under full load are poor.** The benchmark excludes the 60 s warm-up, but the 6,962/s warm-up on NVMe had a p99 of 14 s, 4,792 retries and 13 seconds with a p99 above 1 s. Some requests took 60 s. Warm-ups in the maximum search, where the pods were already running, show no such errors at passing rates.

## Questions for review

**Cause of the slow seconds**
1. Is it autovacuum, Java garbage collection, replication stalls, or something else? Autovacuum and garbage collection are only suspects.
2. What in the runtime could produce p99 levels of about 120 and 300 ms?

**Work per workflow**
3. Each workflow makes 4 sequential commits: its start and 3 steps. Can a step's completion and the next step's start avoid waiting for one another?
4. Does the runtime's write to its list of running workflows have to finish before the workflow proceeds?
5. The runtime writes a snapshot of each workflow about 10 s after it completes. Can that be switched off for short workflows?

**Our implementation**
6. The endpoint polls for the result with [`WorkflowResults`](src/main/java/com/example/durable/application/WorkflowResults.java), pausing 2 ms or 1/15 of the elapsed wait, whichever is longer. This adds latency. Is there a way to wait for completion that adds no database writes?
7. Is [`SequentialWorkflow`](src/main/java/com/example/durable/application/SequentialWorkflow.java) how you would write this workload?

**Configuration**
8. With two databases, runtime 1.7.9 fails at startup with "duplicate metric name", so metrics are off. Is this a known bug?
9. Would more than two partitions help, and what limits throughput after that? The maximum only has to cover the three database servers' 48 vCPUs.
10. Are 3 large pods, 120 connections per pod and a 60% heap the right choices?

Questions 4 and 5 come from observing the runtime during development. The traces behind them are not in this repository.

## What was not recorded

The AWS runs have client-side data only: per-second latency and throughput, full latency histograms, retries and errors, step counts, and the configuration of each run. They do **not** have:

- Java garbage collection logs or profiles
- PostgreSQL wait events, vacuum or checkpoint logs, or replication lag
- Server CPU, disk or network use over time

The clusters have been shut down, so this cannot be recovered. **The next run should record all three**, at a fixed rate such as 6,750/s, where the two p99 levels are clear. Changing autovacuum settings on their own would then test that suspect.

## Contents

| Path | Contents |
|---|---|
| `src/`, `pom.xml` | The Akka service: SDK 3.7.4, all eight workloads |
| `aws/` | Scripts that run it on AWS with the published, unmodified orchestrator |
| `results/aws/` | Raw AWS results. **The folder is named `dbos` because Akka takes the DBOS slot in the orchestrator; every result in it is Akka's** |
| `results/flush/`, `results/compare/`, `results/check/` | Single-node laptop runs of Akka and Restate. `check` verifies correctness at a low rate. None of these are performance results to quote |
| `bench/` | Scripts for the laptop runs |
| `results/early-*/`, `results/pool80/` | The first laptop trials of Akka, with other settings. They are superseded and not comparable with anything else here |
| `analysis/` | Scripts that regenerate `docs/STATS.md` and `docs/LAPTOP.md` from the raw files |
| `specs/` | The specification, plan and research notes written before the AWS runs. Some details are out of date |

The raw files are unchanged except for two things: the AWS account number is a placeholder, and the Akka runtime's configuration dump and license notices are removed from the container logs.

Batch `lanes-8192-warm` is the same search as `lanes-8192-final`, without a license key. Every pod stopped after 15 minutes, during the 5,697/s step, so it is not a performance result.

Batch `akka-w1a-18pods` contains a run at 1,688/s with 132,167 failures. It is not a performance result: the service had no license key, and the runtime then stops after 15 minutes.

### Reproduce

Statistics: `py -3 analysis/stats.py > docs/STATS.md` (`python3` on Linux or macOS).

AWS: the scripts create billable servers. Before running them:

1. Replace the placeholder account `123456789012` in `aws/terraform-vars.sh`, and the profile and region in `aws/bench.sh`.
2. Put an Akka license key in `aws/state/license-key`, which git ignores.
3. Build the image with `mvn install -DskipTests -Pstandalone`.

Then, from `aws/`: `bash bench.sh up.sh 8 dbos` to create the cluster with an automatic shutdown after 8 hours, `bash bench.sh akka.sh license`, `bash bench.sh run.sh dbos WORKLOADS=w1a "POINTS=low max high" BATCH_ID=<name>`, and `bash bench.sh down.sh` to copy the results and delete everything. The automatic shutdown stops only the servers, so `down.sh` is always needed. `aws/akka/settings.sh` sets the disks, pods, databases and the form of W1a, lanes by default; the deployment refuses to start pods before the license secret exists; PostgreSQL settings are applied with `pg-tune.sh`.

The published benchmark is by Restate, under the Apache License 2.0.
