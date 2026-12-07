import { useCallback, useMemo, useState } from "react";
import { PageSection } from "@patternfly/react-core";
import { useKafkaClusters } from "../api/hooks/useKafkaClusters";
import { useMetadata } from "../api/hooks/useMetadata";
import { useShowLearning } from "../hooks/useShowLearning";
import { usePageTitle } from "@/hooks";
import { AppLayout } from "@/components/app/AppLayout";
import { ClustersDataView } from "@/components/home/ClustersDataView";
import { ResourceListParams } from "@/api/hooks/useResourceList";
import { LearningResource } from "@/components/home/LearningResource";
import { KroxyliciousDataView } from "@/components/home/KroxyliciousDataView";
import { useKafkaProxies } from "@/api/hooks/useKafkaProxies";
import { ClusterSearchParams } from "@/api/types";
import { isVirtualCluster } from "@/utils/virtualCluster";
import { matchProxyForCluster } from "@/utils/proxy";

export function HomePage() {
  usePageTitle();
  const [dataParams, setDataParams] = useState<ResourceListParams>({});
  const [filters, setFilters] = useState<ClusterSearchParams>({});

  const handleDataViewChange = useCallback(
    (params: ResourceListParams) => setDataParams(params),
    [],
  );

  const handleSearch = useCallback((next: ClusterSearchParams) => {
    setFilters(next);
    // Back to the first page, otherwise a filter can leave you on an empty page.
    // Adjust to however ResourceListParams represents the page.
    setDataParams((p) => ({ ...p, page: { ...p.page, number: 1 } }));
  }, []);

  // Only `name` is supported by GET /api/kafkas
  const clusterResult = useKafkaClusters({
    ...dataParams,
    filters: {
      ...dataParams.filters,
      ...(filters.name ? { name: filters.name } : {}),
    },
  });

  const { data: metadata } = useMetadata();
  const platform = metadata?.data?.attributes?.platform;
  const showLearning = useShowLearning();

  const proxiesResult = useKafkaProxies({ page: { size: 1000 } });
  const proxies = useMemo(
    () => proxiesResult.data?.data ?? [],
    [proxiesResult.data],
  );

  const [proxyParams, setProxyParams] = useState<ResourceListParams>({});
  const proxyTableResult = useKafkaProxies(proxyParams);
  const handleProxyDataViewChange = useCallback(
    (params: ResourceListParams) => setProxyParams(params),
    [],
  );

  // project, type and proxy have no server-side support yet, so filter here
  const filteredResult = useMemo(() => {
    const all = clusterResult.data?.data;
    if (!all || (!filters.project && !filters.type && !filters.proxy)) {
      return clusterResult;
    }

    const data = all.filter((c) => {
      if (filters.project && c.attributes.namespace !== filters.project)
        return false;
      if (filters.type === "virtual" && !isVirtualCluster(c)) return false;
      if (filters.type === "kafka" && isVirtualCluster(c)) return false;
      if (
        filters.proxy &&
        matchProxyForCluster(c, proxies)?.id !== filters.proxy
      )
        return false;
      return true;
    });

    return {
      ...clusterResult,
      data: {
        ...clusterResult.data,
        data,
        meta: {
          ...clusterResult.data?.meta,
          page: { ...clusterResult.data?.meta?.page, total: data.length },
        },
      },
    } as typeof clusterResult;
  }, [clusterResult, filters, proxies]);

  return (
    <AppLayout>
      <PageSection>
        <ClustersDataView
          clusterResult={filteredResult}
          onDataViewChange={handleDataViewChange}
          platform={platform}
          filters={filters}
          onSearch={handleSearch}
          proxies={proxies}
        />
      </PageSection>
      <PageSection>
        <KroxyliciousDataView
          proxyResult={proxyTableResult}
          onDataViewChange={handleProxyDataViewChange}
          totalCount={proxiesResult.data?.meta?.page?.total}
          platform={platform}
        />
      </PageSection>
      {showLearning && (
        <PageSection>
          <LearningResource />
        </PageSection>
      )}
    </AppLayout>
  );
}
