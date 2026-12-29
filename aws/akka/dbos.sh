#!/usr/bin/env bash
# Runs the Akka service where the published benchmark runs DBOS. The orchestrator calls this file as the DBOS system
# script, so PostgreSQL, its replication, the nodes and the run procedure are the published ones. published.sh holds
# the published script's functions (prepare.sh writes it); the functions below replace those that concern the app.
#
#   install | reset default | render | leaders | idle | verify | uninstall
#
# Environment: POSTGRES_IMAGE, APP_IMAGE, STORAGE_CLASS, DATA_VOLUME_SIZE, STACK as published.
# settings.sh has the number and size of the app pods.
set -euo pipefail
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck disable=SC1091
. "$HERE/published.sh"
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
set -a; . "$HERE/settings.sh"; set +a
export STACK PG=postgres

app_pods() { kubectl -n "$APP_NS" get pods -l app=akka-app "$@"; }

apps_down() {
  kubectl -n "$APP_NS" delete deployment akka-app --ignore-not-found --wait=true >/dev/null
  kubectl -n "$APP_NS" wait --for=delete pod -l app=akka-app --timeout=5m >/dev/null 2>&1 || true
}

wait_cluster() { local PG; for PG in $DB_CLUSTERS; do wait_one_cluster "$@"; done; }

cmd_databases() {
  local PG
  wait_cluster repair
  for PG in $DB_CLUSTERS; do
    log "recreating database bench on $PG"
    # The runtime creates its own tables when it starts. The A1 preload writes DBOS's table `entity`, which Akka
    # never reads: an actor that was never written holds zeros, the preloaded state.
    psql_leader -c "DROP DATABASE IF EXISTS bench WITH (FORCE)" -c "CREATE DATABASE bench" \
      -c '\connect bench' -c "CREATE TABLE entity (id text PRIMARY KEY, vals bigint[])" -c "CHECKPOINT"
  done
}

# With two databases, the runtime registers its connection metrics twice and fails to start, so they are off. The step
# counter doesn't use them.
database_options() {
  local PG i=0 f
  [ "$DB_CLUSTERS" = postgres ] && return
  printf -- ' -Dakka.runtime.telemetry.metrics.disabled=true'
  printf -- ' -Dakka.persistence.r2dbc.data-partition.number-of-%s=2' partitions databases
  for PG in $DB_CLUSTERS; do
    f=" -Dakka.persistence.r2dbc.connection-factory-$i-$i"
    printf %s "$f.dialect=postgres$f.driver=postgres$f.host=$PG.$NS.svc.cluster.local$f.port=5432$f.database=bench"
    printf %s "$f.user=postgres$f.password=unused$f.max-size=$((APP_CONNECTIONS / 2))"
    i=$((i + 1))
  done
}

# members: how many members each pod's cluster has, one line per pod, from its last membership message. The standalone
# image doesn't serve Akka's membership page.
members() {
  local p
  for p in $(app_pods -o name); do
    kubectl -n "$APP_NS" logs "$p" --tail=-1 | grep -oE 'event Member(Up|Removed)\(.*\), [0-9]+ members' | tail -1 | grep -oE '[0-9]+ members$' | cut -d' ' -f1 || echo unknown
  done
}

cmd_apps() {
  : "${APP_IMAGE:?}"
  [ "${1:?layout}" = default ] || die "layout $1 is not built for Akka: W2a, W2b and W4 need a second service"
  export APP_IMAGE CONTACT_POINTS=$((APP_REPLICAS / 2 + 1))
  APP_OPTIONS="$APP_OPTIONS$(database_options)"
  apps_down
  envsubst '${APP_IMAGE} ${APP_REPLICAS} ${CONTACT_POINTS} ${STACK} ${APP_CPU} ${APP_MEMORY} ${APP_OPTIONS} ${SEQUENTIAL_ON_ENTITY} ${SEQUENTIAL_ON_LANE} ${WARM_UP}' <"$HERE/app.yaml" | kubectl apply -f - >/dev/null
  kubectl -n "$APP_NS" rollout status deployment/akka-app --timeout=10m >/dev/null ||
    { app_pods >&2; kubectl -n "$APP_NS" logs deployment/akka-app --tail=40 >&2; die "the app pods did not become ready"; }
  local i seen
  for i in $(seq 1 30); do
    seen="$(members | sort | uniq -c | awk '{print $1 "x" $2}')"
    [ "$seen" = "${APP_REPLICAS}x${APP_REPLICAS}" ] && { log "apps: one Akka cluster of $APP_REPLICAS pods"; return 0; }
    sleep 5
  done
  die "not one cluster of $APP_REPLICAS pods (pods x members seen): $seen"
}

