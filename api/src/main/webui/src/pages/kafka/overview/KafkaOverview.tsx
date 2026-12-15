/**
 * Kafka Overview Page - Cluster dashboard
 *
 * Displays comprehensive overview of a Kafka cluster including:
 * - Cluster details and status
 * - Broker and consumer group counts
 * - Topics and partitions statistics
 * - Recently viewed topics
 * - Metrics charts (placeholder for now)
 */

import { Link, useParams } from 'react-router';
import { useTranslation } from 'react-i18next';
import {
  PageSection,
  Title,
  Content,
  Flex,
  FlexItem,
  Button,
} from '@patternfly/react-core';
import { useKafkaCluster } from '@/api/hooks/useKafkaClusters';
import { useTopics } from '@/api/hooks/useTopics';
import { useGroups } from '@/api/hooks/useGroups';
import { useNodes } from '@/api/hooks/useNodes';
import { useViewedTopics } from '@/api/hooks/useViewedTopics';
import { useShowLearning } from '@/hooks/useShowLearning';
import { OverviewLayout } from '@/components/kafka/overview/OverviewLayout';
import { ClusterCard } from '@/components/kafka/overview/ClusterCard';
import { UpstreamKafkaDetailsCard } from '@/components/kafka/overview/UpstreamKafkaDetailsCard';
import { FilterCard } from '@/components/kafka/overview/FilterCard';
import { ClusterChartsCard } from '@/components/kafka/overview/ClusterChartsCard';
import { RecentTopicsCard } from '@/components/kafka/overview/RecentTopicsCard';
import { TopicsPartitionsCard } from '@/components/kafka/overview/TopicsPartitionsCard';
import { TopicChartsCard } from '@/components/kafka/overview/TopicChartsCard';
import { ClusterConnectionProvider } from '@/components/kafka/overview/ClusterConnectionProvider';
import { ClusterConnectionDrawer } from '@/components/kafka/overview/ClusterConnectionDrawer';
import { useOpenClusterConnectionPanel } from '@/components/kafka/overview/ClusterConnectionContext';
import {
  useProxyForVirtualCluster,
  useTargetCluster,
  useVirtualClusterFilters,
  useVirtualClusterGateways,
} from '@/api/hooks/useVirtualCluster';
import { isVirtualCluster as isVirtualKafkaCluster } from '@/utils/virtualCluster';
import type { Node, Topic, TopicListMeta } from '@/api/types';
import { useMemo } from 'react';

