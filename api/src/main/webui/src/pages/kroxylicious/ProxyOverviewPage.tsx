/**
 * Proxy Overview Page - Kroxylicious deployment dashboard
 *
 * Shows a Kroxylicious KafkaProxy deployment: its details, deployment
 * metrics, and the virtual clusters it serves. "View configuration" opens a
 * read-only side panel with the KafkaProxy manifest as YAML.
 *
 * Split in two:
 * - ProxyOverviewPage      -> router params, data fetching
 * - ProxyOverviewPageView  -> pure UI, takes everything as props (used by Storybook)
 */
import { useMemo, useState } from 'react';
import { useParams } from 'react-router';
import { useTranslation } from 'react-i18next';
import {
  Button,
  Content,
  Drawer,
  DrawerContent,
  DrawerContentBody,
  EmptyState,
  EmptyStateBody,
  Flex,
  FlexItem,
  Grid,
  GridItem,
  PageSection,
  Spinner,
  Title,
} from '@patternfly/react-core';
import { useKafkaProxy } from '@/api/hooks/useKafkaProxies';
import { useKafkaClusters } from '@/api/hooks/useKafkaClusters';
import { KafkaCluster, KafkaProxy } from '@/api/types';
import { isVirtualCluster } from '@/utils/virtualCluster';
import { YamlSidePanel } from '@/components/common/YamlSidePanel';
import { ProxyDeploymentDetailsCard } from '@/components/kafka/proxy/ProxyDeploymentDetailsCard';
import { ProxyDeploymentMetricsCard } from '@/components/kafka/proxy/ProxyDeploymentMetricsCard';
import { ProxyNetworkMetricsCard } from '@/components/kafka/proxy/ProxyNetworkMetricsCard';
import { ProxyVirtualClustersCard } from '@/components/kafka/proxy/ProxyVirtualClustersCard';

/* -------------------------------------------------------------------------- */
/* Container: router + data fetching                                           */
/* -------------------------------------------------------------------------- */
export function ProxyOverviewPage() {
  const { proxyId } = useParams<{ proxyId: string }>();
  const { data, isLoading, error } = useKafkaProxy(proxyId);
  const proxy = data?.data;

  // Virtual clusters the console knows about, so the card can link to them.
  const { data: clustersData } = useKafkaClusters({
    fields: 'name,namespace',
    page: { size: 1000 },
  });
  const clusters = useMemo(
    () => (clustersData?.data ?? []).filter(isVirtualCluster),
    [clustersData?.data],
  );

  return (
    <ProxyOverviewPageView
      proxy={proxy}
      clusters={clusters}
      isLoading={isLoading}
      isError={!!error}
    />
  );
}

/* -------------------------------------------------------------------------- */
/* View: pure UI                                                               */
/* -------------------------------------------------------------------------- */
export interface ProxyOverviewPageViewProps {
  proxy: KafkaProxy | undefined;
  /** The console's virtual clusters, used to link a virtual cluster by name. */
  clusters?: KafkaCluster[];
  isLoading?: boolean;
  isError?: boolean;
}

export function ProxyOverviewPageView({
  proxy,
  clusters = [],
  isLoading = false,
  isError = false,
}: ProxyOverviewPageViewProps) {
  const { t } = useTranslation();
  const [showConfiguration, setShowConfiguration] = useState(false);

  // Virtual clusters the proxy serves, matched to the console's clusters so
  // each can link to its overview.
  const virtualClusters = useMemo(
    () =>
      clusters.filter((cluster) =>
        proxy?.attributes.virtualClusters?.some(
          (vc) => vc.name === cluster.attributes.name,
        ),
      ),
    [clusters, proxy],
  );

  let content: React.ReactNode;
  if (isLoading) {
    content = (
      <EmptyState>
        <Spinner size='xl' />
        <Title headingLevel='h2' size='lg'>
          {t('common.loading')}
        </Title>
      </EmptyState>
    );
  } else if (isError || !proxy) {
    content = (
      <EmptyState
        status='danger'
        titleText={t('kroxyliciousProxy.notFound')}
        headingLevel='h4'
      >
        <EmptyStateBody>
          {t('kroxyliciousProxy.notFoundDescription')}
        </EmptyStateBody>
      </EmptyState>
    );
  } else {
    content = (
      <Drawer isExpanded={showConfiguration}>
        <DrawerContent
          panelContent={
            <YamlSidePanel
              name={t('kroxyliciousProxy.configurationTitle')}
              manifest={proxy.attributes.manifest}
              onClose={() => setShowConfiguration(false)}
              idPrefix={`proxy-yaml-${proxy.id}`}
            />
          }
        >
          <DrawerContentBody>
            <Grid hasGutter>
              <GridItem md={6}>
                <ProxyDeploymentDetailsCard
                  proxy={proxy}
                  isLoading={isLoading}
                />
              </GridItem>
              <GridItem md={6}>
                <ProxyVirtualClustersCard
                  virtualClusters={virtualClusters}
                  isLoading={isLoading}
                />
              </GridItem>
              <GridItem md={7}>
                <ProxyDeploymentMetricsCard />
              </GridItem>
              <GridItem md={5}>
                <ProxyNetworkMetricsCard />
              </GridItem>
            </Grid>
          </DrawerContentBody>
        </DrawerContent>
      </Drawer>
    );
  }

  return (
    <>
      <PageSection>
        <Flex
          justifyContent={{ default: 'justifyContentSpaceBetween' }}
          alignItems={{ default: 'alignItemsCenter' }}
        >
          <FlexItem>
            <Title headingLevel='h1' size='2xl'>
              {t('kroxyliciousProxy.header')}
            </Title>
            <Content component='p'>
              {t('kroxyliciousProxy.description')}
            </Content>
          </FlexItem>
          {!showConfiguration && (
            <FlexItem>
              <Button
                ouiaId='proxy_view_configuration'
                variant='primary'
                isDisabled={!proxy}
                onClick={() => setShowConfiguration(true)}
              >
                {t('kroxyliciousProxy.viewConfiguration')}
              </Button>
            </FlexItem>
          )}
        </Flex>
      </PageSection>
      <PageSection isFilled>{content}</PageSection>
    </>
  );
}
