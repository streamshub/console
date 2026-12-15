import { KafkaCluster, KafkaProxy } from '@/api/types';

export type ProxyStatus = 'Ready' | 'NotReady';

/**
 * Derives the proxy status from its conditions.
 * Returns undefined when the CR has not reported any conditions.
 */
export function getProxyStatus(proxy?: KafkaProxy): ProxyStatus | undefined {
  const conditions = proxy?.attributes.conditions;
  if (!conditions) return undefined;
  return conditions.some((c) => c.type === 'Ready' && c.status === 'True')
    ? 'Ready'
    : 'NotReady';
}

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
