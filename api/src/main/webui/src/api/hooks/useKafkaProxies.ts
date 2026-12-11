import { KafkaProxy } from '@/api/types';
import { ResourceListParams, useResourceList } from './useResourceList';
import { useQuery } from '@tanstack/react-query';
import { apiClient, ApiError } from '../client';

export function useKafkaProxies(params?: ResourceListParams) {
  return useResourceList<KafkaProxy>('kafkaproxies', '/api/kafkaproxies', params);
}

export function useKafkaProxy(proxyId: string | undefined, fields?: string) {
  return useQuery({
    queryKey: ['kafka-proxy', proxyId, fields],
    queryFn: () =>
      apiClient.get<{ data: KafkaProxy }>(
        `/api/kafkaproxies/${proxyId}${fields ? `?fields[kafkaproxies]=${fields}` : ''}`,
      ),
    enabled: !!proxyId,
    retry: (count, error) =>
      !(error instanceof ApiError && [400, 404].includes(error.status)) && count < 3,
  });
}