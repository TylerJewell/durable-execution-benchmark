#!/usr/bin/env bash
# Compares settings on the cluster: 5 minutes at each rate, each from freshly started pods.
# usage: trial.sh <batch> "<rates>" [NAME=value...]
set -euo pipefail
cd "$(dirname "$0")"
batch="$1" rates="$2"; shift 2
bash bench.sh run.sh dbos WORKLOADS=w1a POINTS=fixed "FIXED_RATES=$rates" "BATCH_ID=$batch" "$@" </dev/null | tail -1
bash bench.sh wait.sh "orch-dbos-ebs-$batch" 200 </dev/null | grep -E 'offered_rate|failed runs|Complete|Failed'
bash bench.sh akka.sh kubectl -n dbos-app get pods --no-headers </dev/null | awk '{r+=$4} END {print "pod restarts:", r+0}'
