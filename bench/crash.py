"""Kill Akka while it runs sequences, start it again, and check that every sequence that began has finished.

usage: crash.py [entity|lane] [REQUESTS]

`entity` runs each sequence on an entity of its own, `lane` on lanes, entities that hold many sequences each.

Nobody repeats a request, so what was unfinished at the kill can only be finished by the service itself. The check reads
the journal, because a request with the same ID would finish the sequence. Needs the images that compare.py needs.
"""
import os, sys, time

import compare

STEPS = 10
# How many sequences have how many step events. An entity's journal ID is its component's ID and its own. A lane's
# event lists the steps it stored, each with its sequence's ID, in JSON after a header of a few bytes.
COUNTS = {
    "entity": "SELECT n, count(*) FROM (SELECT count(*) AS n FROM journal WHERE persistence_id LIKE '%sequence|%' "
              "GROUP BY persistence_id) AS s GROUP BY n ORDER BY n",
    "lane": "SELECT n, count(*) FROM (SELECT step->>'id', count(*) AS n FROM journal, "
            "jsonb_array_elements(convert_from(substring(event_payload FROM position('\\x7b'::bytea IN event_payload)), "
            "'UTF8')::jsonb->'completed') AS step "
            "WHERE persistence_id LIKE 'lane|%' GROUP BY 1) AS s GROUP BY n ORDER BY n",
}


def counts(form):
    rows = compare.docker("exec", "bench-postgres", "psql", "-h", "127.0.0.1", "-U", "postgres", "-At", "-F", " ", "-c",
                          COUNTS[form])
    return {int(n): int(c) for n, c in (line.split() for line in rows.splitlines())}


def main(form, requests):
    # Lane recovery runs only when /w/seq is served by lanes.
    if form == "lane":
        os.environ["AKKA_OPTS"] = f"{os.environ.get('AKKA_OPTS', '')} -Dbenchmark.sequential-on-lane=true".strip()
    compare.clean()
    try:
        compare.start_akka("disk")
        # From a container, because the containers' network isn't reachable from a Windows or macOS host. Without a
        # request ID, each request is a sequence of its own. curl does not retry.
        compare.docker("run", "-d", "--name", "bench-loadgen", "--network", "host", "curlimages/curl", "-s", "-Z",
                       "--parallel-max", "64", "-m", "10", "-o", "/dev/null", "-X", "POST",
                       f"{compare.INGRESS['akka']}/{form}/w/seq/{STEPS}?[1-{requests}]")
        while counts(form).get(STEPS, 0) < requests / 20:
            time.sleep(0.1)
        compare.docker("kill", "-s", "KILL", "bench-akka")
        compare.docker("rm", "-f", "bench-loadgen")
        at_kill = counts(form)
        unfinished = sum(c for n, c in at_kill.items() if n < STEPS)
        print(f"begun {sum(at_kill.values())}, unfinished at the kill {unfinished}: {at_kill}", flush=True)
        if not unfinished:
            sys.exit("nothing was unfinished at the kill, so this run shows nothing")
        compare.docker("start", "bench-akka")
        started = time.time()
        while set(counts(form)) != {STEPS} and time.time() - started < 90:
            time.sleep(1)
        after = counts(form)
        print(f"{time.time() - started:.0f} s after the restart: {after}")
        if after != {STEPS: sum(at_kill.values())}:
            sys.exit("some sequences did not finish, or a step was stored twice")
    finally:
        compare.clean()


if __name__ == "__main__":
    main(sys.argv[1] if len(sys.argv) > 1 else "entity", int(sys.argv[2]) if len(sys.argv) > 2 else 20000)
