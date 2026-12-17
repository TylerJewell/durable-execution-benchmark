#!/usr/bin/env bash
# Runs one of the scripts in this folder in the tools container. usage: bench.sh <script> [args...]
set -euo pipefail
export MSYS_NO_PATHCONV=1
here="$(cd "$(dirname "$0")" && (pwd -W 2>/dev/null || pwd))"
home="$(cd ~ && (pwd -W 2>/dev/null || pwd))"
docker image inspect bench-tools >/dev/null 2>&1 || docker build -q -t bench-tools -f "$here/tools.Dockerfile" "$here"
script="$1"; shift
exec docker run --rm -v "$home/.aws:/root/.aws" -v "$here/..:/app" -v bench-kube:/root/.kube \
  -v //var/run/docker.sock:/var/run/docker.sock -v bench-buildx:/root/.docker -e AWS_PROFILE=akka -e AWS_REGION=us-east-1 -e AWS_PAGER= \
  bench-tools bash "/app/aws/$script" "$@"
