# Starts a batch in the cluster. usage: run.sh <restate|dbos> [NAME=value...]   (dbos is Akka's place)
. /app/aws/prepare.sh
system="$1"; shift
bash /published/setup/orchestrator/start.sh "$STATE/$system.env" "$@"
