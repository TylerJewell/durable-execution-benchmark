# Sets PostgreSQL parameters on all three servers through Patroni, which keeps them across resets.
# usage: pg-tune.sh NAME=value...   (NAME=null returns to the published value)
. /app/aws/prepare.sh
aws eks update-kubeconfig --name bench-eks --alias bench >/dev/null
. /app/aws/akka/settings.sh
for PG in $DB_CLUSTERS; do
leader="$(kubectl -n dbos get endpoints "$PG" -o jsonpath='{.metadata.annotations.leader}' 2>/dev/null)"
args=(); names=
for kv in "$@"; do args+=(-p "$kv"); names+="'${kv%%=*}',"; done
kubectl -n dbos exec "$leader" -c postgres -- patronictl -c /home/postgres/patroni.yml edit-config --force "${args[@]}"
sleep 20 # Patroni applies a change within its 10 s loop
for i in 0 1 2; do
  kubectl -n dbos exec "$PG-$i" -c postgres -- psql -U postgres -h localhost -qAt -F ' ' -c \
    "select '$PG-$i', name, current_setting(name), case when pending_restart then 'NEEDS A RESTART' else '' end from pg_settings where name in (${names%,}) order by name"
done
done
