"""Compare Akka and Restate on one machine: raise the request rate until one fails, then confirm the highest that passed.

usage: compare.py LOADGEN_DIR OUT_DIR WORKLOAD CELL RATE [RATE ...]
WORKLOAD: w1a w1b w2a w2b w3a w3b w4 a1, or w3a-in-step: w3a with the 8 steps inside one durable step (Akka only),
          or w1a-entity w1b-entity: the steps on an entity instead of a workflow (Akka only)
CELL: akka-memory | restate-memory | akka-disk | restate-disk
AKKA_OPTS in the environment adds JVM options to both Akka processes. They are recorded with the results.

LOADGEN_DIR holds `loadgen`, built for linux/amd64 from loadgen/ of github.com/restatedev/durable-execution-benchmark.
The image bench-restate-app is built from that repository's restate/, and durable-execution from this project:
  mvn install -DskipTests -Pstandalone

Everything runs in containers on the Docker host's network. All containers of a system share the CPUs in SYSTEM_CPUS;
the load generator has its own. Each run starts from empty storage:
  memory  Akka: Postgres on tmpfs, fsync off. Restate: data directory on tmpfs, log WAL fsync off.
  disk    Akka: Postgres on a volume. Restate: a volume. Both flush to disk, their default.
Both run remote steps and sub-workflows in a second application process. A1 starts with no actors instead of 1M
preloaded ones: both systems treat an unknown actor as all zeros.

Verdicts, one JSON line per rate in OUT_DIR/results.jsonl:
  pass     p99 at most 1 s, at least 99% of requests ok, none failed or dropped
  fail     that rule is not met
  invalid  the load generator was late or ended without a result, so the rate says nothing about the system
  wrong    steps were lost or repeated, or a counter doesn't match the acknowledged updates
"""
import json, os, re, subprocess, sys, time
from pathlib import Path

SYSTEM_CPUS, LOADGEN_CPUS = "0-13", "14-19"
WARMUP_S, RAMP_S, MEASURE_S, CLIMB_S = 60, 15, 30, 15
MAX_SEND_LAG_MS = 100
STEPS = {"w1a": 3, "w1b": 10, "w1a-entity": 3, "w1b-entity": 10, "w1a-lane": 3, "w1b-lane": 10, "w2a": 3, "w2b": 10, "w3a": 8, "w3a-in-step": 8, "w3b": 24, "w4": 24}
# Other forms of a workload on Akka, each under its own path
VARIANTS = {"-in-step": "/in-step", "-entity": "/entity", "-lane": "/lane"}
CONTAINERS = {"akka": ["bench-akka", "bench-akka-branch", "bench-postgres"],
              "restate": ["bench-restate", "bench-restate-app", "bench-restate-branch"]}
INGRESS = {"akka": "http://127.0.0.1:9000", "restate": "http://127.0.0.1:8080"}


def docker(*args, check=True):
    r = subprocess.run(["docker", *map(str, args)], capture_output=True, text=True, encoding="utf-8")
    if check and r.returncode:
        sys.exit(f"docker {' '.join(map(str, args))}\n{r.stderr}")
    return r.stdout.strip()


def start(name, *args):
    docker("run", "-d", "--name", name, "--network", "host", "--cpuset-cpus", SYSTEM_CPUS,
           "--ulimit", "nofile=200000:200000", *args)


def clean():
    docker("rm", "-f", "-v", *CONTAINERS["akka"], *CONTAINERS["restate"], "bench-loadgen", check=False)


def wait_until(what, probe):
    for _ in range(90):
        if probe():
            return
        time.sleep(1)
    sys.exit(f"{what} didn't become ready")


def curl(*args):
    return docker("run", "--rm", "--network", "host", "curlimages/curl", "-s", "-m", "10", *args, check=False)


