# Builds the Akka image again from target/, and forms of W1a from it; appends their names to state/variants.env.
# usage: variants2.sh <name>=<environment> ...
. /app/aws/prepare.sh
cd /published
old="$(sed -n 's/^APP_IMAGE=//p' "$STATE/dbos.env")"
base="$(bash setup/build-image.sh "${old%@*}" /app/target/docker/durable-execution/latest/build)"
for spec in "$@"; do
  dir="$(mktemp -d)"
  printf 'FROM %s\nENV %s\n' "$base" "${spec#*=}" >"$dir/Dockerfile"
  echo "${spec%%=*}=$(bash setup/build-image.sh "${old%@*}" "$dir")" >>"$STATE/variants.env"
done
