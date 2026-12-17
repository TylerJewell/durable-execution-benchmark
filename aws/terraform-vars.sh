# Sourced after prepare.sh, with STACKS set (restate, dbos or both): writes the Terraform variables. Access to the cluster's API is limited to this machine's address.
. "$AWS_DIR/akka/settings.sh"
ACCOUNT="$(aws sts get-caller-identity --query Account --output text)"
[ "$ACCOUNT" = 123456789012 ] || { echo "wrong AWS account $ACCOUNT" >&2; exit 1; }
cat >"$STATE/bench.tfvars" <<T
allowed_account_ids     = ["$ACCOUNT"]
az_ids                  = ["use1-az1", "use1-az2", "use1-az4"]
tags                    = { bench = "durable-exec" }
results_bucket          = "bench-durable-results-$ACCOUNT"
restate_snapshot_bucket = "bench-durable-snapshots-$ACCOUNT"
api_public_cidrs        = ["$(curl -fsS https://checkip.amazonaws.com)/32"]
stacks                  = { $(for s in $STACKS; do printf '%s = "%s", ' "$s" "$DISKS"; done) }
T
