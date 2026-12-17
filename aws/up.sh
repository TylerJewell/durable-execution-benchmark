# Creates the AWS cluster and installs the named systems. Run it again with more systems to add them.
# usage: up.sh <hours until the automatic shutdown> <restate|dbos> ...   (dbos is Akka's place)
bash /app/aws/deadline.sh set "${1:?hours}"
shift
STACKS="${*:?systems}"
. /app/aws/prepare.sh
. /app/aws/terraform-vars.sh
[ -f "$STATE/started" ] || date -u +%FT%TZ >"$STATE/started"
log "creating the cluster"
tf init -input=false >/dev/null
tf apply -input=false -auto-approve -var-file="$STATE/bench.tfvars"
cd /published
BENCH_TAGS=bench=durable-exec bash setup/cluster.sh
[ -f "$STATE/restate.env" ] || bash "$AWS_DIR/images.sh"
for system in $STACKS; do
  set -a; . "$STATE/$system.env"; set +a
  case $system in restate) bash restate/setup/restate.sh operator ;; dbos) bash dbos/setup/dbos.sh install ;; esac
done
log "ready"
