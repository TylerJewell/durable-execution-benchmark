"""Render results as one local HTML file. usage: report.py RESULTS_DIR [RESULTS_DIR ...]

Each folder holds the results.jsonl and config.json files that compare.py writes, and becomes one section named after the
folder. The report is written to report.html in the first one.
"""
import json, sys
from html import escape
from pathlib import Path

WORKLOADS = {
    "w1a": ("W1a", "3 steps in sequence"),
    "w1b": ("W1b", "10 steps in sequence"),
    "w2a": ("W2a", "3 remote steps in sequence"),
    "w2b": ("W2b", "10 remote steps in sequence"),
    "w3a": ("W3a", "8 parallel steps"),
    "w3a-in-step": ("W3a, grouped", "8 parallel functions in one step"),
    "w3b": ("W3b", "8 parallel branches of 3 steps"),
    "w4": ("W4", "8 remote sub-workflows of 3 steps"),
    "a1": ("A1", "counter updates, some actors busy"),
}
STORAGE = {"memory": "In memory", "disk": "Saved to disk"}
SYSTEMS = {"akka": "Akka", "restate": "Restate"}

DIFFERENCES = [
    ("Machine", "Everything runs on one laptop, so nothing is copied to a second machine. The published benchmark used three "
     "servers in three zones and stored each step in two of them. Do not compare these rates with the published ones."),
    ("Duration", "Each rate is measured for 30 seconds after 15 seconds at that rate. The published benchmark held its highest "
     "rate for 10 minutes."),
    ("Latency limit", "Every cell must answer 99% of requests within 1 second. The published rule allows more time to systems "
     "whose median without load is above 100 milliseconds."),
    ("Counters", "Actors are not created in advance. Both systems treat an unknown actor as ten zeros. The published benchmark "
     "created a million first."),
    ("Repeated updates", "Akka recognises a repeated counter update for one minute. The load generator repeats a request for at "
     "most 30 seconds."),
    ("Storage", "Akka keeps its data in PostgreSQL, a separate program that shares the processors. Restate has a store of its own. "
     "In memory, each keeps its files on a memory disk and does not flush them."),
    ("Languages", "Restate's application is written in TypeScript and Akka's in Java, so a difference between the systems "
     "includes a difference between the languages."),
    ("W3a on Akka", "The published rules count 8 steps in one execution. Akka's workflow has no call that runs steps in "
     "parallel, so each of the 8 is a child workflow."),
    ("W3a, grouped", "This form is not in the published benchmark and only Akka runs it. The 8 functions share one stored step, "
     "so a crash repeats those that had finished. The published rules do not allow that."),
    ("Not tested", "The published soak, overload, scaling and failure tests need several machines."),
]

CSS = """
.page{color-scheme:light;--surface:#fff;--ink:#191919;--muted:#666;--line:#e3e3e3;--akka:#257de0;--restate:#f47230}
@media (prefers-color-scheme:dark){.page{color-scheme:dark;--surface:#191919;--ink:#efefef;--muted:#9c9c9c;--line:#3a3a3a;--akka:#338ced;--restate:#e76624}}
*{box-sizing:border-box}
body{margin:0}
.page{background:var(--surface);color:var(--ink);font:16px/1.5 system-ui,sans-serif;min-height:100vh;padding:2rem 1rem}
main{max-width:62rem;margin:auto}
h1{font-size:1.8rem;line-height:1.2;margin:0 0 .5rem}h2{font-size:1.35rem;margin:2.5rem 0 .5rem}h3{font-size:1.05rem;margin:1.75rem 0 .5rem}
p{max-width:46rem;margin:.5rem 0}.muted{color:var(--muted)}
.legend span{margin-right:1.25rem}.legend i{display:inline-block;width:.75rem;height:.75rem;border-radius:2px;margin-right:.4rem}
.akka{background:var(--akka)}.restate{background:var(--restate)}
.group{display:grid;grid-template-columns:15rem 1fr;gap:1rem;align-items:center;padding:.55rem 0;border-top:1px solid var(--line)}
.group small{display:block;color:var(--muted)}
.bar{display:flex;align-items:center;gap:.5rem;height:18px;margin:2px 0;position:relative;font-size:.85rem;font-variant-numeric:tabular-nums}
.track{flex:1;display:flex;align-items:center;gap:.5rem}.track i{display:block;height:16px;border-radius:0 4px 4px 0;min-width:2px}
.bar:hover::after,.bar:focus::after{content:attr(data-tip);position:absolute;left:0;top:100%;z-index:1;background:var(--ink);color:var(--surface);padding:.35rem .6rem;border-radius:4px;width:max-content;max-width:100%}
.scroll{overflow-x:auto}table{border-collapse:collapse;font-size:.88rem;font-variant-numeric:tabular-nums;width:100%}
th,td{padding:.35rem .6rem;border-bottom:1px solid var(--line);text-align:right;white-space:nowrap}
th{color:var(--muted);font-weight:600}.l{text-align:left}
details{margin:1rem 0}summary{cursor:pointer}pre{overflow-x:auto;font-size:.8rem}
dt{font-weight:600;margin-top:.75rem}dd{margin:0;max-width:46rem}
@media (max-width:40rem){.group{grid-template-columns:1fr;gap:.25rem}}
"""


