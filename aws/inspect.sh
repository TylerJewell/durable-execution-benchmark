# Read-only: resource use by minute, and results over time, for a finished trial. usage: inspect.sh <batch> "<rates>" <minutes back>
aws eks update-kubeconfig --name bench-eks --alias bench >/dev/null
P=prometheus-monitoring-kube-prometheus-prometheus-0; E=$(date -u +%FT%TZ); S=$(date -u -d "-$3 min" +%FT%TZ)
r() { echo "-- $1"; kubectl -n monitoring exec $P -c prometheus -- promtool query range --start=$S --end=$E --step=60s http://localhost:9090 "$2" 2>/dev/null | grep -oE '^[0-9.e+-]+ @' | awk '{printf "%.4g ",$1} END{print ""}'; }
r "steps/s" 'sum(rate(bench_step_executions_total[1m]))'
r "primary cores" 'max(sum by (pod)(rate(container_cpu_usage_seconds_total{namespace="dbos",container="postgres"}[1m])))'
r "akka mean cores" 'avg(sum by (pod)(rate(container_cpu_usage_seconds_total{namespace="dbos-app",container="app"}[1m])))'
r "akka max cores" 'max(sum by (pod)(rate(container_cpu_usage_seconds_total{namespace="dbos-app",container="app"}[1m])))'
r "akka throttled, mean" 'avg(rate(container_cpu_cfs_throttled_periods_total{namespace="dbos-app",container="app"}[1m]) / rate(container_cpu_cfs_periods_total{namespace="dbos-app",container="app"}[1m]))'
r "disk MB/s, max" 'max(rate(node_disk_written_bytes_total[1m]))/1e6'
r "disk writes/s, max" 'max(rate(node_disk_writes_completed_total[1m]))'
L=$(kubectl -n dbos get endpoints postgres -o jsonpath='{.metadata.annotations.leader}' 2>/dev/null)
echo "checkpoints per minute: $(kubectl -n dbos logs $L --since="$3m" | grep 'checkpoint starting' | cut -c12-16 | sort | uniq -c | paste -sd' ')"
. /app/aws/prepare.sh >/dev/null 2>&1; set -a; . "$STATE/dbos.env"; set +a
for r in $2; do
  b=s3://$RESULTS_BUCKET/dbos/ebs/standard/$1/w1a/fixed-$r/main
  aws s3 cp --only-show-errors $b/merged/intervals.csv /tmp/i.csv; aws s3 cp --only-show-errors $b/evaluation.json /tmp/e.json
  jq -c '{latency: (.latency|{p50_ms,p90_ms,p99_ms,p999_ms,max_ms}), step_executions, step_executions_expected}' /tmp/e.json
  echo "$r by 30 s (phase ok p50 p99 max):"; awk -F, 'NR>1 && (NR-2)%30==0 {printf "%s %s %d %d %d | ",$2,$3,$6,$7,$8} END{print ""}' /tmp/i.csv
done
