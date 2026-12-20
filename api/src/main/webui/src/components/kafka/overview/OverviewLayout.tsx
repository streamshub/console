/**
 * Overview Layout Component
 *
 * Provides the 2-column grid layout for the Kafka cluster overview page.
 *
 * Kafka cluster:
 *   Left column (7/12): ClusterCard, ClusterChartsCard
 *   Right column (5/12): RecentTopicsCard, TopicsPartitionsCard, TopicChartsCard
 *
 * Virtual cluster:
 *   Top row (full width): ClusterCard (Virtual cluster details) and
 *                         UpstreamKafkaDetailsCard side by side
 *   Left column (7/12): FilterCard, IngressMetricsCard
 *   Right column (5/12): RecentTopicsCard, TopicsPartitionsCard, TopicChartsCard
 *   (ClusterChartsCard is not shown: metrics are not available for virtual
 *   clusters)
 */

import { ReactNode } from "react";
import {
  Grid,
  GridItem,
  Flex,
  FlexItem,
  PageSection,
} from "@patternfly/react-core";

export interface OverviewLayoutProps {
  clusterCard: ReactNode;
  /** Only rendered for Kafka clusters: metrics are not available for virtual clusters. */
  clusterChartsCard?: ReactNode;
  recentTopicsCard: ReactNode;
  topicsPartitionsCard: ReactNode;
  topicChartsCard: ReactNode;
  /** Only rendered for virtual clusters. */
  upstreamKafkaDetailsCard?: ReactNode;
  /** Only rendered for virtual clusters. */
  filterCard?: ReactNode;
  /** Only rendered for virtual clusters. */
  ingressMetricsCard?: ReactNode;
}

export function OverviewLayout({
  clusterCard,
  clusterChartsCard,
  recentTopicsCard,
  topicsPartitionsCard,
  topicChartsCard,
  upstreamKafkaDetailsCard,
  filterCard,
  ingressMetricsCard,
}: OverviewLayoutProps) {
  const isVirtualCluster = !!upstreamKafkaDetailsCard;

  return (
    <PageSection isFilled>
      {isVirtualCluster ? (
        <>
          {/* Virtual cluster details and upstream Kafka details, side by side
              across the full width */}
          <Grid hasGutter>
            <GridItem md={6}>{clusterCard}</GridItem>
            <GridItem md={6}>{upstreamKafkaDetailsCard}</GridItem>
          </Grid>

          <Grid hasGutter className="pf-v6-u-mt-lg">
            {/* Left Column - 7/12 width */}
            <GridItem md={7}>
              <Flex direction={{ default: "column" }}>
                {filterCard && <FlexItem>{filterCard}</FlexItem>}
                {ingressMetricsCard && (
                  <FlexItem>{ingressMetricsCard}</FlexItem>
                )}
              </Flex>
            </GridItem>

            {/* Right Column - 5/12 width */}
            <GridItem md={5}>
              <Flex direction={{ default: "column" }}>
                <FlexItem>{recentTopicsCard}</FlexItem>
                <FlexItem>{topicsPartitionsCard}</FlexItem>
                <FlexItem>{topicChartsCard}</FlexItem>
              </Flex>
            </GridItem>
          </Grid>
        </>
      ) : (
        <Grid hasGutter>
          {/* Left Column - 7/12 width */}
          <GridItem md={7}>
            <Flex direction={{ default: "column" }}>
              <FlexItem>{clusterCard}</FlexItem>
              {clusterChartsCard && (
                <FlexItem>{clusterChartsCard}</FlexItem>
              )}
            </Flex>
          </GridItem>

          {/* Right Column - 5/12 width */}
          <GridItem md={5}>
            <Flex direction={{ default: "column" }}>
              <FlexItem>{recentTopicsCard}</FlexItem>
              <FlexItem>{topicsPartitionsCard}</FlexItem>
              <FlexItem>{topicChartsCard}</FlexItem>
            </Flex>
          </GridItem>
        </Grid>
      )}
    </PageSection>
  );
}
