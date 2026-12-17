import { useQuery } from '@tanstack/react-query';
import {
  KafkaCluster,
  KafkaProxy,
  ProxyFilter,
  VirtualClusterGateway,
} from '../types';
import { matchProxyForCluster } from '@/utils/proxy';
import { useKafkaProxies } from './useKafkaProxies';
import { useKafkaClusters } from './useKafkaClusters';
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
 * Upstream Kafka cluster targeted by a virtual cluster.
 * Mock: the first non-virtual cluster known to the console.
 */
export function useTargetCluster(cluster: KafkaCluster | undefined) {
  const isVirtual = cluster ? isVirtualCluster(cluster) : false;
  const { data } = useKafkaClusters({
    fields: 'name,namespace,status,kafkaVersion',
    page: { size: 1000 },
    enabled: isVirtual,
  });
  return data?.data?.find((c) => !isVirtualCluster(c));
}