# Read-only: CPU per tier, PostgreSQL's commit rate and waits, and the latest results of the running batch.
aws eks update-kubeconfig --name bench-eks --alias bench >/dev/null
kubectl -n bench logs job/orch-dbos-ebs-akka-w1a-18pods --tail=-1 | grep -E '"offered_rate"|started \(' | tail -12 | grep -oE 'w1a/max/[^ ]*|job [^ ]* started|"(offered_rate|throughput|failed|p50_ms_max|p99_ms|pass|steps_match)":[^,}]*' | paste -sd' '
P=prometheus-monitoring-kube-prometheus-prometheus-0
q() { echo "-- $1"; kubectl -n monitoring exec $P -c prometheus -- promtool query instant http://localhost:9090 "$2" 2>/dev/null | sed -E 's/ @\[.*//' | sort | head -${3:-20}; }
q "server CPU cores (of 16 each)" 'sum by (pod) (rate(container_cpu_usage_seconds_total{namespace="dbos",container="postgres"}[1m]))'
q "Akka pods CPU: min, mean, max (limit 2)" 'min(sum by (pod) (rate(container_cpu_usage_seconds_total{namespace="dbos-app",container="app"}[1m]))) or label_replace(avg(sum by (pod) (rate(container_cpu_usage_seconds_total{namespace="dbos-app",container="app"}[1m]))),"k","mean","","") or label_replace(max(sum by (pod) (rate(container_cpu_usage_seconds_total{namespace="dbos-app",container="app"}[1m]))),"k","max","","")'
q "share of time Akka pods were held back by the CPU limit" 'max(rate(container_cpu_cfs_throttled_periods_total{namespace="dbos-app",container="app"}[1m]) / rate(container_cpu_cfs_periods_total{namespace="dbos-app",container="app"}[1m]))'
q "steps/s" 'sum(rate(bench_step_executions_total[1m]))'
L=$(kubectl -n dbos get endpoints postgres -o jsonpath='{.metadata.annotations.leader}' 2>/dev/null)
s() { kubectl -n dbos exec $L -c postgres -- psql -U postgres -h localhost -d bench -qAt -F ' | ' -c "$1"; }
S="select xact_commit, tup_inserted, (select wal_bytes from pg_stat_wal) from pg_stat_database where datname='bench'"
echo "-- commits, rows inserted, WAL bytes: 20 s apart"; s "$S"; sleep 20; s "$S"
echo "-- connections by state and wait"; s "select state, wait_event_type, wait_event, count(*) from pg_stat_activity where datname='bench' group by 1,2,3 order by 4 desc limit 10"
echo "-- tables"; s "select relname, n_tup_ins, n_tup_upd, n_tup_del from pg_stat_user_tables where n_tup_ins>0 order by n_tup_ins desc limit 10"
