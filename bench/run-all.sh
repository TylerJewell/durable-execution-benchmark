#!/usr/bin/env bash
# Every workload on every cell, one after the other. usage: run-all.sh LOADGEN_DIR OUT_DIR RATE [RATE ...]
# Finished cells are skipped, so an interrupted run can be started again. A cell that the load generator could not
# measure is not finished.
cd "$(dirname "$0")/.." || exit 1
loadgen=$1 out=$2; shift 2
export PYTHONIOENCODING=utf-8
unfinished=0
for workload in w1a w1b w2a w2b w3a w3a-in-step w3b w4 a1; do
  for cell in akka-memory restate-memory akka-disk restate-disk; do
    [[ $workload == *-in-step && $cell == restate-* ]] && continue
    [[ -e $out/$workload-$cell/done ]] && continue
    if py -3 bench/compare.py "$loadgen" "$out" "$workload" "$cell" "$@"; then
      touch "$out/$workload-$cell/done"
    else
      unfinished=$((unfinished + 1))
    fi
  done
done
echo "cells not finished: $unfinished"
exit $((unfinished > 0))
