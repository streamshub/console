#!/usr/bin/env bash
# Pushes the images built by ../common/build-console.sh to the local
# registry set up by ./setup-registry.sh, via skopeo.
#
# Why skopeo and not `docker push`/`podman push`: the registry is plain
# HTTP, and getting a container engine to trust that for an arbitrary local
# hostname means either global daemon config (insecure-registries /
# registries.conf) or doesn't work at all depending on the engine/backend
# in use. skopeo's --dest-tls-verify=false sidesteps that per-invocation,
# no daemon-wide trust configuration needed.
#
# This has to be a real push, not a `kind load docker-image` straight into
# containerd: OLM's CatalogSource controller hardcodes
# `imagePullPolicy: Always` on its registry pod, so kubelet always does a
# real pull for the catalog image — it has to actually be resolvable from
# inside the cluster, not just sitting in containerd under the right name.
#
# Usage:
#   ./load-images.sh [--registry localhost:5000] [--group streamshub] [--tag <tag>]
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")"
source ./env.sh
ensure_installed skopeo install_skopeo

REGISTRY="${IMAGE_REGISTRY:-localhost:5000}"
GROUP="${IMAGE_GROUP:-streamshub}"
TAG="${IMAGE_TAG:-}"

usage() {
  echo "Usage: $0 [--registry localhost:5000] [--group streamshub] [--tag <tag>]" >&2
  exit 1
}

while [ $# -gt 0 ]; do
  case "$1" in
    --registry) REGISTRY="$2"; shift 2 ;;
    --group) GROUP="$2"; shift 2 ;;
    --tag) TAG="$2"; shift 2 ;;
    -h|--help) usage ;;
    *) echo "Unknown argument: $1" >&2; usage ;;
  esac
done

if [ -z "${TAG}" ]; then
  require_tools mvn
  TAG=$(cd ../../.. && mvn help:evaluate -Dexpression=project.version -q -DforceStdout | tr '[:upper:]' '[:lower:]')
fi

IMAGE_PREFIX="${REGISTRY}/${GROUP}"

# Same runtime detection as build-console.sh, to pick the matching skopeo
# source transport for wherever the images were actually built.
IMAGE_RUNTIME="$(detect_image_runtime)"
require_container_engine "${IMAGE_RUNTIME}"
SKOPEO_TRANSPORT="$(skopeo_transport_for "${IMAGE_RUNTIME}")"

# The actual network connection for the push — see registry_host_for_push
# in common.sh for why this has to be IPv4-explicit, unlike IMAGE_PREFIX
# above (which stays "localhost:<port>" everywhere else).
PUSH_PREFIX="$(registry_host_for_push "${REGISTRY}")/${GROUP}"

# Wrapper for skopeo that handles macOS + podman case where images are in the VM
skopeo_copy_from_storage() {
  local src_image="$1" dest_image="$2" remote_cmd

  # On macOS with containers-storage: transport (podman), images are in the podman VM.
  # %q-escape both images since they're interpolated into a string that's re-parsed
  # by a shell on the VM side.
  if [[ "$(uname -s)" == "Darwin" ]] && [[ "${SKOPEO_TRANSPORT}" == "containers-storage:" ]]; then
    printf -v remote_cmd 'skopeo copy --preserve-digests --dest-tls-verify=false %q %q' "${src_image}" "docker://${dest_image}"
    podman machine ssh "${remote_cmd}"
  else
    skopeo copy --preserve-digests --dest-tls-verify=false "${src_image}" "docker://${dest_image}"
  fi
}

echo "Pushing images to ${REGISTRY} for kind cluster '${CLUSTER_NAME}'..."
for img in console-api console-dexidp console-operator console-operator-bundle console-operator-catalog; do
  echo "  ${IMAGE_PREFIX}/${img}:${TAG}"
  # --preserve-digests matters: without it, skopeo re-serializes the
  # manifest on copy and the digest changes, which breaks the
  # console-operator/console-api image references modify-bundle-metadata.sh
  # already baked into the CSV by digest.
  skopeo_copy_from_storage \
    "${SKOPEO_TRANSPORT}${IMAGE_PREFIX}/${img}:${TAG}" \
    "${PUSH_PREFIX}/${img}:${TAG}"
done

echo ""
echo "Done. Catalog image for setup-catalogsource.sh / deploy-example-console.sh:"
echo "  ${IMAGE_PREFIX}/console-operator-catalog:${TAG}"
