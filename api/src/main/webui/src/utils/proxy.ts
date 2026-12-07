import { KafkaCluster, KafkaProxy } from '@/api/types';
import { ProxyStatus } from '@/pages/Kroxylicious/ProxyDetailsCard';

export function getProxyStatus(proxy?: KafkaProxy): ProxyStatus | undefined {
  const conditions = proxy?.attributes.conditions;
  if (!conditions) return undefined; // not reported by the CR
  return conditions.some((c) => c.type === "Ready" && c.status === "True")
    ? "Ready"
    : "NotReady";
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