def outcome(rows):
    """The highest rate that passed in a cell, and what its confirming run found."""
    ramp = [r for r in rows if r["run"] == "ramp"]
    passed = [r for r in ramp if r["verdict"] == "pass"]
    stopped = next((r for r in ramp if r["verdict"] != "pass"), None)
    confirm = next((r for r in rows if r["run"] == "confirm"), None)
    return {"best": passed[-1] if passed else None, "stopped": stopped, "confirm": confirm, "lowest": ramp[0]["rate"] if ramp else None}


def status(o):
    if o is None:
        return "not measured"
    if not o["best"]:
        return f"{o['stopped']['verdict']} at the lowest rate, {o['lowest']:,}/s"
    if not o["confirm"]:
        return "no second run"
    return "confirmed" if o["confirm"]["verdict"] == "pass" else f"second run: {o['confirm']['verdict']}"


def ms(value):
    return f"{value:,.1f}" if value < 100 else f"{value:,.0f}"


def wins(cells, storage):
    """One sentence that counts the published workloads each system led on."""
    count = {"akka": 0, "restate": 0, "equal": 0}
    for w in WORKLOADS:
        pair = [cells.get((w, s, storage)) for s in SYSTEMS]
        if w != "w3a-in-step" and all(pair):
            a, r = (o["best"]["rate"] if o["best"] else 0 for o in pair)
            count["equal" if a == r else "akka" if a > r else "restate"] += 1
    total = sum(count.values())
    return (f"<b>{STORAGE[storage]}:</b> of {total} workloads, Akka passed a higher rate on {count['akka']}, Restate on "
            f"{count['restate']}, and both passed the same rate on {count['equal']}.")


def chart(cells, storage):
    highest = max([o["best"]["rate"] for (_, _, s), o in cells.items() if s == storage and o["best"]] or [1])
    groups = []
    for w, (name, what) in WORKLOADS.items():
        bars = []
        for s, label in SYSTEMS.items():
            o = cells.get((w, s, storage))
            if o is None:
                continue
            best = o["best"]
            rate = best["rate"] if best else 0
            tip = f"{label}: {rate:,} requests/s, 99% within {ms(best['p99_ms'])} ms, {status(o)}" if best else f"{label}: {status(o)}"
            bars.append(f'<div class="bar" tabindex="0" data-tip="{escape(tip)}"><div class="track"><i class="{s}" '
                        f'style="width:{85 * rate / highest:.2f}%"></i>{rate:,}</div></div>')
        if bars:
            groups.append(f'<div class="group"><div>{name}<small>{what}</small></div><div>{"".join(bars)}</div></div>')
    return "".join(groups)


