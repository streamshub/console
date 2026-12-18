/**
 * Ingress Metrics Card Component
 *
 * Connections made to a virtual cluster over time. The metrics API for
 * virtual clusters is still being defined (#3244), so for now the card shows
 * the same "no data" empty state a Kafka cluster shows without Prometheus.
 */

import { useTranslation } from 'react-i18next';
import {
  Card,
  CardBody,
  CardHeader,
  CardTitle,
  Content,
  EmptyState,
  EmptyStateBody,
  Title,
} from '@patternfly/react-core';
import { ChartLineIcon } from '@patternfly/react-icons';

export function IngressMetricsCard() {
  const { t } = useTranslation();

  return (
    <Card component='div' isFullHeight>
      <CardHeader>
        <Content>
          <CardTitle>{t('ingressMetricsCard.title')}</CardTitle>
          <Content component='small'>
            {t('ingressMetricsCard.description')}
          </Content>
        </Content>
      </CardHeader>
      <CardBody>
        <EmptyState>
          <ChartLineIcon />
          <Title headingLevel='h4' size='lg'>
            {t('ClusterChartsCard.data_unavailable')}
          </Title>
          <EmptyStateBody>{t('ingressMetricsCard.unavailable')}</EmptyStateBody>
        </EmptyState>
      </CardBody>
    </Card>
  );
}
