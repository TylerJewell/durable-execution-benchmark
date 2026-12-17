# Builds the images on the cluster and writes one environment file per system.
. /app/aws/prepare.sh
cd /published
. "$AWS_DIR/akka/settings.sh"
case $DISKS in ebs) class=gp3-data ;; local) class=local-nvme ;; esac
tf init -input=false >/dev/null
ecr="$(tf output -json ecr)"; repo() { jq -r --arg k "$1" '.[$k]' <<<"$ecr"; }
# the Akka image's own Dockerfile and files, as `mvn install -Pstandalone` left them
akka="$(bash setup/build-image.sh "$(repo dbos-app)" /app/target/docker/durable-execution/latest/build)"
restate="$(bash setup/build-image.sh "$(repo restate-app)" restate)"
postgres="$(bash setup/build-image.sh "$(repo postgres)" dbos/setup/postgres)"
loadgen="$(bash setup/build-image.sh "$(repo loadgen)" loadgen)"
harness="$(bash setup/build-harness.sh "$(repo orchestrator)" "$loadgen")"
write() { # write <system> <app image> [more lines]
  cat >"$STATE/$1.env" <<T
SYSTEM=$1
STACK=$1
PROFILE=$DISKS
RESULTS_BUCKET=$(tf output -raw results_bucket)
STORAGE_CLASS=$class
DATA_VOLUME_SIZE=1000Gi
APP_IMAGE=$2
HARNESS_IMAGE=$harness
$3
T
}
write dbos "$akka" "POSTGRES_IMAGE=$postgres"
write restate "$restate" "RESTATE_IMAGE=$(sed -n 's/^RESTATE_IMAGE=\([^ ]*\).*/\1/p' restate/env/restate-ebs.env.example)
SNAPSHOT_BUCKET=$(tf output -raw restate_snapshot_bucket)"
