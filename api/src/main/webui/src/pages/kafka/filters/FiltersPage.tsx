/**
 * Filters Page - Placeholder for the virtual cluster filters page
 *
 * The full Filters page (with the selected filter shown) is tracked separately
 * in #3177. This placeholder keeps the "Filters" navigation item and the
 * "Active filters" card links from pointing at a missing route. The card
 * links pass the selected filter as the `filter` search parameter.
 */

import { Navigate, useParams } from 'react-router';
import { useTranslation } from 'react-i18next';
import { PageSection, Title } from '@patternfly/react-core';
import { useKafkaCluster } from '@/api/hooks/useKafkaClusters';
import { useVirtualClusterFilters } from '@/api/hooks/useVirtualCluster';
import { FilterCard } from '@/components/kafka/overview/FilterCard';
import { isVirtualCluster } from '@/utils/virtualCluster';

export function FiltersPage() {
  const { t } = useTranslation();
  const { kafkaId } = useParams<{ kafkaId: string }>();

  // Same fields as KafkaLayout, so both share one cached request
  const { data: clusterData, isLoading: clusterLoading } = useKafkaCluster(
    kafkaId,
    {
      fields:
        'name,namespace,status,kafkaVersion,creationTimestamp,listeners,conditions',
    }
  );
  const cluster = clusterData?.data;
  const isVirtual = cluster ? isVirtualCluster(cluster) : false;

  const { data, isLoading, isError } = useVirtualClusterFilters(
    isVirtual ? kafkaId : undefined
  );
  const filters = data?.data ?? [];

  // Filters only exist for virtual clusters
  if (cluster && !isVirtual) {
    return <Navigate to={`/kafka/${kafkaId}/overview`} replace />;
  }

  return (
    <>
      <PageSection>
        <Title headingLevel="h1" size="2xl">
          {t('kafka.filters')}
        </Title>
      </PageSection>
      <PageSection isFilled>
        <FilterCard
          filters={filters}
          isLoading={clusterLoading || isLoading}
          isError={isError}
        />
      </PageSection>
    </>
  );
}
