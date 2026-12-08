#!/usr/bin/env bash
# Installs the Kroxylicious operator and a sample KafkaProxy (optionally with
# a VirtualKafkaCluster chain) for manually testing the console's KafkaProxy
# autodiscovery (#3207). Mirrors deploy-example-console.sh conventions:
# idempotent (safe to re-run) and cluster-agnostic (works against whatever
# context is currently active).
#
# The operator version defaults to this repo's kroxy-api.version (root
# pom.xml) so the live CRDs always match the compiled KafkaProxy model the
# console API is built against — the same alignment guarantee
# systemtests' KroxyliciousOperatorSetup relies on (it pins via
# Environment.KROXYLICIOUS_VERSION instead).
#
# The operator bundle is self-contained: applying its install/ dir creates
# the 'kroxylicious-operator' Namespace, the Kroxylicious CRDs, RBAC and the
# operator Deployment. (The systemtests re-home those resources into a test
# namespace for isolation; that isn't needed for a local dev cluster.)
#
# Usage:
#   ./deploy-kroxylicious.sh [options]
#
# Options:
#   --version <ver>           Kroxylicious version
#                              (default: kroxy-api.version from the repo pom)
#   --namespace <ns>          namespace for the sample proxy resources
#                              (default: console-namespace, matching the
#                              deploy-example-console.sh Kafka/Console ns)
#   --proxy-name <name>       KafkaProxy name (default: example-proxy)
#   --kafka-name <name>       Strimzi Kafka CR targeted by the virtual
#                              cluster (default: console-kafka)
#   --kafka-namespace <ns>    namespace of that Kafka CR
#                              (default: console-namespace)
#   --with-virtual-cluster    also create KafkaService + KafkaProxyIngress +
#                              VirtualKafkaCluster, which populates
#                              status.clusters[] on the proxy
#
# Re-running with a different --namespace/--proxy-name creates a second,
# independent sample set (useful for testing autodiscovery namespace
# scoping: a proxy in an unlisted namespace must not be discovered).
#
# Note: a KafkaProxy with no virtual cluster attached may never report Ready
# (the operator reconciles proxy infrastructure per attached cluster) — that
# is expected and fine for discovery testing: the console's /api/kafkaproxies
# output just has to match `kubectl get kafkaproxy`, Ready or not. The
# --with-virtual-cluster chain is what makes the status fields meaningful.
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")"
PROJECT_ROOT="$(cd ../../.. && pwd)"
source ./common.sh

VERSION=""
NAMESPACE="console-namespace"
PROXY_NAME="example-proxy"
KAFKA_NAME="console-kafka"
KAFKA_NAMESPACE="console-namespace"
WITH_VIRTUAL_CLUSTER=false

usage() {
  echo "Usage: $0 [--version <ver>] [--namespace console-namespace]" >&2
  echo "          [--proxy-name example-proxy] [--kafka-name console-kafka]" >&2
  echo "          [--kafka-namespace console-namespace] [--with-virtual-cluster]" >&2
  exit 1
}

while [ $# -gt 0 ]; do
  case "$1" in
    --version) VERSION="$2"; shift 2 ;;
    --namespace) NAMESPACE="$2"; shift 2 ;;
    --proxy-name) PROXY_NAME="$2"; shift 2 ;;
    --kafka-name) KAFKA_NAME="$2"; shift 2 ;;
    --kafka-namespace) KAFKA_NAMESPACE="$2"; shift 2 ;;
    --with-virtual-cluster) WITH_VIRTUAL_CLUSTER=true; shift ;;
    -h|--help) usage ;;
    *) echo "Unknown argument: $1" >&2; usage ;;
  esac
done

ensure_installed kubectl install_kubectl
for bin in curl tar; do
  command -v "${bin}" >/dev/null 2>&1 || { echo "'${bin}' not found in PATH" >&2; exit 1; }
done

if [ -z "${VERSION}" ]; then
  VERSION=$(mvn help:evaluate -f "${PROJECT_ROOT}/pom.xml" -Dexpression=kroxy-api.version -q -DforceStdout)
fi
[ -n "${VERSION}" ] || { echo "Unable to resolve Kroxylicious version" >&2; exit 1; }

BUNDLE_URL="https://github.com/kroxylicious/kroxylicious/releases/download/v${VERSION}/kroxylicious-operator-${VERSION}.tar.gz"
OPERATOR_NAMESPACE="kroxylicious-operator"

# --- 1. Kroxylicious operator (bundle install/ dir, idempotent) ---------------
WORK_DIR=$(mktemp -d)
trap 'rm -rf "${WORK_DIR}"' EXIT

echo "Downloading Kroxylicious operator bundle v${VERSION}..."
curl -fsSL "${BUNDLE_URL}" -o "${WORK_DIR}/bundle.tar.gz"
tar -xzf "${WORK_DIR}/bundle.tar.gz" -C "${WORK_DIR}"

