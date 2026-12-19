import { useQuery } from '@tanstack/react-query';
import {
  JsonApiError,
  KafkaCluster,
  ProxyFilter,
  TargetCluster,
} from '../types';
import { useKafkaCluster } from './useKafkaClusters';
import { isVirtualCluster } from '@/utils/virtualCluster';
import {
  MOCK_FILTERS_RESPONSE,
  MOCK_FILTER_DESCRIPTIONS,
  missingFilter,
  restrictedFilter,
} from '../mocks/kroxylicious';

/**
 * Filter chain of a virtual cluster, in the order filters are applied to
 * requests (`GET /api/kafkas/{clusterId}/filters`). The chain may contain
 * restricted entries and entries whose attributes are embedded errors.
 *
 * TODO(live-api, #3172): the queryFn resolves from mock data in the shape of
 * the real response. Replace it with
 * `apiClient.get<{ data: ProxyFilter[] }>(`/api/kafkas/${clusterId}/filters`)`.
 */
export function useVirtualClusterFilters(clusterId: string | undefined) {
  return useQuery({
    queryKey: ['virtual-cluster-filters', clusterId],
    queryFn: async (): Promise<{ data: ProxyFilter[] }> =>
      MOCK_FILTERS_RESPONSE,
    enabled: !!clusterId,
  });
}

/**
 * A single filter of the virtual cluster's chain, manifest included
 * (`GET /api/kafkas/{clusterId}/filters/{filterId}`).
 *
 * Restricted entries have no describe endpoint (their id is a placeholder), so
 * callers must not pass them. An entry whose manifest carries an embedded
 * error resolves normally; the error is shown in place of the YAML.
 *
 * TODO(live-api, #3172): the queryFn resolves from mock data in the shape of
 * the real response. Replace it with
 * `apiClient.get<{ data: ProxyFilter }>(`/api/kafkas/${clusterId}/filters/${filterId}`)`.
 */
export function useVirtualClusterFilter(
  clusterId: string | undefined,
  filterId: string | undefined,
) {
  return useQuery({
    queryKey: ['virtual-cluster-filter', clusterId, filterId],
    queryFn: async (): Promise<{ data: ProxyFilter }> => {
      const described = filterId
        ? MOCK_FILTER_DESCRIPTIONS[filterId] ??
          (filterId.startsWith('restricted-')
            ? restrictedFilter(0)
            : missingFilter(filterId))
        : undefined;
      return { data: described as ProxyFilter };
    },
    enabled: !!clusterId && !!filterId,
    retry: false,
  });
}

/**
 * Whether a value is an embedded JSON:API error rather than a usable value.
 * The API marks these with `meta.type === 'error'`.
 */
export function isJsonApiError(value: unknown): value is JsonApiError {
  return (
    typeof value === 'object' &&
    value !== null &&
    (value as JsonApiError).meta?.type === 'error'
  );
}

/**
 * The first target cluster of a virtual cluster, read from the
 * `targetClusters` attribute the API returns on the cluster.
 *
 * The API returns a list for forward compatibility with Kroxylicious routing,
 * but currently there is exactly one entry. The `clusterId` may be a string
 * (a console cluster), `null` (not a known/viewable cluster) or a JSON:API
 * error when the target's `KafkaService` could not be read.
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
