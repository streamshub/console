import { KafkaCluster, KafkaProxy } from '@/api/types';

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

export type ProxyStatus = 'Ready' | 'NotReady';

/**
 * The proxy's readiness from its `Ready` condition. Returns undefined when the
 * status is unknown (no conditions, or no Ready condition reported).
 */
export function getProxyStatus(proxy?: KafkaProxy): ProxyStatus | undefined {
  const conditions = proxy?.attributes.conditions;
  if (!conditions) return undefined;
  const ready = conditions.find((c) => c.type === 'Ready');
  if (!ready) return undefined;
  return ready.status === 'True' ? 'Ready' : 'NotReady';
}
