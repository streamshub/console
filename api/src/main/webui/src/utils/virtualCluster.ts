import { KafkaCluster } from '@/api/types';

export const VIRTUAL_CLUSTER_KIND = 'virtualkafkaclusters.kroxylicious.io';

export const CLUSTER_TYPE_COLOR = { kafka: 'blue', virtual: 'purple' } as const;

export function isVirtualCluster(cluster: KafkaCluster): boolean {
    return cluster.meta?.kind === VIRTUAL_CLUSTER_KIND;
}