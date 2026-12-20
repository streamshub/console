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

import { useParams } from 'react-router';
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
import { ClusterChartsCard } from '@/components/kafka/overview/ClusterChartsCard';
import { RecentTopicsCard } from '@/components/kafka/overview/RecentTopicsCard';
import { TopicsPartitionsCard } from '@/components/kafka/overview/TopicsPartitionsCard';
import { TopicChartsCard } from '@/components/kafka/overview/TopicChartsCard';
import { UpstreamKafkaDetailsCard } from '@/components/kafka/overview/UpstreamKafkaDetailsCard';
import { FilterCard } from '@/components/kafka/overview/FilterCard';
import { IngressMetricsCard } from '@/components/kafka/overview/IngressMetricsCard';
import { ClusterConnectionProvider } from '@/components/kafka/overview/ClusterConnectionProvider';
import {
  useTargetCluster,
  useTargetClusterDetails,
  useVirtualClusterFilters,
  isJsonApiError,
} from '@/api/hooks/useVirtualCluster';
import { isVirtualCluster as checkIsVirtualCluster } from '@/utils/virtualCluster';
import { ClusterConnectionDrawer } from '@/components/kafka/overview/ClusterConnectionDrawer';
import { useOpenClusterConnectionPanel } from '@/components/kafka/overview/ClusterConnectionContext';
import type { Node, Topic, TopicListMeta } from '@/api/types';
import { useMemo } from 'react';

function KafkaOverviewContent() {
  const { t } = useTranslation();
  const { kafkaId } = useParams<{ kafkaId: string }>();
  const openConnectionPanel = useOpenClusterConnectionPanel();
  const showLearning = useShowLearning();

  // Fetch cluster data with conditions field. `gateways` and `targetClusters`
  // are not returned by the API yet, so they are not requested: asking for
  // unknown fields makes the whole request fail.
  const { data: clusterData, isLoading: clusterLoading } = useKafkaCluster(
    kafkaId,
    {
      fields:
        'name,namespace,status,kafkaVersion,creationTimestamp,listeners,conditions',
    }
  );
  const cluster = clusterData?.data;

  const isVirtualCluster = cluster ? checkIsVirtualCluster(cluster) : false;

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

  // The Kafka metrics queries are written for Strimzi brokers, so virtual
  // clusters must not run them (#3244): until they have queries of their own,
  // the charts show their empty state.
  const metricsAvailable = !isVirtualCluster;

  // Data for the virtual-cluster-only overview cards.
  // The target comes from the cluster's `targetClusters` attribute (#3270).
  const targetCluster = useTargetCluster(cluster);
  // Fetch the console cluster behind the target when its id resolved; a null
  // or error clusterId means there is no cluster to link to / read.
  const { data: targetClusterData, isLoading: targetClusterLoading } =
    useTargetClusterDetails(targetCluster);
  const targetClusterDetails = targetClusterData?.data;
  // The target's KafkaService name is a useful label even when it is not a
  // console cluster (`clusterId` null); a JSON:API error there means we could
  // not read it, so fall back to the console cluster details when we have them.
  const targetClusterLabel =
    targetCluster && !isJsonApiError(targetCluster.clusterId)
      ? targetCluster.name
      : undefined;
  const {
    data: filtersData,
    isLoading: filtersLoading,
    isError: filtersError,
  } = useVirtualClusterFilters(isVirtualCluster ? kafkaId : undefined);
  const filters = filtersData?.data ?? [];

  // Broker and group counts for the upstream (target) Kafka cluster.
  const { data: targetNodesData, isLoading: targetNodesLoading } = useNodes(
    targetClusterDetails?.id,
    { fields: 'roles,broker', page: { size: 100 } }
  );
  const { data: targetGroupsData, isLoading: targetGroupsLoading } = useGroups(
    targetClusterDetails?.id,
    { fields: 'groupId', page: { size: 1 } }
  );
  const targetBrokersTotal = useMemo(
    () =>
      targetNodesData?.data?.filter((node: Node) =>
        node.attributes.roles?.includes('broker')
      ).length ?? 0,
    [targetNodesData?.data]
  );
  const targetBrokersOnline = useMemo(
    () =>
      targetNodesData?.data?.filter(
        (node: Node) =>
          node.attributes.roles?.includes('broker') &&
          node.attributes.broker?.status === 'Running'
      ).length ?? targetBrokersTotal,
    [targetNodesData?.data, targetBrokersTotal]
  );
  const targetGroupsCount = targetGroupsData?.meta?.page?.total;
  const targetLoading =
    targetClusterLoading || targetNodesLoading || targetGroupsLoading;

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
              targetClusterDetails
                ? {
                    id: targetClusterDetails.id,
                    name: targetClusterDetails.attributes.name,
                  }
                : targetClusterLabel
                  ? { name: targetClusterLabel }
                  : undefined
            }
          />
        }
        upstreamKafkaDetailsCard={
          isVirtualCluster ? (
            <UpstreamKafkaDetailsCard
              cluster={targetClusterDetails}
              groupsCount={targetGroupsCount}
              brokersOnline={targetBrokersOnline}
              brokersTotal={targetBrokersTotal}
              isLoading={isLoading || targetLoading}
              targetName={targetClusterLabel}
            />
          ) : undefined
        }
        filterCard={
          isVirtualCluster ? (
            <FilterCard
              filters={filters}
              isLoading={filtersLoading}
              isError={filtersError}
            />
          ) : undefined
        }
        ingressMetricsCard={
          isVirtualCluster ? <IngressMetricsCard /> : undefined
        }
        clusterChartsCard={
          isVirtualCluster ? undefined : (
            <ClusterChartsCard
              kafkaId={kafkaId || ''}
              nodes={nodes}
              isLoading={isLoading}
              metricsAvailable={metricsAvailable}
            />
          )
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
