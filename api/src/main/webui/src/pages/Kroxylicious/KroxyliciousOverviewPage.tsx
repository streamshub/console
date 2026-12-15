import { useParams } from 'react-router';
import { Grid, GridItem, PageSection } from '@patternfly/react-core';
import { useKafkaProxy } from '@/api/hooks/useKafkaProxies';
import { useKafkaClusters } from '@/api/hooks/useKafkaClusters';
import { isVirtualCluster } from '@/utils/virtualCluster';
import { KroxyliciousOverview } from './KroxyliciousOverview';
import { ProxyDetailsCard } from './ProxyDetailsCard';
import { VirtualClustersCard } from './VirtualClustersCard';

export function KroxyliciousOverviewPage() {
  const { proxyId } = useParams<{ proxyId: string }>();
  const { data, isLoading: proxyLoading } = useKafkaProxy(proxyId);
  const proxy = data?.data;

  const { data: clustersData, isLoading: clustersLoading } = useKafkaClusters({
    fields: 'name,namespace',
    page: { size: 1000 },
  });

  const proxyClusterNames = proxy?.attributes.virtualClusters?.map((vc) => vc.name) ?? [];
  const virtualClusters = (clustersData?.data ?? []).filter(
    (c) =>
      isVirtualCluster(c) &&
      c.attributes.namespace === proxy?.attributes.namespace &&
      proxyClusterNames.includes(c.attributes.name),
  );

  return (
    <KroxyliciousOverview proxyId={proxyId}>
      <PageSection isFilled>
        <Grid hasGutter>
          <GridItem md={7}>
            <ProxyDetailsCard proxy={proxy} isLoading={proxyLoading} />
          </GridItem>
          <GridItem md={5}>
            <VirtualClustersCard
              virtualClusters={virtualClusters}
              isLoading={proxyLoading || clustersLoading}
            />
          </GridItem>
        </Grid>
      </PageSection>
    </KroxyliciousOverview>
  );
}