function KafkaOverviewContent() {
  const { t } = useTranslation();
  const { kafkaId } = useParams<{ kafkaId: string }>();
  const openConnectionPanel = useOpenClusterConnectionPanel();
  const showLearning = useShowLearning();

  // Fetch cluster data with conditions field
  const { data: clusterData, isLoading: clusterLoading } = useKafkaCluster(
    kafkaId,
    {
      fields:
        'name,namespace,status,kafkaVersion,creationTimestamp,listeners,conditions',
    }
  );
  const rawCluster = clusterData?.data;
  const isVirtualCluster = rawCluster ? isVirtualKafkaCluster(rawCluster) : false;

  // Fetch topics summary for partition counts
  const { data: topicsSummaryData, isLoading: topicsSummaryLoading } =
    useTopics(kafkaId, {
      fields: 'status',
      page: {
        size: 1,
      },
    });

  // Fetch all topics for topic charts filter
  const { data: allTopicsData } = useTopics(kafkaId, {
    fields: 'name,visibility',
    filters: {
      visibility: ['internal', 'external'],
    },
    page: {
      sort: 'name',
      size: 100,
    },
  });

  // Fetch groups count
  const { data: groupsData, isLoading: groupsLoading } = useGroups(kafkaId, {
    fields: 'groupId',
    page: {
      size: 1,
    },
  });

  // Get viewed topics from localStorage
  const { viewedTopics } = useViewedTopics(kafkaId);

  // Fetch nodes to get broker counts and for charts
  const { data: nodesData } = useNodes(kafkaId, {
    fields: 'roles,broker',
    page: { size: 100 },
  });

  // Calculate broker counts
  const brokersTotal = useMemo(
    () =>
      nodesData?.data?.filter((node: Node) =>
        node.attributes.roles?.includes('broker')
      ).length ?? 0,
    [nodesData?.data]
  );

  // Count online brokers (those with Running status)
  const brokersOnline = useMemo(
    () =>
      nodesData?.data?.filter(
        (node: Node) =>
          node.attributes.roles?.includes('broker') &&
          node.attributes.broker?.status === 'Running'
      ).length ?? brokersTotal, // Default to total if status not available
    [nodesData?.data, brokersTotal]
  );

  // Get groups count from meta
  const groupsCount = groupsData?.meta?.page?.total;

  // Get topic statistics from meta.summary (if available)
  const topicsMeta: TopicListMeta | undefined =
    topicsSummaryData?.meta as TopicListMeta;
  const totalTopics = topicsMeta?.page?.total ?? 0;

  // Calculate partition statistics
  // Note: The API should return summary data, but we'll use safe defaults
  const totalPartitions = topicsMeta?.summary?.totalPartitions ?? 0;
  const fullyReplicated = topicsMeta?.summary?.statuses?.FullyReplicated ?? 0;
  const underReplicated =
    (topicsMeta?.summary?.statuses?.UnderReplicated ?? 0) +
    (topicsMeta?.summary?.statuses?.PartiallyOffline ?? 0);
  const offline = topicsMeta?.summary?.statuses?.Offline ?? 0;

  // Virtual clusters don't have metrics
  const metricsAvailable = !isVirtualCluster;

  // Prepare nodes list for charts
  const nodes = useMemo(
    () =>
      nodesData?.data
        ?.filter((node: Node) => node.attributes.roles?.includes('broker'))
        .map((node: Node) => ({
          id: parseInt(node.id, 10),
          name: `Node ${node.id}`,
        })) ?? [],
    [nodesData?.data]
  );

  // Prepare topics list for charts
  const topics = useMemo(
    () =>
      allTopicsData?.data?.map((topic: Topic) => ({
        id: topic.id,
        name: topic.attributes.name,
        isInternal: topic.attributes.visibility === 'internal',
      })) ?? [],
    [allTopicsData?.data]
  );

  // TODO(live-api): gateways, target cluster, proxy and filters come from mock data for now
  const { data: gatewaysData } = useVirtualClusterGateways(
    isVirtualCluster ? kafkaId : undefined
  );
  const cluster = useMemo(
    () =>
      rawCluster && isVirtualCluster && !rawCluster.attributes.gateways
        ? {
            ...rawCluster,
            attributes: {
              ...rawCluster.attributes,
              gateways: gatewaysData?.data,
            },
          }
        : rawCluster,
    [rawCluster, isVirtualCluster, gatewaysData?.data]
  );
  const proxy = useProxyForVirtualCluster(cluster);
  const targetCluster = useTargetCluster(cluster);
  const { data: filtersData, isLoading: filtersLoading } =
    useVirtualClusterFilters(isVirtualCluster ? kafkaId : undefined);

  const targetId = targetCluster?.id;
  const { data: targetNodesData } = useNodes(targetId, {
    fields: 'roles,broker',
    page: { size: 100 },
    enabled: !!targetId,
  });
  const { data: targetGroupsData } = useGroups(targetId, {
    fields: 'groupId',
    page: { size: 1 },
    enabled: !!targetId,
  });
  const targetBrokers = targetNodesData?.data?.filter((node: Node) =>
    node.attributes.roles?.includes('broker')
  );

  const isLoading = clusterLoading || topicsSummaryLoading || groupsLoading;

  return (
    <ClusterConnectionDrawer cluster={cluster} showLearning={showLearning}>
      <PageSection>
        <Flex
          justifyContent={{ default: 'justifyContentSpaceBetween' }}
          alignItems={{ default: 'alignItemsCenter' }}
        >
          <FlexItem>
            <Title headingLevel="h1" size="2xl">
              {t('ClusterOverview.header')}
            </Title>
            <Content component="p">{t('ClusterOverview.description')}</Content>
          </FlexItem>
          <FlexItem>
            {proxy && (
              <Button
                ouiaId={'view_kroxylicious_proxy'}
                variant="secondary"
                component={(props) => (
                  <Link {...props} to={`/kroxylicious/${proxy.id}`} />
                )}
                className="pf-v6-u-mr-sm"
              >
                {t('kroxyliciousProxy.viewProxy')}
              </Button>
            )}
            <Button
              ouiaId={'cluster_connection_details'}
              variant="primary"
              onClick={() => kafkaId && openConnectionPanel(kafkaId)}
            >
              {t('ConnectButton.cluster_connection_details')}
            </Button>
          </FlexItem>
        </Flex>
      </PageSection>

      <OverviewLayout
        clusterCard={
          <ClusterCard
            cluster={cluster}
            groupsCount={groupsCount}
            brokersOnline={brokersOnline}
            brokersTotal={brokersTotal}
            isLoading={isLoading}
            targetCluster={
              targetCluster
                ? { id: targetCluster.id, name: targetCluster.attributes.name }
                : undefined
            }
          />
        }
        clusterChartsCard={
          <ClusterChartsCard
            kafkaId={kafkaId || ''}
            nodes={nodes}
            isLoading={isLoading}
            metricsAvailable={metricsAvailable}
          />
        }
        recentTopicsCard={
          <RecentTopicsCard viewedTopics={viewedTopics} isLoading={false} />
        }
        topicsPartitionsCard={
          <TopicsPartitionsCard
            totalTopics={totalTopics}
            totalPartitions={totalPartitions}
            fullyReplicated={fullyReplicated}
            underReplicated={underReplicated}
            offline={offline}
            isLoading={isLoading}
          />
        }
        topicChartsCard={
          <TopicChartsCard
            kafkaId={kafkaId || ''}
            topics={topics}
            isLoading={isLoading}
            metricsAvailable={metricsAvailable}
            isVirtualKafkaCluster={isVirtualCluster}
          />
        }
        upstreamKafkaCard={
          isVirtualCluster ? (
            <UpstreamKafkaDetailsCard
              cluster={targetCluster}
              groupsCount={targetGroupsData?.meta?.page?.total}
              brokersOnline={
                targetBrokers?.filter(
                  (node: Node) => node.attributes.broker?.status === 'Running'
                ).length ?? 0
              }
              brokersTotal={targetBrokers?.length ?? 0}
              isLoading={isLoading}
            />
          ) : undefined
        }
        filterCard={
          isVirtualCluster ? (
            <FilterCard
              filters={filtersData?.data ?? []}
              isLoading={filtersLoading}
            />
          ) : undefined
        }
      />
    </ClusterConnectionDrawer>
  );
}

export function KafkaOverview() {
  return (
    <ClusterConnectionProvider>
      <KafkaOverviewContent />
    </ClusterConnectionProvider>
  );
}
