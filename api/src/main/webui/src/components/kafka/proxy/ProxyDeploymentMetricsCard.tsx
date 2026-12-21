/**
 * Proxy Deployment Metrics Card
 *
 * Shows the proxy deployment's CPU and memory usage over time, per pod.
 *
 * Split in two:
 * - ProxyDeploymentMetricsCard      -> data fetching (when the API exists)
 * - ProxyDeploymentMetricsCardView  -> pure UI, takes everything as props
 */
import { useTranslation } from 'react-i18next';
import {
  Card,
  CardBody,
  CardTitle,
  Divider,
  EmptyState,
  EmptyStateBody,
  Stack,
  StackItem,
  Title,
  Tooltip,
} from '@patternfly/react-core';
import { ChartLineIcon, HelpIcon } from '@patternfly/react-icons';
import { ChartSkeletonLoader } from '@/components/kafka/overview/ChartSkeletonLoader';
import { DurationOptions, TimeSeriesMetrics } from '@/components/kafka/overview/utils/types';
import { ProxyCpuUsageChart } from './charts/ProxyCpuUsageChart';
import { ProxyMemoryUsageChart } from './charts/ProxyMemoryUsageChart';

/**
 * The proxy metrics API is not available yet: until it is, the card renders
 * its empty state rather than fake data.
 */
export function ProxyDeploymentMetricsCard() {
  return (
    <ProxyDeploymentMetricsCardView
      cpuUsage={{}}
      memoryUsage={{}}
      metricsAvailable={false}
    />
  );
}

export interface ProxyDeploymentMetricsCardViewProps {
  /** CPU usage per pod. */
  cpuUsage: Record<string, TimeSeriesMetrics>;
  /** Memory usage per pod. */
  memoryUsage: Record<string, TimeSeriesMetrics>;
  duration?: DurationOptions;
  isLoading?: boolean;
  hasError?: boolean;
  metricsAvailable?: boolean;
}

export function ProxyDeploymentMetricsCardView({
  cpuUsage,
  memoryUsage,
  duration = DurationOptions.Last5minutes,
  isLoading = false,
  hasError = false,
  metricsAvailable = true,
}: ProxyDeploymentMetricsCardViewProps) {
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
    content = (
      <Stack hasGutter>
        <StackItem>
          <ChartSkeletonLoader />
        </StackItem>
        <StackItem>
          <ChartSkeletonLoader />
        </StackItem>
      </Stack>
    );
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
      <Stack hasGutter>
        <StackItem>
          <b>
            {t('ClusterChartsCard.cpu_usage')}{' '}
            <Tooltip content={t('ClusterChartsCard.cpu_usage_tooltip')}>
              <HelpIcon />
            </Tooltip>
          </b>
        </StackItem>
        <StackItem>
          <ProxyCpuUsageChart usages={cpuUsage} duration={duration} />
        </StackItem>
        <StackItem>
          <Divider />
        </StackItem>
        <StackItem>
          <b>
            {t('ClusterChartsCard.memory_usage')}{' '}
            <Tooltip content={t('ClusterChartsCard.memory_usage_tooltip')}>
              <HelpIcon />
            </Tooltip>
          </b>
        </StackItem>
        <StackItem>
          <ProxyMemoryUsageChart usages={memoryUsage} duration={duration} />
        </StackItem>
      </Stack>
    );
  }

  return (
    <Card isFullHeight>
      <CardTitle>{t('kroxyliciousProxy.deploymentMetrics')}</CardTitle>
      <CardBody>{content}</CardBody>
    </Card>
  );
}