# The published file for one cluster; for two, each gets half of a server, and the second has the first one's definition
# under another name.
render_postgres() {
  local half='s/memory: 27Gi/memory: 13Gi/; s/6912MB/3456MB/; s/13824MB/6912MB/'
  [ "$DB_CLUSTERS" = postgres ] && half=
  [ "$PG" = postgres ] || half="$half; s/^  name: postgres\(\|-config\|-nodes\)\$/  name: $PG\1/; s/cluster-name: postgres/cluster-name: $PG/
    s/PATRONI_SCOPE, value: postgres/PATRONI_SCOPE, value: $PG/; s/serviceName: postgres-nodes/serviceName: $PG-nodes/"
  sed "$half" "$HERE/postgres.yaml" | envsubst '${POSTGRES_IMAGE} ${STORAGE_CLASS} ${CPU_REQUEST} ${DATA_VOLUME_SIZE}'
}

cmd_install() {
  : "${POSTGRES_IMAGE:?}"
  local PG
  kubectl apply -f "$HERE/access.yaml"
  CPU_REQUEST="${CPU_REQUEST:-$(cpu_request)}"
  [ "$DB_CLUSTERS" = postgres ] || CPU_REQUEST="$((${CPU_REQUEST%m} / 2))m"
  export POSTGRES_IMAGE STORAGE_CLASS CPU_REQUEST DATA_VOLUME_SIZE
  for PG in $DB_CLUSTERS; do render_postgres | kubectl apply -f -; done
  wait_cluster
}

# The runtime has no count of unfinished workflows to read. The orchestrator also waits until the step counter stands
# still for 60 s and the servers' CPU is back at its idle level, which cover it.
cmd_idle() { log "idle: judged by the step counter and the servers' CPU"; }

cmd_verify() {
  local fail=0 cfg ssn i v PG
  check() { if eval "$2"; then echo "PASS  $1"; else echo "FAIL  $1"; fail=1; fi; }
  for PG in $DB_CLUSTERS; do
    cfg="$(patronictl show-config)"
    check "$PG: synchronous_mode quorum, strict" 'grep -q "^synchronous_mode: quorum" <<<"$cfg" && grep -q "^synchronous_mode_strict: true" <<<"$cfg"'
    ssn="$(psql_leader -c "SHOW synchronous_standby_names")"
    check "$PG: a commit waits for 1 of 2 standbys ($ssn)" 'grep -qE "^ANY 1 \(.+,.+\)$" <<<"$ssn"'
    for i in 0 1 2; do
      v="$(kubectl -n "$NS" exec "$PG-$i" -c postgres -- psql -U postgres -h localhost -qAt -c "SHOW synchronous_commit")"
      check "$PG-$i: synchronous_commit remote_write" '[ "$v" = remote_write ]'
    done
  done
  v="$(members | sort | uniq -c | awk '{print $1 "x" $2}')"
  check "one Akka cluster of $APP_REPLICAS pods ($v)" '[ "$v" = "${APP_REPLICAS}x${APP_REPLICAS}" ]'
  [ "$fail" = 0 ]
}

case "${1:-}" in
  install) cmd_install ;;
  reset) shift; cmd_reset "$@" ;;
  render) cmd_render ;;
  leaders) cmd_leaders ;;
  preloaded) ;;
  idle) cmd_idle ;;
  verify) cmd_verify ;;
  uninstall) cmd_uninstall ;;
  *) sed -n '2,11p' "$0"; exit 2 ;;
esac
