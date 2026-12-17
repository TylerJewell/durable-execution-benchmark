# Runs a command of Akka's system script from this machine. usage: akka.sh reset default | verify | license | kubectl ...
. /app/aws/prepare.sh
aws eks update-kubeconfig --name bench-eks --alias bench >/dev/null
set -a; . "$STATE/dbos.env"; set +a
if [ "$1" = license ]; then # puts state/license-key into the cluster
  kubectl -n dbos-app create secret generic akka-license --from-file=key="$STATE/license-key" --dry-run=client -o yaml | kubectl apply -f -
elif [ "$1" = kubectl ]; then shift; kubectl "$@"; else bash /published/dbos/setup/dbos.sh "$@"; fi
