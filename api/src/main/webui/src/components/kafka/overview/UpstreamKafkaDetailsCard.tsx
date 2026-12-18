import { KafkaCluster } from '@/api/types';
import {
  Card,
  CardBody,
  CardTitle,
  Divider,
  Grid,
  GridItem,
  Skeleton,
  Title,
  Tooltip,
  Truncate,
} from '@patternfly/react-core';
import { HelpIcon } from '@patternfly/react-icons';
import { useTranslation } from 'react-i18next';
import { Link } from 'react-router';

export interface UpstreamKafkaDetailsCardProps {
  cluster: KafkaCluster | undefined;
  groupsCount: number | undefined;
  brokersOnline: number;
  brokersTotal: number;
  isLoading: boolean;
  /**
   * Name of the target's Kroxylicious KafkaService. Shown when the target is
   * not a console cluster the user can view (`cluster` is undefined).
   */
  targetName?: string | null;
}

export function UpstreamKafkaDetailsCard({
  cluster,
  groupsCount,
  brokersOnline,
  brokersTotal,
  isLoading,
  targetName,
}: UpstreamKafkaDetailsCardProps) {
  const { t } = useTranslation();
  const isManaged = cluster?.meta?.managed;
  // The target is not a console cluster, or cannot be read: its broker and
  // group counts are unknown, which is not the same as zero.
  const isUnknown = !isLoading && !cluster;
  const notAvailable = t('ClustersTable.not_available');

  const COLS = { span: 12, md: 6, xl: 3 } as const;

  const headers = [
    t('ClusterCard.clusterName'),
    t('ClusterCard.online_brokers'),
    t('ClusterCard.consumer_groups'),
    t('ClusterCard.kafka_version'),
  ];

  const values = [
    isLoading ? (
      <Skeleton width='60%' />
    ) : (
      <Truncate
        content={cluster?.attributes.name ?? targetName ?? notAvailable}
      />
    ),
    isLoading ? (
      <Skeleton width='40%' />
    ) : isUnknown ? (
      notAvailable
    ) : (
      <>
        {brokersOnline}/{brokersTotal}
      </>
    ),
    isLoading ? (
      <Skeleton width='40%' />
    ) : isUnknown ? (
      notAvailable
    ) : (
      // The count is the upstream cluster's, so link to the upstream cluster
      <Link to={`/kafka/${cluster?.id}/groups`}>{groupsCount ?? 0}</Link>
    ),
    isLoading ? (
      <Skeleton width='50%' />
    ) : cluster?.attributes.kafkaVersion ? (
      <>
        {cluster.attributes.kafkaVersion}
        {!isManaged && (
          <>
            {' '}
            <Tooltip content={t('ClustersTable.version_derived')}>
              <HelpIcon />
            </Tooltip>
          </>
        )}
      </>
    ) : (
      notAvailable
    ),
  ];

  return (
    <Card>
      <CardTitle>
        {t('kafka.upstreamKafkaDetails')}{' '}
        <Tooltip content={t('kafka.upstreamKafkaDetailsTooltip')}>
          <HelpIcon />
        </Tooltip>
      </CardTitle>
      <CardBody>
        <Grid hasGutter>
          {headers.map((h) => (
            <GridItem key={h} {...COLS}>
              <Title headingLevel='h3' size='md'>
                {h}
              </Title>
            </GridItem>
          ))}
        </Grid>
        <Divider className='pf-v6-u-my-md' />
        <Grid hasGutter>
          {values.map((v, i) => (
            <GridItem key={headers[i]} {...COLS}>
              {v}
            </GridItem>
          ))}
        </Grid>
      </CardBody>
    </Card>
  );
}
