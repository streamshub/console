import { KafkaProxy } from '@/api/types';
import { ResourceListParams, useResourceList } from './useResourceList';
import { useQuery } from '@tanstack/react-query';
import { apiClient, ApiError } from '../client';

export function useKafkaProxies(params?: ResourceListParams) {
  return useResourceList<KafkaProxy>('kafkaProxies', '/api/kafkaproxies', params);
}

export function useKafkaProxy(proxyId: string | undefined) {
  return useQuery({
    queryKey: ['kafka-proxy', proxyId],
    queryFn: () => apiClient.get<{ data: KafkaProxy }>(`/api/kafkaproxies/${proxyId}`),
    enabled: !!proxyId,
    retry: (count, error) =>
      !(error instanceof ApiError && [400, 404].includes(error.status)) && count < 3,
  });
}
