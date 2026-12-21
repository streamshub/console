import { JsonApiError, KafkaCluster, KafkaProxy } from '@/api/types';

/**
 * TEMPORARY: matches a cluster to its Kroxylicious proxy by comparing the
 * cluster's name and namespace (from the console configuration) with each
 * proxy's virtual clusters. This only works for manually configured virtual
 * clusters, where those values match the VirtualKafkaCluster's.
 *
 * Remove this function, and the client-side proxy filter in HomePage.tsx,
 * once https://github.com/streamshub/console/issues/3226 is implemented. It
 * adds a `kafkaProxy` attribute (with `proxyId`) to each cluster and a
 * server-side `filter[kafkaProxy]`.
 */
export function matchProxyForCluster(
  cluster: KafkaCluster,
  proxies: KafkaProxy[],
): KafkaProxy | undefined {
  return proxies.find(
    (p) =>
      p.attributes.namespace === cluster.attributes.namespace &&
      p.attributes.virtualClusters?.some((vc) => vc.name === cluster.attributes.name),
  );
}

/** Maps a filter type to the suffix of its `filters.type.*` / `filters.descriptions.*` i18n keys. */
export const FILTER_TYPE_KEYS: Record<string, string> = {
  RecordValidation: 'recordValidation',
  OauthBearerValidation: 'oauthBearerValidation',
  RecordEncryption: 'recordEncryption',
};

/**
 * The display part of a filter's `spec.type`, which the API returns exactly as
 * written: either a short name (`RecordEncryption`) or a class name
 * (`io.kroxylicious.filter.encryption.RecordEncryption`). A class name is
 * shortened to its simple name.
 */
export function shortFilterType(filterType: string): string {
  return filterType.slice(filterType.lastIndexOf('.') + 1);
}

/**
 * The filter chain in the order the filters apply to messages going out: the
 * reverse of the order they apply to messages coming in. The API returns the
 * chain in a single order (`filterRefs`); Kroxylicious applies it in list order
 * to inbound messages and in reverse order to outbound messages.
 */
export function outboundOrder<T>(chain: T[]): T[] {
  return [...chain].reverse();
}

/**
 * The i18n key for a filter's type, or null when the type is not one of the
 * known short names (or the type is an error or missing). Unknown short names
 * and class names are displayed as written (shortened to the simple name).
 */
export function filterTypeKey(
  filterType: string | JsonApiError | null | undefined,
): string | null {
  if (typeof filterType !== 'string' || !filterType) return null;
  return FILTER_TYPE_KEYS[shortFilterType(filterType)] ?? null;
}
