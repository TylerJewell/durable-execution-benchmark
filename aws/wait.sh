# Waits until a batch ends and prints its result lines. usage: wait.sh <job>
aws eks update-kubeconfig --name bench-eks --alias bench >/dev/null
while :; do
  s="$(kubectl -n bench get job "$1" -o jsonpath='{.status.conditions[?(@.status=="True")].type}')" || true
  case "$s" in *Complete*|*Failed*) break ;; esac; sleep 20
done
echo "$s"; kubectl -n bench logs "job/$1" --tail=-1 | grep -vE 'quiet \(' | tail -${2:-25} | cut -c1-420
