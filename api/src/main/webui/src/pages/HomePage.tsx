import { useCallback, useMemo, useState } from 'react';
import {
  Card,
  CardBody,
  CardHeader,
  CardTitle,
  PageSection,
  Skeleton,
} from '@patternfly/react-core';
import { useKafkaClusters } from '../api/hooks/useKafkaClusters';
import { useMetadata } from '../api/hooks/useMetadata';
import { useShowLearning } from '../hooks/useShowLearning';
import { usePageTitle } from '@/hooks';
import { AppLayout } from '@/components/app/AppLayout';
import { ClustersDataView } from '@/components/home/ClustersDataView';
import { ResourceListParams } from '@/api/hooks/useResourceList';
import { LearningResource } from '@/components/home/LearningResource';
import { KroxyliciousDataView } from '@/components/home/KroxyliciousDataView';
import { useKafkaProxies } from '@/api/hooks/useKafkaProxies';
import { ClusterSearchParams } from '@/api/types';
import { matchProxyForCluster } from '@/utils/proxy';
import { isVirtualCluster } from '@/utils/virtualCluster';
import { useTranslation } from 'react-i18next';
import { useSearchParams } from 'react-router';

export function HomePage() {
  const { t } = useTranslation();
  const [searchParams, setSearchParams] = useSearchParams();
  usePageTitle();

  const [dataParams, setDataParams] = useState<ResourceListParams>({});
  const [proxyParams, setProxyParams] = useState<ResourceListParams>({});

  const typeParam = searchParams.get('clusters.type');
  const filters = useMemo<ClusterSearchParams>(
    () => ({
      name: searchParams.get('clusters.name') ?? undefined,
      namespace: searchParams.get('clusters.namespace') ?? undefined,
      type:
        typeParam === 'kafka' || typeParam === 'virtual'
          ? typeParam
          : undefined,
      proxy: searchParams.get('clusters.proxy') ?? undefined,
    }),
    [searchParams, typeParam],
  );

  const { data: metadata } = useMetadata();
  const platform = metadata?.data?.attributes?.platform;
  const showLearning = useShowLearning();

  const clusterResult = useKafkaClusters({
    ...dataParams,
    filters: {
      ...dataParams.filters,
      ...(filters.name ? { name: filters.name } : {}),
      ...(filters.namespace
        ? { namespace: { operator: 'eq', value: filters.namespace } }
        : {}),
      ...(filters.type
        ? { type: { operator: 'eq', value: filters.type } }
        : {}),
    },
  });

  const proxiesResult = useKafkaProxies({ page: { size: 1000 } });
  const proxyTotal = proxiesResult.data?.meta?.page?.total;

  const proxies = useMemo(
    () => proxiesResult.data?.data ?? [],
    [proxiesResult.data],
  );

  const allClustersResult = useKafkaClusters({ page: { size: 1000 } });
  const allClusters = allClustersResult.data?.data;
  const totalClusterCount = allClustersResult.data?.meta?.page?.total;

  const virtualCount = allClusters?.filter(isVirtualCluster).length ?? 0;
  const kafkaCount =
    totalClusterCount !== undefined
      ? totalClusterCount - virtualCount
      : undefined;

  const hasVirtualClusters = useMemo(
    () => allClusters?.some(isVirtualCluster) ?? false,
    [allClusters],
  );

  const namespaces = useMemo(
    () =>
      Array.from(
        new Set(
          (allClusters ?? [])
            .map((c) => c.attributes.namespace)
            .filter(Boolean),
        ),
      ).sort() as string[],
    [allClusters],
  );

  const proxyOptions = useMemo(
    () => proxies.map((p) => ({ id: p.id, name: p.attributes.name })),
    [proxies],
  );

  const proxyTableResult = useKafkaProxies(proxyParams);

  const handleDataViewChange = useCallback(
    (params: ResourceListParams) => setDataParams(params),
    [],
  );

  const handleSearch = useCallback(
    (next: ClusterSearchParams) => {
      setDataParams((p) => ({
        ...p,
        page: { ...p.page, beforeCursor: null, afterCursor: null },
      }));

      setSearchParams(
        (params) => {
          const newParams = new URLSearchParams(params);

          newParams.delete('clusters.name');
          newParams.delete('clusters.namespace');
          newParams.delete('clusters.type');
          newParams.delete('clusters.proxy');

          if (next.name) newParams.set('clusters.name', next.name);
          if (next.namespace)
            newParams.set('clusters.namespace', next.namespace);
          if (next.type) newParams.set('clusters.type', next.type);
          if (next.proxy) newParams.set('clusters.proxy', next.proxy);

          return newParams;
        },
        { replace: true },
      );
    },
    [setSearchParams],
  );

  const handleProxyDataViewChange = useCallback(
    (params: ResourceListParams) => setProxyParams(params),
    [],
  );

  // TODO(#3226): remove this client-side proxy filter (and matchProxyForCluster)
  // once the API supports filter[kafkaProxy] and a kafkaProxy attribute.
  const filteredResult = useMemo(() => {
    const all = clusterResult.data?.data;

    if (!all || !filters.proxy) {
      return clusterResult;
    }

    const data = all.filter(
      (c) => matchProxyForCluster(c, proxies)?.id === filters.proxy,
    );

    return {
      ...clusterResult,
      data: {
        ...clusterResult.data,
        data,
        meta: {
          ...clusterResult.data?.meta,
          page: {
            ...clusterResult.data?.meta?.page,
            total: data.length,
          },
        },
      },
    } as typeof clusterResult;
  }, [clusterResult, filters.proxy, proxies]);

  return (
    <AppLayout>
      <PageSection>
        <Card>
          <CardHeader>
            <CardTitle>{t('kafka.clusterCardTitle')}</CardTitle>
            {platform && (
              <p>
                <strong>
                  {t('common.platform', 'Platform')}: {platform}
                </strong>
              </p>
            )}
            <p>
              {kafkaCount !== undefined ? (
                virtualCount > 0 ? (
                  t('kafka.clusterCounts', {
                    kafka: t('kafka.kafkaClusterCount', { count: kafkaCount }),
                    virtual: t('kafka.virtualClusterCount', {
                      count: virtualCount,
                    }),
                  })
                ) : (
                  t('kafka.kafkaClusterCount', { count: kafkaCount })
                )
              ) : (
                <Skeleton width="5px" style={{ display: 'inline' }} />
              )}
            </p>
          </CardHeader>
          <CardBody>
            <ClustersDataView
              paramPrefix="clusters"
              clusterResult={filteredResult}
              onDataViewChange={handleDataViewChange}
              filters={filters}
              onSearch={handleSearch}
              namespaces={namespaces}
              hasVirtualClusters={hasVirtualClusters}
              proxies={proxies}
              proxyOptions={proxyOptions}
            />
          </CardBody>
        </Card>
      </PageSection>

      {proxyTotal !== 0 && (
        <PageSection>
          <Card>
            <CardHeader>
              <CardTitle>{t('kroxyliciousProxy.title')}</CardTitle>
              {platform && (
                <p>
                  <strong>
                    {t('common.platform', 'Platform')}: {platform}
                  </strong>
                </p>
              )}
              <p>
                {proxyTotal === undefined ? (
                  <Skeleton width="5px" style={{ display: 'inline' }} />
                ) : (
                  t('kroxyliciousProxy.connectedCount', { count: proxyTotal })
                )}
              </p>
            </CardHeader>
            <CardBody>
              <KroxyliciousDataView
                proxyResult={proxyTableResult}
                onDataViewChange={handleProxyDataViewChange}
                paramPrefix="proxies"
              />
            </CardBody>
          </Card>
        </PageSection>
      )}
      {showLearning && (
        <PageSection>
          <LearningResource />
        </PageSection>
      )}
    </AppLayout>
  );
}
