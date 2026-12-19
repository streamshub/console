/**
 * Filters Page - The filter chain of a virtual cluster
 *
 * Shows the virtual cluster's filter chain as two tabs: the order filters
 * apply to messages coming in ("Inbound filter chain") and the reverse order
 * they apply to messages going out ("Outbound filter chain"). The API returns
 * the chain as one ordered list, so the outbound tab shows it reversed.
 *
 * Selecting a filter opens a read-only side panel with the filter's YAML. The
 * selected filter and the tab are kept in the URL (`?filter=<id>` and
 * `?direction=outbound`), so the "Active filters" card on the overview can
 * link straight to a filter and the page opens with it showing (issue #3177).
 *
 * Filters only exist for virtual clusters; any other cluster is sent to its
 * overview.
 *
 * Split in two:
 * - FiltersPage      -> router params, data fetching
 * - FiltersPageView  -> pure UI, takes everything as props (used by Storybook)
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
import { ExternalLinkAltIcon } from '@patternfly/react-icons';
import { useKafkaCluster } from '@/api/hooks/useKafkaClusters';
import {
  useVirtualClusterFilter,
  useVirtualClusterFilters,
} from '@/api/hooks/useVirtualCluster';
import { useShowLearning } from '@/hooks/useShowLearning';
import { isVirtualCluster } from '@/utils/virtualCluster';
import { outboundOrder } from '@/utils/proxy';
import { ProxyFilter } from '@/api/types';
import { FilterChainTable } from '@/components/kafka/filters/FilterChainTable';
import { FilterYamlPanel } from '@/components/kafka/filters/FilterYamlPanel';

export type FilterDirection = 'inbound' | 'outbound';

// Same fields as KafkaLayout, so both share one cached request
const CLUSTER_FIELDS =
  'name,namespace,status,kafkaVersion,creationTimestamp,listeners,conditions';

/* -------------------------------------------------------------------------- */
/* Container: router + data fetching                                           */
/* -------------------------------------------------------------------------- */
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

  // The selected entry of the chain. An id may appear more than once in a
  // chain (the same filter referenced twice); the first position is shown.
  // Restricted entries have a placeholder id and no describe endpoint.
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

/* -------------------------------------------------------------------------- */
/* View: pure UI                                                               */
/* -------------------------------------------------------------------------- */
export interface FiltersPageViewProps {
  /** The filter chain in the order filters apply to messages coming in. */
  chain: ProxyFilter[];
  direction: FilterDirection;
  onDirectionChange: (direction: FilterDirection) => void;
  /** The selected filter's id, if any. */
  selectedFilterId?: string;
  onSelectFilter: (filter: ProxyFilter) => void;
  onClearSelection: () => void;
  /** The selected filter with its manifest, once described. */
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

  // Going out, the same filters apply in the reverse order.
  const displayed = useMemo(
    () => (direction === 'outbound' ? outboundOrder(chain) : chain),
    [chain, direction],
  );

  // Restricted entries have a placeholder id and no describe endpoint.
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
        variant='xl'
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
        variant='xl'
        titleText={t('filterCard.noFilters')}
        headingLevel='h2'
      >
        <EmptyStateBody>{t('filtersPage.emptyDescription')}</EmptyStateBody>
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
