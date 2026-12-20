/**
 * Filters Page - The filter chain of a virtual cluster
 */
import { useMemo } from 'react';
import { Navigate, useParams, useSearchParams } from 'react-router';
import { useTranslation } from 'react-i18next';
import {
  Content,
  Drawer,
  DrawerContent,
  DrawerContentBody,
  EmptyState,
  EmptyStateActions,
  EmptyStateBody,
  EmptyStateFooter,
  PageSection,
  Tab,
  TabTitleText,
  Tabs,
  Title,
} from '@patternfly/react-core';
import { ExternalLinkAltIcon, SearchIcon } from '@patternfly/react-icons';
import { useKafkaCluster } from '@/api/hooks/useKafkaClusters';
import {
  useVirtualClusterFilter,
  useVirtualClusterFilters,
} from '@/api/hooks/useVirtualCluster';
import { isVirtualCluster } from '@/utils/virtualCluster';
import { useShowLearning } from '@/hooks/useShowLearning';
import { outboundOrder } from '@/utils/proxy';
import { ProxyFilter } from '@/api/types';
import { FilterChainTable } from '@/components/kafka/filters/FilterChainTable';
import { FilterYamlPanel } from '@/components/kafka/filters/FilterYamlPanel';

export type FilterDirection = 'inbound' | 'outbound';

const CLUSTER_FIELDS =
  'name,namespace,status,kafkaVersion,creationTimestamp,listeners,conditions';

export function FiltersPage() {
  const { kafkaId } = useParams<{ kafkaId: string }>();
  const showLearning = useShowLearning();

  const { data: clusterData, isLoading: clusterLoading } = useKafkaCluster(
    kafkaId,
    { fields: CLUSTER_FIELDS },
  );
  const cluster = clusterData?.data;
  const isVirtual = cluster ? isVirtualCluster(cluster) : false;

  const [searchParams, setSearchParams] = useSearchParams();
  const selectedFilterId = searchParams.get('filter') ?? undefined;
  const direction: FilterDirection =
    searchParams.get('direction') === 'outbound' ? 'outbound' : 'inbound';

  const { data, isLoading, isError } = useVirtualClusterFilters(
    isVirtual ? kafkaId : undefined,
  );
  const chain = useMemo(() => data?.data ?? [], [data]);

  const selectedEntry = useMemo(
    () =>
      chain.find(
        (entry) => entry.id === selectedFilterId && !entry.meta?.restricted,
      ),
    [chain, selectedFilterId],
  );

  const {
    data: describedData,
    isLoading: isDescribing,
    error: describeError,
  } = useVirtualClusterFilter(
    isVirtual && selectedEntry ? kafkaId : undefined,
    selectedEntry?.id,
  );

  // Filters only exist for virtual clusters
  if (cluster && !isVirtual) {
    return <Navigate to={`/kafka/${kafkaId}/overview`} replace />;
  }

  const setParam = (key: string, value: string | undefined) => {
    setSearchParams(
      (prev) => {
        const next = new URLSearchParams(prev);
        if (value === undefined) {
          next.delete(key);
        } else {
          next.set(key, value);
        }
        return next;
      },
      { replace: true },
    );
  };

  return (
    <FiltersPageView
      chain={chain}
      direction={direction}
      onDirectionChange={(next) =>
        setParam('direction', next === 'outbound' ? 'outbound' : undefined)
      }
      selectedFilterId={selectedEntry?.id}
      onSelectFilter={(filter) => setParam('filter', filter.id)}
      onClearSelection={() => setParam('filter', undefined)}
      described={describedData?.data}
      isDescribing={isDescribing}
      describeError={describeError}
      isLoading={clusterLoading || isLoading}
      isError={isError}
      showLearning={showLearning}
    />
  );
}

export interface FiltersPageViewProps {
  chain: ProxyFilter[];
  direction: FilterDirection;
  onDirectionChange: (direction: FilterDirection) => void;
  selectedFilterId?: string;
  onSelectFilter: (filter: ProxyFilter) => void;
  onClearSelection: () => void;
  described?: ProxyFilter;
  isDescribing?: boolean;
  describeError?: unknown;
  isLoading?: boolean;
  isError?: boolean;
  showLearning?: boolean;
}

export function FiltersPageView({
  chain,
  direction,
  onDirectionChange,
  selectedFilterId,
  onSelectFilter,
  onClearSelection,
  described,
  isDescribing = false,
  describeError,
  isLoading = false,
  isError = false,
  showLearning = true,
}: FiltersPageViewProps) {
  const { t } = useTranslation();

  const displayed = useMemo(
    () => (direction === 'outbound' ? outboundOrder(chain) : chain),
    [chain, direction],
  );

  const selectedEntry = useMemo(
    () =>
      chain.find(
        (entry) => entry.id === selectedFilterId && !entry.meta?.restricted,
      ),
    [chain, selectedFilterId],
  );

  let body: React.ReactNode;
  if (isLoading) {
    body = (
      <EmptyState>
        <EmptyStateBody>{t('common.loading')}</EmptyStateBody>
      </EmptyState>
    );
  } else if (isError) {
    body = (
      <EmptyState
        status='danger'
        titleText={t('filterCard.errorTitle')}
        headingLevel='h2'
      >
        <EmptyStateBody>{t('filterCard.errorDescription')}</EmptyStateBody>
      </EmptyState>
    );
  } else if (chain.length === 0) {
    body = (
      <EmptyState
        variant='lg'
        icon={SearchIcon}
        titleText={t('filtersPage.noFilters')}
        headingLevel='h2'
      >
        <EmptyStateBody>{t('filterCard.noFilters')}</EmptyStateBody>
        {showLearning && (
          <EmptyStateFooter>
            <EmptyStateActions>
              <a
                href={t('filterCard.learnMoreLink')}
                target='_blank'
                rel='noopener noreferrer'
              >
                {t('filterCard.learnMore')} <ExternalLinkAltIcon />
              </a>
            </EmptyStateActions>
          </EmptyStateFooter>
        )}
      </EmptyState>
    );
  } else {
    body = (
      <Drawer isExpanded={!!selectedEntry} isInline>
        <DrawerContent
          panelContent={
            <FilterYamlPanel
              filter={selectedEntry}
              described={described}
              isDescribing={isDescribing}
              describeError={describeError}
              onClose={onClearSelection}
            />
          }
        >
          <DrawerContentBody>
            <Tabs
              activeKey={direction}
              onSelect={(_event, key) =>
                onDirectionChange(key === 'outbound' ? 'outbound' : 'inbound')
              }
              aria-label={t('filtersPage.directionsAriaLabel')}
            >
              <Tab
                eventKey='inbound'
                title={<TabTitleText>{t('filtersPage.inbound')}</TabTitleText>}
              />
              <Tab
                eventKey='outbound'
                title={<TabTitleText>{t('filtersPage.outbound')}</TabTitleText>}
              />
            </Tabs>
            <FilterChainTable
              filters={displayed}
              selectedId={selectedEntry?.id}
              onSelect={onSelectFilter}
              ariaLabel={
                direction === 'outbound'
                  ? t('filtersPage.outboundTableAriaLabel')
                  : t('filtersPage.inboundTableAriaLabel')
              }
            />
          </DrawerContentBody>
        </DrawerContent>
      </Drawer>
    );
  }

  return (
    <>
      <PageSection>
        <Title headingLevel='h1' size='2xl'>
          {t('kafka.filters')}
        </Title>
        <Content component='p'>{t('filtersPage.description')}</Content>
      </PageSection>
      <PageSection isFilled>{body}</PageSection>
    </>
  );
}
