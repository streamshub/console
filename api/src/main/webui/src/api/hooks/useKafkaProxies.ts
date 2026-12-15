import { useQuery } from '@tanstack/react-query';
import { ApiError } from '../client';
import { MOCK_PROXIES } from '../mocks/kroxylicious';

// TODO(live-api): the proxy API is not available yet, so both hooks resolve
// from mock data. Replace the queryFn bodies with `apiClient.get` calls to
// `/api/kafkaproxies` (and `/api/kafkaproxies/{id}`) once it exists.

export function useKafkaProxies() {
  return useQuery({
    queryKey: ['kafka-proxies'],
    queryFn: async () => ({ data: MOCK_PROXIES }),
  });
}

export function useKafkaProxy(proxyId: string | undefined, fields?: string) {
  return useQuery({
    queryKey: ['kafka-proxy', proxyId, fields],
    queryFn: async () => {
      const proxy = MOCK_PROXIES.find((p) => p.id === proxyId);
      if (!proxy) {
        throw new ApiError(404, 'Not Found');
      }
      return { data: proxy };
    },
    enabled: !!proxyId,
    retry: (count, error) =>
      !(error instanceof ApiError && [400, 404].includes(error.status)) && count < 3,
  });
}
