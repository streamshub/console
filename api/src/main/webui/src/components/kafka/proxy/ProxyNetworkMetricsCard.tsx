/**
 * Proxy Network Metrics Card
 *
 * Shows the proxy's network throughput: bytes incoming and outgoing over time.
 *
 * Split in two:
 * - ProxyNetworkMetricsCard      -> data fetching (when the API exists)
 * - ProxyNetworkMetricsCardView  -> pure UI, takes everything as props
 */
import { useTranslation } from 'react-i18next';
import {
  Card,
  CardBody,
  CardTitle,
  EmptyState,
  EmptyStateBody,
  Title,
  Tooltip,
} from '@patternfly/react-core';
import { ChartLineIcon, HelpIcon } from '@patternfly/react-icons';
import { ChartSkeletonLoader } from '@/components/kafka/overview/ChartSkeletonLoader';
import {
  DurationOptions,
  TimeSeriesMetrics,
} from '@/components/kafka/overview/utils/types';
import { ProxyNetworkThroughputChart } from './charts/ProxyNetworkThroughputChart';

/**
 * The proxy metrics API is not available yet: until it is, the card renders
 * its empty state rather than fake data.
 */
export function ProxyNetworkMetricsCard() {
  return (
    <ProxyNetworkMetricsCardView
      incoming={{}}
      outgoing={{}}
      metricsAvailable={false}
    />
  );
}

export interface ProxyNetworkMetricsCardViewProps {
  /** Bytes incoming series, keyed by pod. */
  incoming: Record<string, TimeSeriesMetrics>;
  /** Bytes outgoing series, keyed by pod. */
  outgoing: Record<string, TimeSeriesMetrics>;
  duration?: DurationOptions;
  isLoading?: boolean;
  hasError?: boolean;
  metricsAvailable?: boolean;
}

export function ProxyNetworkMetricsCardView({
  incoming,
  outgoing,
  duration = DurationOptions.Last5minutes,
  isLoading = false,
  hasError = false,
  metricsAvailable = true,
}: ProxyNetworkMetricsCardViewProps) {
  const { t } = useTranslation();

  let content: React.ReactNode;
  if (!metricsAvailable) {
    content = (
      <EmptyState>
        <ChartLineIcon />
        <Title headingLevel='h4' size='lg'>
          {t('kroxyliciousProxy.metricsUnavailable')}
        </Title>
        <EmptyStateBody>
          {t('kroxyliciousProxy.metricsUnavailableDescription')}
        </EmptyStateBody>
      </EmptyState>
    );
  } else if (isLoading) {
    content = <ChartSkeletonLoader />;
  } else if (hasError) {
    content = (
      <EmptyState>
        <ChartLineIcon />
        <Title headingLevel='h4' size='lg'>
          {t('ClusterChartsCard.error_loading_metrics')}
        </Title>
        <EmptyStateBody>
          {t('ClusterChartsCard.error_loading_metrics_description')}
        </EmptyStateBody>
      </EmptyState>
    );
  } else {
    content = (
      <>
        <b>
          {t('kroxyliciousProxy.networkThroughput')}{' '}
          <Tooltip content={t('kroxyliciousProxy.totalBytesIncomingOutgoing')}>
            <HelpIcon />
          </Tooltip>
        </b>
        <ProxyNetworkThroughputChart
          incoming={incoming}
          outgoing={outgoing}
          duration={duration}
        />
      </>
    );
  }

  return (
    <Card isFullHeight>
      <CardTitle>{t('kroxyliciousProxy.networkMetrics')}</CardTitle>
      <CardBody>{content}</CardBody>
    </Card>
  );
}
