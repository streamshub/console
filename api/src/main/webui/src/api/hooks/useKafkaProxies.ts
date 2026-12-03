import { useMemo } from 'react';
import { KafkaCluster, KafkaProxy } from '@/api/types';
import { isVirtualCluster } from '@/utils/virtualCluster';


// --- Static mock data: replace with real API calls ---------------------------
const mockProxies: KafkaProxy[] = [
  { id: 'proxy-1', type: 'kafkaproxies', attributes: { name: 'my-proxy', namespace: 'kroxylicious' } },
  { id: 'proxy-2', type: 'kafkaproxies', attributes: { name: 'edge-proxy', namespace: 'messaging' } },
];
// -----------------------------------------------------------------------------

/** TODO: replace with GET /api/kafkaproxies */
export function useKafkaProxies() {
    return { data: mockProxies, isLoading: false };
}

/**
 * Which proxy manages which virtual cluster (cluster id -> proxy id).
 * TODO: comes from the backend once the proxy linkage exists; the clusters
 * parameter is only needed by this mock, so the real hook won't take it.
 */
export function useProxyLinks(clusters: KafkaCluster[] | undefined) {
    return useMemo(() => {
        const links: Record<string, string> = {};
        (clusters ?? []).filter(isVirtualCluster).forEach((c, i) => {
            links[c.id] = mockProxies[i % mockProxies.length].id;
        });
        return links;
    }, [clusters]);
}