def summary_table(cells, storage):
    body = []
    for w, (name, _) in WORKLOADS.items():
        for s, label in SYSTEMS.items():
            o = cells.get((w, s, storage))
            if o is None:
                continue
            b, stop = o["best"], o["stopped"]
            numbers = [f"{b['rate']:,}", ms(b["p50_ms"]), ms(b["p99_ms"]), f"{sum(v for k, v in b['cores'].items() if k != 'bench-loadgen'):.1f}"] if b else ["none", "", "", ""]
            ended = f"{stop['rate']:,}/s: {stop['verdict']}" if stop else "highest rate tried"
            body.append(f'<tr><td class="l">{name}</td><td class="l">{label}</td>' + "".join(f"<td>{n}</td>" for n in numbers)
                        + f'<td class="l">{ended}</td><td class="l">{status(o)}</td></tr>')
    return ('<div class="scroll"><table><thead><tr><th class="l">Workload</th><th class="l">System</th><th>Highest rate passed (requests/s)</th>'
            '<th>Median (ms)</th><th>99% within (ms)</th><th>Cores used</th><th class="l">Then</th><th class="l">Second run</th></tr></thead>'
            f'<tbody>{"".join(body)}</tbody></table></div>')


def all_rows(rows):
    fields = ["workload", "cell", "run", "rate", "verdict", "scheduled", "ok", "failed", "dropped", "retries", "p50_ms", "p99_ms",
              "max_ms", "send_lag_p99_ms", "steps_expected", "steps_run", "counters_ok"]
    head = "".join(f"<th>{f}</th>" for f in fields)
    body = "".join("<tr>" + "".join(f"<td>{escape(str(r.get(f, '')))}</td>" for f in fields) + "</tr>" for r in rows)
    return f'<div class="scroll"><table><thead><tr>{head}</tr></thead><tbody>{body}</tbody></table></div>'


def section(folder):
    rows = [json.loads(line) for line in (folder / "results.jsonl").read_text(encoding="utf-8").splitlines()]
    by_cell = {}
    for r in rows:
        by_cell.setdefault((r["workload"], *r["cell"].split("-")), []).append(r)
    cells = {key: outcome(found) for key, found in by_cell.items()}
    storages = [s for s in STORAGE if any(key[2] == s for key in cells)]
    parts = [f"<h2>Results: {escape(folder.name)}</h2>", *(f"<p>{wins(cells, s)}</p>" for s in storages)]
    for s in storages:
        parts += [f"<h3>{STORAGE[s]}: highest rate passed, in requests per second</h3>",
                  '<p class="legend"><span><i class="akka"></i>Akka</span><span><i class="restate"></i>Restate</span></p>',
                  chart(cells, s), f"<h3>{STORAGE[s]}: latency and processors at that rate</h3>", summary_table(cells, s)]
    configs = {}
    for path in sorted(folder.glob("*/config.json")):
        configs.setdefault(path.parent.name.split("-", 1)[1].removeprefix("in-step-"), path.read_text(encoding="utf-8"))
    parts.append(f"<details><summary>Every measured rate ({len(rows)})</summary>{all_rows(rows)}</details>")
    parts.append("<details><summary>Versions and configuration</summary>"
                 + "".join(f"<h3>{escape(c)}</h3><pre>{escape(text)}</pre>" for c, text in configs.items()) + "</details>")
    return "".join(parts)


def main():
    folders = [Path(a) for a in sys.argv[1:]]
    differences = "".join(f"<dt>{name}</dt><dd>{text}</dd>" for name, text in DIFFERENCES)
    page = f"""<!DOCTYPE html>
<html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>Durable execution on one laptop: Akka and Restate</title><style>{CSS}</style></head>
<body><div class="page"><main>
<h1>Durable execution on one laptop: Akka and Restate</h1>
<p>Both systems ran the workloads of Restate's public durable execution benchmark on the same processors, with the same load
generator. A rate passes when no request fails, at least 99% succeed, 99% are answered within 1 second, and no step was lost or
repeated. The highest rate that passed was run a second time from empty storage.</p>
<p class="muted">Rates rise in steps, so a system's real limit lies between the rate shown and the next one tried.</p>
{"".join(section(f) for f in folders)}
<h2>Differences from the published benchmark</h2><dl>{differences}</dl>
<p class="muted">The published benchmark: <a href="https://www.durable-execution-benchmarks.com/">durable-execution-benchmarks.com</a>,
code at commit 33562be. Restate's company wrote it.</p>
</main></div></body></html>"""
    out = folders[0] / "report.html"
    out.write_text(page, encoding="utf-8")
    print(out.resolve())


if __name__ == "__main__":
    main()
