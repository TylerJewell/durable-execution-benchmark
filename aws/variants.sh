# Builds one image per form of W1a from the Akka image that images.sh built, and writes their names to state/variants.env.
# Each differs only in environment variables that application.conf reads.
. /app/aws/prepare.sh
cd /published
base="$(sed -n 's/^APP_IMAGE=//p' "$STATE/dbos.env")"
repo="${base%@*}"
declare -A FORMS=(
  [entity]="LANE_RECOVERY=false"
  [entity-no-recovery]="LANE_RECOVERY=false SEQUENCE_RECOVERY=false"
  [entity-warm]="LANE_RECOVERY=false WARM_UP=30s"
  [lanes]="SEQUENTIAL_ON_LANE=true LANES=1024 LANE_BATCH=1"
  [lanes-batched]="SEQUENTIAL_ON_LANE=true LANES=256"
)
: >"$STATE/variants.env"
for form in "${!FORMS[@]}"; do
  dir="$(mktemp -d)"
  printf 'FROM %s\nENV %s\n' "$base" "${FORMS[$form]}" >"$dir/Dockerfile"
  echo "$form=$(bash setup/build-image.sh "$repo" "$dir")" >>"$STATE/variants.env"
done
sort -o "$STATE/variants.env" "$STATE/variants.env"