# The bundle extracts flat: install/ and examples/ at the top level
INSTALL_DIR="${WORK_DIR}/install"
[ -d "${INSTALL_DIR}" ] || { echo "Expected 'install/' not found in the operator bundle" >&2; exit 1; }

echo "Applying Kroxylicious operator (creates namespace '${OPERATOR_NAMESPACE}' + CRDs)..."
kubectl apply -f "${INSTALL_DIR}"

echo "Waiting for Kroxylicious operator Deployment to become available..."
kubectl -n "${OPERATOR_NAMESPACE}" wait deployment/kroxylicious-operator \
  --for=condition=Available --timeout=300s

# --- 2. Sample KafkaProxy ------------------------------------------------------
kubectl create namespace "${NAMESPACE}" --dry-run=client -o yaml | kubectl apply -f -

# spec is entirely optional per the CRD; replicas + infrastructure are set
# deliberately so the console API's replicas/resources/serviceAccountName
# attributes have real values to verify against kubectl output.
echo "Applying KafkaProxy '${PROXY_NAME}' to namespace '${NAMESPACE}'..."
cat <<EOF | kubectl apply -n "${NAMESPACE}" -f -
apiVersion: kroxylicious.io/v1alpha1
kind: KafkaProxy
metadata:
  name: ${PROXY_NAME}
spec:
  replicas: 1
  infrastructure:
    serviceAccountName: default
    proxyContainer:
      resources:
        requests:
          cpu: 250m
          memory: 256Mi
        limits:
          cpu: 500m
          memory: 512Mi
EOF

# --- 3. Optional virtual cluster chain -----------------------------------------
# Populates status.clusters[] on the proxy. The KafkaService targets the
# Strimzi Kafka CR directly (strimziKafkaRef + trustStrimziCaCertificate), so
# no hand-built bootstrap address or TLS setup is needed. NB: KafkaService
# has no SASL options, so if the target listener requires authentication the
# proxy cannot log in upstream — irrelevant for console discovery (the
# console never connects to the proxy), but the VKC may not reach Ready.
if [ "${WITH_VIRTUAL_CLUSTER}" = true ]; then
  echo "Applying KafkaService + KafkaProxyIngress + VirtualKafkaCluster for '${PROXY_NAME}'..."
  cat <<EOF | kubectl apply -n "${NAMESPACE}" -f -
apiVersion: kroxylicious.io/v1alpha1
kind: KafkaService
metadata:
  name: ${PROXY_NAME}-kafka-service
spec:
  strimziKafkaRef:
    name: ${KAFKA_NAME}
    namespace: ${KAFKA_NAMESPACE}
    listenerName: secure
    trustStrimziCaCertificate: true
---
apiVersion: kroxylicious.io/v1alpha1
kind: KafkaProxyIngress
metadata:
  name: ${PROXY_NAME}-ingress
spec:
  clusterIP:
    protocol: TCP
  proxyRef:
    name: ${PROXY_NAME}
---
apiVersion: kroxylicious.io/v1alpha1
kind: VirtualKafkaCluster
metadata:
  name: ${PROXY_NAME}-vkc
spec:
  targetKafkaServiceRef:
    name: ${PROXY_NAME}-kafka-service
  proxyRef:
    name: ${PROXY_NAME}
  ingresses:
    - ingressRef:
        name: ${PROXY_NAME}-ingress
EOF
fi

# --- 4. Best-effort readiness --------------------------------------------------
if kubectl -n "${NAMESPACE}" wait --for=condition=Ready "kafkaproxy/${PROXY_NAME}" --timeout=120s 2>/dev/null; then
  echo "KafkaProxy '${PROXY_NAME}' is Ready."
else
  echo "Note: KafkaProxy '${PROXY_NAME}' did not report Ready within 120s (see script header —"
  echo "expected for a cluster-less proxy; use --with-virtual-cluster for meaningful status)."
  echo "Check directly: kubectl -n ${NAMESPACE} get kafkaproxy ${PROXY_NAME} -o yaml"
fi

echo ""
echo "Done. Sample proxy: ${NAMESPACE}/${PROXY_NAME}"
if [ "${WITH_VIRTUAL_CLUSTER}" = true ]; then
  echo "  virtual cluster:  ${NAMESPACE}/${PROXY_NAME}-vkc (targets ${KAFKA_NAMESPACE}/${KAFKA_NAME})"
fi
echo ""
echo "Inspect what the console should discover:"
echo "  kubectl -n ${NAMESPACE} get kafkaproxies"
echo ""
echo "For the console to discover it, enable autodiscovery for this namespace:"
echo "  deployed: kubectl patch console <name> -n <console-ns> --type merge \\"
echo "              -p '{\"spec\":{\"autodiscovery\":{\"namespaces\":[\"${NAMESPACE}\"]}}}'"
echo "  dev mode:  set autodiscovery.namespaces in the console config YAML"
