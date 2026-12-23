# Sourced by the other scripts: the published benchmark in /published, with Akka's scripts in place of DBOS's.
# Terraform's state is kept in aws/state on this machine, not in a bucket.
set -euo pipefail
AWS_DIR=/app/aws STATE=/app/aws/state
mkdir -p "$STATE"
S=/published/dbos/setup
# The published functions name the one PostgreSQL cluster, `postgres`. Here they act on the cluster that $PG names.
[ -f "$S/published.sh" ] || sed -e '/^case "\${1:-}" in/,$d' -e 's#get endpoints postgres #get endpoints "$PG" #' \
  -e 's#reinit postgres #reinit "$PG" #' -e 's#statefulset/postgres #statefulset/"$PG" #' \
  -e 's#^wait_cluster()#wait_one_cluster()#' "$S/dbos.sh" >"$S/published.sh"
cp "$AWS_DIR"/akka/{dbos.sh,settings.sh,app.yaml,access.yaml} "$S/"
# The A1 check reads DBOS's counters from its table, which Akka never writes. Akka answers the request Restate's
# check sends, POST /Counter/<id>/get, so the check reads Akka's counters that way.
sed -i 's#"verify --system \$SYSTEM \$TARGET_ARGS #"verify --system restate --restate-ingress http://dbos-app.$APP_NS.svc.cluster.local:3000 #' \
  /published/setup/orchestrator/orchestrate.sh
cat >/published/setup/terraform/local_override.tf <<'T'
terraform {
  backend "local" { path = "/app/aws/state/terraform.tfstate" }
}
resource "aws_s3_bucket" "results" { force_destroy = true }
T
log() { echo "== $(date -u +%H:%M:%S) $*"; }
tf() { terraform -chdir=/published/setup/terraform "$@"; }
