import { useParams } from 'react-router';
import { useVirtualClusterFilters } from '@/api/hooks/useVirtualCluster';
import { FilterOverview } from './FilterOverview';

export function FiltersPage() {
  const { kafkaId } = useParams<{ kafkaId: string }>();
  const { data } = useVirtualClusterFilters(kafkaId);
  return <FilterOverview filters={data?.data ?? []} />;
}