def start_akka(storage):
    memory = storage == "memory"
    start("bench-postgres", *(["--tmpfs", "/var/lib/postgresql"] if memory else []), "-e", "POSTGRES_PASSWORD=postgres",
          "postgres:18", *(["-c", "fsync=off"] if memory else []))
    # Over TCP, because the image's setup phase already answers on the Unix socket.
    wait_until("Postgres", lambda: "accepting" in docker("exec", "bench-postgres", "pg_isready", "-h", "127.0.0.1", check=False))
    docker("exec", "bench-postgres", "createdb", "-h", "127.0.0.1", "-U", "postgres", "branch")
    options = f"-Dakka.runtime.call-home.enabled=false {os.environ.get('AKKA_OPTS', '')}".strip()
    common = ["-e", "STANDALONE_SINGLE_NODE=true", "-e", "DB_HOST=127.0.0.1", "-e", "DB_PASSWORD=postgres"]
    start("bench-akka", *common, "-e", "BRANCH_URL=http://127.0.0.1:9010", "-e", f"JAVA_TOOL_OPTIONS={options}",
          "durable-execution:latest")
    start("bench-akka-branch", *common, "-e", "DB_DATABASE=branch", "-e", "HTTP_PORT=9010", "-e", "USER_SERVICE_PORT=8081",
          "-e", "METRICS_PORT=9091", "-e", "OTC_CONTAINER_PORT=13134", "-e", "REMOTING_PORT=25521", "-e", "MANAGEMENT_PORT=8559",
          "-e", f"JAVA_TOOL_OPTIONS=-Dakka.remote.artery.canonical.port=25521 {options}", "durable-execution:latest")
    wait_until("Akka", lambda: "step-2" in curl("-X", "POST", "http://127.0.0.1:9000/w/seqRemote/3"))


def start_restate(storage):
    data = ["--tmpfs", "/restate-data", "-e", "RESTATE_LOG_SERVER__ROCKSDB_DISABLE_WAL_FSYNC=true",
            "-e", "RESTATE_BIFROST__LOCAL__ROCKSDB_DISABLE_WAL_FSYNC=true"] if storage == "memory" else ["-v", "/restate-data"]
    start("bench-restate-app", "-e", "NODE_PROCESSES=6", "bench-restate-app")
    start("bench-restate-branch", "-e", "NODE_PROCESSES=6", "-e", "RESTATE_SERVICES=Branch", "-e", "PORT=9081",
          "-e", "METRICS_PORT=9465", "bench-restate-app")
    start("bench-restate", *data, "-e", "RESTATE_DISABLE_TELEMETRY=true", "ghcr.io/restatedev/restate:1.8.2-rc.1")
    for port in (9080, 9081):
        wait_until("Restate", lambda: '"id"' in curl("http://127.0.0.1:9070/deployments", "-H", "content-type: application/json",
                                                     "-d", f'{{"uri":"http://127.0.0.1:{port}"}}'))
    wait_until("Restate's service", lambda: "step-2" in curl(
        "http://127.0.0.1:8080/W/seqRemote", "-H", "content-type: application/json", "-d", "3"))


def variant(workload):
    """The published workload's name, and the path prefix of the form of it to run."""
    for suffix, path in VARIANTS.items():
        if workload.endswith(suffix):
            return workload.removesuffix(suffix), path
    return workload, ""


def target(system, workload):
    if system == "restate":
        return ["--system", "restate", "--restate-ingress", INGRESS["restate"], "--restate-scope", "request"]
    return ["--system", "dbos", "--dbos-url", INGRESS["akka"] + variant(workload)[1]]


def steps_run(system):
    """Steps run so far, in both application processes."""
    if system == "akka":
        return sum(int(curl(f"http://127.0.0.1:{port}/checks/steps")) for port in (9000, 9010))
    metrics = curl("http://127.0.0.1:9464/metrics", "http://127.0.0.1:9465/metrics")
    return round(sum(float(v) for v in re.findall(r"^bench_step_executions_total(?:\{[^}]*\})? (\S+)", metrics, re.M)))


def cpu_usage(names):
    """CPU cores in use now, per container."""
    stats = docker("stats", "--no-stream", "--format", "{{.Name}} {{.CPUPerc}}", *names).splitlines()
    return {n: round(float(c.rstrip("%")) / 100, 1) for n, c in map(str.split, stats)}


def settle(system):
    """Waits until the system has no backlog: three readings below 1 core in a row, for at most 2 minutes."""
    quiet, deadline = 0, time.time() + 120
    while quiet < 3 and time.time() < deadline:
        quiet = quiet + 1 if sum(cpu_usage(CONTAINERS[system]).values()) < 1 else 0
    return quiet == 3


