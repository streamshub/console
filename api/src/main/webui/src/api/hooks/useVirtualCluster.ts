import { useQuery } from '@tanstack/react-query';
import {
  JsonApiError,
  KafkaCluster,
  KafkaProxy,
  ProxyFilter,
  TargetCluster,
  VirtualClusterGateway,
} from '../types';
import { matchProxyForCluster } from '@/utils/proxy';
import { useKafkaProxies } from './useKafkaProxies';
import { useKafkaCluster } from './useKafkaClusters';
import { isVirtualCluster } from '@/utils/virtualCluster';
import { MOCK_FILTERS, MOCK_GATEWAYS } from '../mocks/kroxylicious';

// TODO(live-api): the APIs backing these hooks are not available yet, so they
// resolve from mock data. Replace the queryFn bodies once they exist.

/** Filters of a virtual cluster, in the order they are applied to requests. */
export function useVirtualClusterFilters(clusterId: string | undefined) {
  return useQuery({
    queryKey: ['virtual-cluster-filters', clusterId],
    queryFn: async (): Promise<{ data: ProxyFilter[] }> => ({ data: MOCK_FILTERS }),
    enabled: !!clusterId,
  });
}

/** Gateways of a virtual cluster. */
export function useVirtualClusterGateways(clusterId: string | undefined) {
  return useQuery({
    queryKey: ['virtual-cluster-gateways', clusterId],
    queryFn: async (): Promise<{ data: VirtualClusterGateway[] }> => ({ data: MOCK_GATEWAYS }),
    enabled: !!clusterId,
  });
}

/**
 * Proxy hosting a virtual cluster.
 * Mock fallback: when no mock proxy matches the cluster by name, the first
 * proxy is returned so the proxy page stays reachable during development.
 */
export function useProxyForVirtualCluster(cluster: KafkaCluster | undefined) {
  const { data } = useKafkaProxies();
  const proxies: KafkaProxy[] = data?.data ?? [];
  if (!cluster || !isVirtualCluster(cluster)) return undefined;
  return matchProxyForCluster(cluster, proxies) ?? proxies[0];
}

/**
 * Whether a value is an embedded JSON:API error rather than a usable value.
 */
export function isJsonApiError(value: unknown): value is JsonApiError {
  return (
    typeof value === 'object' &&
    value !== null &&
    ('title' in value || 'detail' in value || 'status' in value)
  );
}

/**
 * The first target cluster of a virtual cluster, read from the
 * `targetClusters` attribute the API returns on the cluster.
 *
 * The API returns a list for forward compatibility with Kroxylicious routing,
 * but currently there is exactly one entry. The `clusterId` may be a string
 * (a console cluster), `null` (not a known/viewable cluster) or a JSON:API
 * error when the `TargetCluster.clusterId` could not be read.
 */
export function useTargetCluster(cluster: KafkaCluster | undefined) {
  const isVirtual = cluster ? isVirtualCluster(cluster) : false;
  if (!isVirtual) return undefined;
  const targetClusters = cluster?.attributes.targetClusters ?? [];
  return targetClusters[0];
}

/**
 * Fetch the console cluster behind a virtual cluster's target, when the target
 * has a resolved `clusterId`. Returns undefined when there is no target, the
 * target is not a console cluster (`clusterId` null) or the id is an error.
 */
export function useTargetClusterDetails(target: TargetCluster | undefined) {
  const clusterId =
    target && typeof target.clusterId === 'string' ? target.clusterId : undefined;
  return useKafkaCluster(clusterId, {
    fields: 'name,namespace,status,kafkaVersion',
  });
}