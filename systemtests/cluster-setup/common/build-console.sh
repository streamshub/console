#!/usr/bin/env bash
# Builds the Console images (API, Dex IdP, operator, OLM bundle, OLM catalog)
# from local source. Local only — nothing is pushed anywhere. Splits the "build"
# half of systemtests/scripts/setup-minikube.sh out from the "get it into a
# cluster" half, which is now ../kind/load-images.sh / ../minikube/load-images.sh.
#
# Cluster-agnostic — doesn't touch kubectl or any cluster context.
#
# Usage:
#   ./build-console.sh [--registry localhost:5000] [--group streamshub] [--tag <tag>]
#
# Builds (tagged, never pushed):
#   <registry>/<group>/console-api:<tag>
#   <registry>/<group>/console-dexidp:<tag>
#   <registry>/<group>/console-operator:<tag>
#   <registry>/<group>/console-operator-bundle:<tag>
#   <registry>/<group>/console-operator-catalog:<tag>
#
# <tag> defaults to the Maven project version, lowercased (matches the
# Makefile's own SNAPSHOT -> snapshot convention for container tags).
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")"
PROJECT_ROOT="$(cd ../../.. && pwd)"

source ./common.sh
# modify-bundle-metadata.sh (below) needs skopeo to inspect the built images
ensure_installed skopeo install_skopeo
# mvn builds console-api/console-operator; yq/operator-sdk are needed by
# modify-bundle-metadata.sh, opm by generate-catalog.sh - none of these are
# installed automatically, so fail now rather than partway through the
# multi-minute build below.
require_tools mvn yq opm operator-sdk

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

cd "${PROJECT_ROOT}"

if [ -z "${TAG}" ]; then
  TAG=$(mvn help:evaluate -Dexpression=project.version -q -DforceStdout | tr '[:upper:]' '[:lower:]')
fi

IMAGE_PREFIX="${REGISTRY}/${GROUP}"

IMAGE_RUNTIME="$(detect_image_runtime)"
require_container_engine "${IMAGE_RUNTIME}"
SKOPEO_TRANSPORT="$(skopeo_transport_for "${IMAGE_RUNTIME}")"

if [ -z "${PLATFORMS:-}" ]; then
  if [ "${IMAGE_RUNTIME}" = "podman" ]; then
    PLATFORMS=$(podman info --format '{{.Version.OsArch}}')
  else
    PLATFORMS=$(docker system info --format '{{.OSType}}/{{.Architecture}}' 2>/dev/null)
  fi
fi

# Quarkus's docker extension always shells out to the literal `docker`
# binary for this mvn step, regardless of IMAGE_RUNTIME - if a real (non-podman)
# docker is also installed alongside podman, console-api/console-operator
# would otherwise be built by a completely different engine than
# console-dexidp/bundle/catalog below (which use "${IMAGE_RUNTIME} build"
# directly). Worse, on a docker CLI whose active buildx builder uses the
# "docker-container" driver (common once you've set up multi-platform
# builds), a plain `docker build` only populates buildx's own isolated
# cache, not any local image store at all - it prints "No output specified
# ... use --load" and silently leaves nothing for skopeo/podman-inspect to
# find afterwards, even once the mvn build itself reports success.
#
# On podman, sidestep all of that by pointing Quarkus at podman directly
# (podman's CLI is build-compatible with docker's) - it writes straight to
# containers-storage like the direct "${IMAGE_RUNTIME} build" calls do, no
# buildx involved. On docker, keep using quarkus.docker.buildx.platform:
# Quarkus only adds --load itself when that's set to a single platform.
MVN_IMAGE_ARGS=()
if [ "${IMAGE_RUNTIME}" = "podman" ]; then
  MVN_IMAGE_ARGS=(-Dquarkus.docker.executable-name=podman)
else
  MVN_IMAGE_ARGS=(-Dquarkus.docker.buildx.platform="${PLATFORMS}")
fi