def load(loadgen, system, workload, rate, out, warmup, measure):
    """Runs the load generator. Returns its summary, None if it ended without one, and the cores used meanwhile."""
    out.mkdir(parents=True, exist_ok=True)
    for old in ("summary.json", "a1-acks.csv"):
        (out / old).unlink(missing_ok=True)
    docker("rm", "-f", "bench-loadgen", check=False)
    docker("run", "-d", "--name", "bench-loadgen", "--network", "host", "--cpuset-cpus", LOADGEN_CPUS,
           "--ulimit", "nofile=200000:200000", "-v", f"{loadgen}:/lg:ro", "-v", f"{out.resolve()}:/out", "alpine:3",
           "/lg/loadgen", "run", *target(system, workload), "--workload", variant(workload)[0], "--rate", rate,
           "--warmup", f"{warmup}s", "--duration", f"{measure}s", "--drain", "30s", "--request-deadline", "30s", "--out", "/out")
    time.sleep(warmup + measure / 2)
    # A container that has ended has no statistics.
    running = docker("ps", "--format", "{{.Names}}").splitlines()
    cores = cpu_usage([n for n in [*CONTAINERS[system], "bench-loadgen"] if n in running])
    exit_code = docker("wait", "bench-loadgen")
    (out / "loadgen.log").write_text(f"{docker('logs', 'bench-loadgen', check=False)}\nexit code {exit_code}\n", encoding="utf-8")
    summary = out / "summary.json"
    return json.loads(summary.read_text()) if summary.exists() else None, cores


def steps_match(steps_per_request, summary, run):
    """Every completed request ran each step once. One that failed, or never ended, may have run any part of its steps."""
    ok = sum(p["ok"] for p in summary["phases"])
    unknown = sum(p["failed"] for p in summary["phases"]) + summary["unfinished"]
    return ok * steps_per_request <= run <= (ok + unknown) * steps_per_request


def verdict(phase, correct):
    """The verdict on a measured phase, whose steps or counters were found correct or not."""
    if phase is None:
        return "invalid"
    if not correct:
        return "wrong"
    latency = phase.get("latency") or {}
    if (phase["failed"] or phase["dropped"] or not phase["ok"] or phase["ok"] < 0.99 * phase["scheduled"]
            or latency["p99_ms"] > 1000):
        return "fail"
    return "invalid" if phase["send_lag"]["p99_ms"] > MAX_SEND_LAG_MS else "pass"


def counters_match(loadgen, system, folders):
    """Compares every counter with the updates acknowledged since the system started, from empty storage."""
    args = [a for i, f in enumerate(folders) for a in ("-v", f"{f.resolve()}:/acks/{i}:ro")]
    acks = ",".join(f"/acks/{i}/a1-acks.csv" for i in range(len(folders)))
    r = subprocess.run(["docker", "run", "--rm", "--network", "host", "-v", f"{loadgen}:/lg:ro", *args, "alpine:3", "/lg/loadgen",
                        "verify", "--system", "restate", "--restate-ingress", INGRESS[system], "--acks", acks, "--out", "/tmp"],
                       capture_output=True, text=True, encoding="utf-8")
    (folders[-1] / "verify.log").write_text(r.stdout + r.stderr, encoding="utf-8")
    return r.returncode == 0


def configuration(system):
    """Image, command and settings of each container, as started."""
    found = {}
    for name in CONTAINERS[system]:
        c = json.loads(docker("inspect", name))[0]
        found[name] = {"image": c["Config"]["Image"], "image_id": c["Image"], "env": sorted(c["Config"]["Env"]),
                       "command": [*(c["Config"]["Entrypoint"] or []), *(c["Config"]["Cmd"] or [])],
                       "cpus": c["HostConfig"]["CpusetCpus"], "tmpfs": c["HostConfig"].get("Tmpfs"),
                       "volumes": [m["Destination"] for m in c["Mounts"]]}
    return {"containers": found, "host": docker("info", "--format", "{{.OperatingSystem}}, {{.NCPU}} CPUs, {{.MemTotal}} bytes"),
            "measured_at": time.strftime("%Y-%m-%dT%H:%M:%S%z")}


