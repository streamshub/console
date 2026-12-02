#!/usr/bin/env bash
# Shared config for kind/*.sh. Source, don't execute.

source "$(dirname "${BASH_SOURCE[0]}")/../common/common.sh"

require_tools kind jq

# Auto-detect the container engine if not explicitly set: prefer docker,
# fall back to podman. kind only ever supports these two, and docker has
# been the more reliable of the two in practice (podman has repeatedly
# needed workarounds: the ip_tables kernel module requirement on Linux,
# and PID-limit crashes under a full Kafka+Console workload).
#
# Reuses detect_image_runtime() (common.sh) rather than a separate check:
# for kind, the cluster engine and the local image-store engine are the
# same thing (unlike minikube, where the driver can be vfkit/kvm2), so one
# detection function keeps both in agreement and catches the case where
# `docker` on PATH is actually podman's compat shim.
if [ -z "${CONTAINER_ENGINE:-}" ]; then
  if ! command -v docker >/dev/null 2>&1 && ! command -v podman >/dev/null 2>&1; then
    echo "Neither docker nor podman found in PATH. Install one, or set CONTAINER_ENGINE explicitly." >&2
    exit 1
  fi
  CONTAINER_ENGINE="$(detect_image_runtime)"
fi
require_container_engine "${CONTAINER_ENGINE}"

ensure_installed kubectl install_kubectl
ensure_docker_engine

CLUSTER_NAME="${CLUSTER_NAME:-console-local}"
INGRESS_HTTP_PORT="${INGRESS_HTTP_PORT:-80}"
INGRESS_HTTPS_PORT="${INGRESS_HTTPS_PORT:-443}"
CONSOLE_CLUSTER_DOMAIN="${CONSOLE_CLUSTER_DOMAIN:-127.0.0.1.nip.io}"

case "${CONTAINER_ENGINE}" in
  podman) export KIND_EXPERIMENTAL_PROVIDER=podman ;;
  docker) unset KIND_EXPERIMENTAL_PROVIDER ;;
  *)
    echo "Unsupported CONTAINER_ENGINE=${CONTAINER_ENGINE} (expected 'podman' or 'docker')" >&2
    exit 1
    ;;
esac

KIND_CONTEXT="kind-${CLUSTER_NAME}"
CLUSTER_ENV_FILE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/.cluster-env"