# Same --load reasoning as above, for our own direct docker build calls
# (podman build always writes to local storage directly, no such flag).
BUILD_LOAD_ARGS=()
if [ "${IMAGE_RUNTIME}" = "docker" ]; then
  BUILD_LOAD_ARGS=(--load)
fi

echo "Building console-api / console-operator images (runtime=${IMAGE_RUNTIME}, registry=${REGISTRY}, group=${GROUP}, tag=${TAG})..."
mvn clean package -Pcontainer-image -B --no-transfer-progress -DskipTests -DskipITs \
  -Dquarkus.kubernetes.namespace='$${NAMESPACE}' \
  -Dcontainer-image.registry="${REGISTRY}" \
  -Dcontainer-image.group="${GROUP}" \
  -Dcontainer-image.tag="${TAG}" \
  -Dcontainer-image.push=false \
  "${MVN_IMAGE_ARGS[@]+"${MVN_IMAGE_ARGS[@]}"}"

# Must be built before modify-bundle-metadata.sh, which resolves its digest
echo "Building console-dexidp image..."
"${IMAGE_RUNTIME}" build \
  ${BUILD_LOAD_ARGS[@]+"${BUILD_LOAD_ARGS[@]}"} \
  -t "${IMAGE_PREFIX}/console-dexidp:${TAG}" \
  -f operator/controller/src/main/docker/dex.Dockerfile \
  operator/controller/src/main/docker

# modify-bundle-metadata.sh (next) bakes each of these three images' current
# digest into the CSV by reference, and load-images.sh later pushes them with
# `skopeo copy --preserve-digests` to keep that reference valid. On podman,
# re-stabilize each one's digest first — see stabilize_podman_image_digest()
# in common.sh for why a cache-hit image (unchanged source, so buildah reused
# a layer from a previous run) can otherwise fail that push.
if [ "${IMAGE_RUNTIME}" = "podman" ]; then
  stabilize_podman_image_digest "${IMAGE_PREFIX}/console-api:${TAG}"
  stabilize_podman_image_digest "${IMAGE_PREFIX}/console-operator:${TAG}"
  stabilize_podman_image_digest "${IMAGE_PREFIX}/console-dexidp:${TAG}"
fi

echo "Updating OLM bundle metadata..."
./operator/controller/bin/modify-bundle-metadata.sh \
  "VERSION=${TAG}" \
  "SKOPEO_TRANSPORT=${SKOPEO_TRANSPORT}" \
  "PLATFORMS=${PLATFORMS}"

echo "Building console-operator-bundle image..."
"${IMAGE_RUNTIME}" build \
  ${BUILD_LOAD_ARGS[@]+"${BUILD_LOAD_ARGS[@]}"} \
  -t "${IMAGE_PREFIX}/console-operator-bundle:${TAG}" \
  -f operator/controller/target/bundle/streamshub-console-operator/bundle.Dockerfile \
  operator/controller/target/bundle/streamshub-console-operator

echo "Generating OLM catalog..."
./operator/controller/bin/generate-catalog.sh ./operator/controller/target/bundle/streamshub-console-operator true

echo "Building console-operator-catalog image..."
"${IMAGE_RUNTIME}" build \
  ${BUILD_LOAD_ARGS[@]+"${BUILD_LOAD_ARGS[@]}"} \
  -t "${IMAGE_PREFIX}/console-operator-catalog:${TAG}" \
  -f operator/controller/src/main/docker/catalog.Dockerfile \
  operator/controller/

echo ""
echo "Built images (local only, not pushed):"
for img in console-api console-dexidp console-operator console-operator-bundle console-operator-catalog; do
  echo "  ${IMAGE_PREFIX}/${img}:${TAG}"
done
echo ""
echo "Next, load them into your cluster:"
echo "  ../kind/load-images.sh --registry ${REGISTRY} --group ${GROUP} --tag ${TAG}"
echo "  ../minikube/load-images.sh --registry ${REGISTRY} --group ${GROUP} --tag ${TAG}"
echo ""
echo "Then point setup-catalogsource.sh / deploy-example-console.sh at:"
echo "  ${IMAGE_PREFIX}/console-operator-catalog:${TAG}"