class Cell:
    """One workload on one system and storage."""

    def __init__(self, loadgen, out, workload, cell):
        self.loadgen, self.out, self.workload, self.cell = loadgen, out, workload, cell
        self.system, self.storage = cell.split("-")
        self.folder = out / f"{workload}-{cell}"
        self.loaded = []

    def start(self, warmup_rate, run):
        clean()
        {"akka": start_akka, "restate": start_restate}[self.system](self.storage)
        self.loaded = []
        self.load(warmup_rate, f"{run}/warmup", 1, WARMUP_S)

    def load(self, rate, name, warmup, measure):
        folder = self.folder / name
        result = load(self.loadgen, self.system, self.workload, rate, folder, warmup, measure)
        if result[0]:
            self.loaded.append(folder)
        return result

    def measure(self, rate, run):
        settled = settle(self.system)
        counting = self.workload in STEPS
        before = steps_run(self.system) if counting else 0
        summary, cores = self.load(rate, f"{run}/{rate}", RAMP_S, MEASURE_S)
        row = {"workload": self.workload, "cell": self.cell, "run": run, "rate": rate, "settled": settled, "cores": cores}
        phase, correct = None, None
        if summary:
            phase = next(p for p in summary["phases"] if p.get("kind") == "measured")
            latency = phase.get("latency") or {}
            row |= {k: phase[k] for k in ("scheduled", "ok", "failed", "dropped", "retries")}
            row |= {k: round(latency.get(k, 0), 1) for k in ("p50_ms", "p99_ms", "p999_ms", "max_ms")}
            row |= {"throughput": round(phase["throughput"]), "send_lag_p99_ms": round(phase["send_lag"]["p99_ms"], 1)}
            if counting:
                ran = steps_run(self.system) - before
                correct = steps_match(STEPS[self.workload], summary, ran)
                row |= {"steps_expected": STEPS[self.workload] * sum(p["ok"] for p in summary["phases"]), "steps_run": ran}
            else:
                correct = counters_match(self.loadgen, self.system, self.loaded)
                row["counters_ok"] = correct
        row["verdict"] = verdict(phase, correct)
        print(json.dumps(row), flush=True)
        with open(self.out / "results.jsonl", "a", encoding="utf-8") as f:
            f.write(json.dumps(row) + "\n")
        return row["verdict"]

    def forget_earlier_rows(self):
        results = self.out / "results.jsonl"
        if results.exists():
            rows = results.read_text(encoding="utf-8").splitlines()
            kept = [r for r in rows if (json.loads(r)["workload"], json.loads(r)["cell"]) != (self.workload, self.cell)]
            results.write_text("".join(r + "\n" for r in kept), encoding="utf-8")

    def save_logs(self, run):
        for name in CONTAINERS[self.system]:
            log = subprocess.run(["docker", "logs", "--tail", "200", name], capture_output=True, text=True, encoding="utf-8")
            (self.folder / run / f"{name}.log").write_text(log.stdout + log.stderr, encoding="utf-8")

    def compare(self, rates):
        self.folder.mkdir(parents=True, exist_ok=True)
        self.forget_earlier_rows()
        passed, last = [], None
        self.start(rates[0], "ramp")
        (self.folder / "config.json").write_text(json.dumps(configuration(self.system), indent=1), encoding="utf-8")
        for rate in rates:
            last = self.measure(rate, "ramp")
            if last != "pass":
                break
            passed.append(rate)
        self.save_logs("ramp")
        if passed:
            # The same climb, unmeasured, because a Java process that skipped it would still be compiling its code.
            self.start(rates[0], "confirm")
            for rate in passed[:-1]:
                settle(self.system)
                self.load(rate, f"confirm/{rate}", 1, CLIMB_S)
            confirmed = self.measure(passed[-1], "confirm")
            self.save_logs("confirm")
            last = "invalid" if confirmed == "invalid" else last
        return last


def main():
    loadgen, out, workload, cell = Path(sys.argv[1]).resolve(), Path(sys.argv[2]), sys.argv[3], sys.argv[4]
    try:
        last = Cell(loadgen, out, workload, cell).compare([int(r) for r in sys.argv[5:]])
    finally:
        clean()
    if last == "invalid":
        sys.exit(f"{workload} {cell}: not finished, the load generator could not measure it")


if __name__ == "__main__":
    main()
