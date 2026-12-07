import { KafkaCluster, KafkaProxy } from '@/api/types';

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