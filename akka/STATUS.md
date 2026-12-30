# Akka entry: status, history and plan

Status as of 2026-12-30.

## Rules for this work

- The results are untuned. Pod sizes, CPU limits, JVM flags, connection pools and database settings stay unchanged.
- Any public Akka SDK component may be used. Choosing components is not tuning.
- Results are compared on p99.9 latency, in three columns: Restate, Akka (lanes), DBOS.
- No pull request goes to restatedev/durable-execution-benchmark until the owner decides the work is ready.
- The real AWS account number is never committed. `aws/terraform-vars.sh` keeps the placeholder 123456789012. Swap the real number in only to run `up.sh` or `down.sh`, then restore the placeholder.

## History

- **W1a (sequential):**
  - The design uses Event Sourced Entity lanes: 8,192 lanes, LaneRecovery timers, a 30 s warm-up, and 2-minute dedupe of finished sequences.
  - The run is complete, and the results are in the README.
- **W1b:** the search run, a high-rate rerun and a crash run (crash2) are all published in the README.

  | | Restate | Akka | DBOS |
  |---|---|---|---|
  | Max | 11,751 | 2,532 | 1,419 |
  | 100/s, p50 / p99 / p99.9 ms | 21.7 / 27.1 / 28.9 | 31.2 / 40.6 / 69.8 | 48.1 / 61.2 / 71.9 |
  | 75% of max, p50 / p99 / p99.9 ms | 63.0 / 122 / 170 | 44.5 / 94.7 / 125.5 | 61.9 / 97.5 / 225 |

- **A1 (counters):** the first AWS run failed.
  - **Counter check:** the published check read DBOS's table, which Akka never writes. `aws/prepare.sh` now points the check at `POST /Counter/<id>/get`. This fix has not been tested on AWS.
  - **1-minute steps:** passed up to 12,819/s with p99 at 14.5 ms.
  - **10-minute holds:** from about 2,500/s down, about 13% of requests failed in every hold.
    - The hot entities were stuck. One had 13,800 events and a 211 KB snapshot, and reads of it timed out.
    - The database was commit-bound at about 2,970 commits/s.
    - The root cause was not confirmed.
  - **At 100/s:**

    | | Restate | Akka | DBOS |
    |---|---|---|---|
    | p50 / p99 ms | 5.8 / 7.7 | 6.1 / 8.1 | 17.8 / 26.8 |

  - **Change since then:** `Counters` now keeps request IDs for 1 to 2 minutes, as hashes in two 60-second generations, which bounds snapshot size. On a laptop, 8,000 writes to one key all succeeded, and the counts were correct.

## Plan

1. Rerun A1 on AWS with the new `Counters` and debug logging for the counter entity. If it passes, add A1 to the README and the PR.
2. Design and run W2a, W2b, W3a, W3b and W4 with the same untuned approach.
3. Then S2, S3, S4, F1a, F1b, F2a and F2b.

Start a cluster only when the teardown is certain: AWS SSO sessions expire.
