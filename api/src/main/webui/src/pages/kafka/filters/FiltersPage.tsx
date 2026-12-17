/**
 * Filters Page - Placeholder for the virtual cluster filters page
 *
 * The full Filters page (with the selected filter shown) is tracked separately
 * in #3177. This placeholder keeps the "Filters" navigation item and the
 * "Active filters" card links from pointing at a missing route.
 */

import { useParams } from 'react-router';
import { useTranslation } from 'react-i18next';
import { PageSection, Title } from '@patternfly/react-core';
import { useVirtualClusterFilters } from '@/api/hooks/useVirtualCluster';
import { FilterCard } from '@/components/kafka/overview/FilterCard';

export function FiltersPage() {
  const { t } = useTranslation();
  const { kafkaId } = useParams<{ kafkaId: string }>();

  const { data, isLoading } = useVirtualClusterFilters(kafkaId);
  const filters = data?.data ?? [];

  return (
    <>
      <PageSection>
        <Title headingLevel="h1" size="2xl">
          {t('kafka.filters')}
        </Title>
      </PageSection>
      <PageSection isFilled>
        <FilterCard filters={filters} isLoading={isLoading} />
      </PageSection>
    </>
  );
}
