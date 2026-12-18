#!/bin/bash

set -Eeuo pipefail

SCRIPT_PATH="$(cd -- "$(dirname "$0")" >/dev/null 2>&1 ; pwd -P)"
OPERATOR_PATH="$(cd -- "${SCRIPT_PATH}/.." >/dev/null 2>&1 ; pwd -P)"

YQ="${YQ:-$(command -v yq)}"

DEX_CRDS_PATH="${OPERATOR_PATH}/target/dex-crds"
KUBERNETES_PATH="${OPERATOR_PATH}/target/kubernetes"

for crd in "${DEX_CRDS_PATH}"/*.yaml "${KUBERNETES_PATH}"/consoles.console.streamshub.github.com-v1.yml ; do
  echo "---"
  cat "$crd"
done

# Remove the per-controller namespaces variable so that it cannot override the
# operator-wide namespaces set through CONSOLE_WATCH_NAMESPACES
DEPLOYMENT_MANIFEST="$(mktemp)"
trap 'rm -f "${DEPLOYMENT_MANIFEST}"' EXIT

"${YQ}" eval 'del(select(.kind == "Deployment") | .spec.template.spec.containers[].env[] | select(.name == "QUARKUS_OPERATOR_SDK_CONTROLLERS_CONSOLERECONCILER_NAMESPACES"))' \
  "${KUBERNETES_PATH}"/kubernetes.yml > "${DEPLOYMENT_MANIFEST}"

if "${YQ}" -e '.. | select(has("name") and .name == "QUARKUS_OPERATOR_SDK_CONTROLLERS_CONSOLERECONCILER_NAMESPACES")' "${DEPLOYMENT_MANIFEST}" >/dev/null 2>&1; then
  echo "[ERROR] per-controller namespaces env var still present in ${DEPLOYMENT_MANIFEST}" >&2
  exit 1
fi

cat "${DEPLOYMENT_MANIFEST}"
