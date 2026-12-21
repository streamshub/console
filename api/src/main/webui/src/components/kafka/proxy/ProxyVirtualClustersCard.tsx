/**
 * Proxy Virtual Clusters Card
 *
 * Lists the virtual clusters served by the proxy.
 */
import { Link } from 'react-router';
import { useTranslation } from 'react-i18next';
import {
  Card,
  CardBody,
  CardTitle,
  Divider,
  EmptyState,
  EmptyStateActions,
  EmptyStateBody,
  EmptyStateFooter,
  List,
  ListItem,
  Skeleton,
} from '@patternfly/react-core';
import { ExternalLinkAltIcon } from '@patternfly/react-icons';
import { KafkaCluster } from '@/api/types';
import { useShowLearning } from '@/hooks/useShowLearning';

export interface ProxyVirtualClustersCardProps {
  virtualClusters: KafkaCluster[];
  isLoading?: boolean;
}

export function ProxyVirtualClustersCard({
  virtualClusters,
  isLoading = false,
}: ProxyVirtualClustersCardProps) {
  const { t } = useTranslation();
  const showLearning = useShowLearning();

  return (
    <Card component='div' isFullHeight isCompact>
      <CardTitle
        subtitle={t('kroxyliciousProxy.virtualClustersDescription')}
      >
        <b>{t('kroxyliciousProxy.virtualClusters')}</b>
      </CardTitle>
      <CardBody>
        {isLoading ? (
          <Skeleton width='60%' />
        ) : virtualClusters.length === 0 ? (
          <EmptyState variant='xs'>
            <EmptyStateBody>
              {t('kroxyliciousProxy.virtualClustersEmptyState')}
            </EmptyStateBody>
            {showLearning && (
              <EmptyStateFooter>
                <EmptyStateActions>
                  <a
                    href={t('kroxyliciousProxy.learnMoreLink')}
                    target='_blank'
                    rel='noopener noreferrer'
                    className='pf-v6-u-font-size-sm'
                  >
                    {t('kroxyliciousProxy.learnMore')} <ExternalLinkAltIcon />
                  </a>
                </EmptyStateActions>
              </EmptyStateFooter>
            )}
          </EmptyState>
        ) : (
          <>
            <Divider />
            <List isPlain style={{ paddingTop: '1rem' }}>
              {virtualClusters.map((cluster) => (
                <ListItem key={cluster.id}>
                  <Link
                    to={`/kafka/${cluster.id}`}
                    style={{ textDecoration: 'none' }}
                  >
                    {cluster.attributes.name}
                  </Link>
                </ListItem>
              ))}
            </List>
          </>
        )}
      </CardBody>
    </Card>
  );
}
