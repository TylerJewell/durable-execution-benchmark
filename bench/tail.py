"""Compare the slowest requests of several forms of W1a on Akka, at one rate, in interleaved rounds.

usage: tail.py LOADGEN_DIR OUT_DIR STORAGE RATE ROUNDS FORM [FORM ...]     FORM: a key of FORMS

Each run starts from empty storage and a new process. `cold` is the first 30 s of load once the service has started, and
`settled` 60 s after that and 30 s of climbing. The needs are those of compare.py. One JSON line per run in OUT_DIR/tail.jsonl.
"""
import json, os, sys, time
from pathlib import Path

import compare

FORMS = {
    "entity": ("w1a-entity", ""),
    "entity-no-recovery": ("w1a-entity", "-Dbenchmark.sequence-recovery=false"),
    "entity-warm": ("w1a-entity", "-Dbenchmark.warm-up=20s"),
    "lanes": ("w1a-lane", "-Dbenchmark.lanes=256 -Dbenchmark.lane-batch=1"),
    "lanes-batched": ("w1a-lane", "-Dbenchmark.lanes=16"),
}


def numbers(summary):
    phase = next(p for p in summary["phases"] if p.get("kind") == "measured")
    return {k: round(phase["latency"][k], 1) for k in ("p50_ms", "p99_ms", "p999_ms", "max_ms")} | {
        k: phase[k] for k in ("ok", "failed", "dropped", "retries")}


def commits():
    return int(compare.docker("exec", "bench-postgres", "psql", "-h", "127.0.0.1", "-U", "postgres", "-At", "-c",
                              "SELECT xact_commit FROM pg_stat_database WHERE datname = 'postgres'"))


def run(loadgen, out, storage, rate, form, round_):
    workload, options = FORMS[form]
    os.environ["AKKA_OPTS"] = options
    folder = out / form / str(round_)
    compare.clean()
    began = time.time()
    compare.start_akka(storage)
    # The service answers before it has finished starting, so a form that warms up would still be warming up.
    last, still = -1, 0
    while still < 3:
        now = compare.steps_run("akka")
        still, last = (still + 1 if now == last else 0), now
        time.sleep(1)
    row = {"form": form, "round": round_, "rate": rate, "storage": storage, "ready_s": round(time.time() - began)}
    before = compare.steps_run("akka")
    cold, _ = compare.load(loadgen, "akka", workload, rate, folder / "cold", 0, 30)
    commits_before = commits()
    settled, cores = compare.load(loadgen, "akka", workload, rate, folder / "settled", 30, 60)
    row["commits_per_request"] = round((commits() - commits_before) / sum(p["ok"] for p in settled["phases"]), 1)
    row |= {"cold": numbers(cold), "settled": numbers(settled), "cores": cores}
    ran = compare.steps_run("akka") - before
    row["steps_match"] = ran == 3 * sum(p["ok"] for s in (cold, settled) for p in s["phases"])
    print(json.dumps(row), flush=True)
    with open(out / "tail.jsonl", "a", encoding="utf-8") as f:
        f.write(json.dumps(row) + "\n")


def main():
    loadgen, out, storage, rate, rounds = Path(sys.argv[1]).resolve(), Path(sys.argv[2]), sys.argv[3], int(sys.argv[4]), int(sys.argv[5])
    out.mkdir(parents=True, exist_ok=True)
    try:
        for round_ in range(rounds):
            for form in sys.argv[6:]:
                run(loadgen, out, storage, rate, form, round_)
    finally:
        compare.clean()


if __name__ == "__main__":
    main()
