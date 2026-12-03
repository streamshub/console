import { useCallback, useMemo } from "react";
import { Link, useNavigate } from "react-router";
import { useTranslation } from "react-i18next";
import {
  Button,
  Card,
  CardBody,
  CardHeader,
  CardTitle,
  Label,
  Skeleton,
  Tooltip,
  Truncate,
} from "@patternfly/react-core";
import { ThProps } from "@patternfly/react-table";
import { ClusterSearchParams, KafkaCluster, ListResponse } from "@/api/types";
import { ResourceListParams } from "@/api/hooks/useResourceList";
import {
  ResourceListDataView,
  ResourceListDataViewColumnMapper,
  ResourceListDataViewRowMapper,
} from "../common/ResourceListDataView";
import { UseQueryResult } from "@tanstack/react-query";
import {
  KafkaAuthShowLoginModalType,
  useKafkaAuthContext,
} from "@/components/auth/KafkaAuthProvider";
import { apiClient, ApiError } from "@/api/client";
import { HelpIcon } from "@patternfly/react-icons";
import { useKafkaProxies, useProxyLinks } from "@/api/hooks/useKafkaProxies";
import { CLUSTER_TYPE_COLOR, isVirtualCluster } from "@/utils/virtualCluster";
import { ClustersAdvancedSearch } from "./ClustersAdvanceSearch";

const columnNames = ["name", "namespace", "version", "status"];

interface ClustersDataViewProps {
  clusterResult: UseQueryResult<ListResponse<KafkaCluster>, Error>;
  onDataViewChange: (params: ResourceListParams) => void;
  platform?: string;
  filters: ClusterSearchParams;
  onSearch: (filters: ClusterSearchParams) => void;
}

async function handleViewCluster(
  cluster: KafkaCluster,
  showLoginModal: KafkaAuthShowLoginModalType,
  navigate: ReturnType<typeof useNavigate>,
) {
  const requiresAuth =
    cluster.meta?.authentication?.method === "basic" ||
    cluster.meta?.authentication?.method === "oauth";

  if (requiresAuth) {
    try {
      await apiClient.get(`/api/kafkas/${cluster.id}`);
      navigate(`/kafka/${cluster.id}`);
    } catch (error) {
      if (error instanceof ApiError && error.status === 401) {
        showLoginModal(
          cluster.id,
          cluster.attributes.name,
          cluster.meta?.authentication?.method,
          `/kafka/${cluster.id}`,
        );
      } else {
        navigate(`/kafka/${cluster.id}`);
      }
    }
  } else {
    navigate(`/kafka/${cluster.id}`);
  }
}

export function ClustersDataView({
  clusterResult,
  onDataViewChange,
  platform,
  filters,
  onSearch,
}: ClustersDataViewProps) {
  const { t } = useTranslation();
  const navigate = useNavigate();
  const { showLoginModal } = useKafkaAuthContext();

  const clusters = clusterResult.data?.data;

  const totalCount = clusterResult.data?.meta?.page?.total;
  const virtualCount = clusters?.filter(isVirtualCluster).length ?? 0;
  const kafkaCount =
    totalCount !== undefined ? totalCount - virtualCount : undefined;
  const { data: proxies } = useKafkaProxies();

  const proxyOptions = useMemo(
    () => proxies.map((p) => ({ id: p.id, name: p.attributes.name })),
    [proxies],
  );

  const projects = useMemo(
    () =>
      Array.from(
        new Set(
          (clusters ?? []).map((c) => c.attributes.namespace).filter(Boolean),
        ),
      ).sort() as string[],
    [clusters],
  );

  const proxyLinks = useProxyLinks(clusters);

  // The Kroxylicious deployment column only exists when a virtual cluster is connected
  const showKroxyColumn = useMemo(
    () => clusters?.some(isVirtualCluster) ?? false,
    [clusters],
  );

  const handleSort = useCallback(
    (
      onSort:
        | ((
            event: React.MouseEvent,
            sortBy: string,
            direction: "asc" | "desc",
          ) => void)
        | undefined,
      event: React.MouseEvent,
      columnIndex: number,
      direction: "asc" | "desc",
    ) => {
      onSort?.(event, columnNames[columnIndex], direction);
    },
    [],
  );

  const colMapper: ResourceListDataViewColumnMapper = useCallback(
    (sortBy, direction, onSort) => [
      {
        cell: t("kafka.name"),
        props: {
          width: 25,
          sort: {
            sortBy: {
              index: sortBy ? columnNames.indexOf(sortBy) : undefined,
              direction,
            },
            columnIndex: 0,
            onSort: (event, columnIndex, dir) =>
              handleSort(onSort, event, columnIndex, dir),
          } as ThProps["sort"],
        },
      },
      { cell: t("kafka.version"), props: { width: 10 } },
      { cell: t("kafka.clusterType") },
      ...(showKroxyColumn
        ? [
            {
              cell: (
                <>
                  {t("kafka.kroxyliciousProxy")}{" "}
                  <Tooltip content={t("kafka.kroxyliciousProxyTooltip")}>
                    <HelpIcon />
                  </Tooltip>
                </>
              ),
              props: { width: 15 as const },
            },
          ]
        : []),
      { cell: t("kafka.namespace") },
      { cell: t("kafka.status") },
      { cell: t("kafka.authentication") },
      { cell: t("common.actions"), props: { modifier: "fitContent" } },
    ],
    [t, handleSort, showKroxyColumn],
  );

  const colProvider = useMemo(
    () => ({
      dependencies: [t, handleSort, showKroxyColumn],
      callback: colMapper,
    }),
    [colMapper, t, handleSort, showKroxyColumn],
  );

  const rowMapper: ResourceListDataViewRowMapper<KafkaCluster> = useCallback(
    (cluster) => {
      const virtual = isVirtualCluster(cluster);
      const proxy = proxies.find((p) => p.id === proxyLinks[cluster.id]);

      return {
        id: cluster.id,
        row: [
          {
            cell: (
              <Button
                variant="link"
                isInline
                onClick={() =>
                  handleViewCluster(cluster, showLoginModal, navigate)
                }
              >
                <Truncate content={cluster.attributes.name} />
              </Button>
            ),
            props: { dataLabel: t("kafka.name") },
          },
          {
            cell: cluster.attributes.kafkaVersion ? (
              <>
                {cluster.attributes.kafkaVersion}
                {!cluster.meta?.managed && (
                  <>
                    {" "}
                    <Tooltip content={t("ClustersTable.version_derived")}>
                      <HelpIcon />
                    </Tooltip>
                  </>
                )}
              </>
            ) : (
              t("common.notAvailable", "N/A")
            ),
            props: { dataLabel: t("kafka.version") },
          },
          {
            cell: virtual ? (
              <Label color={CLUSTER_TYPE_COLOR.virtual} isCompact>
                {t("kafka.virtualCluster")}
              </Label>
            ) : (
              <Label color={CLUSTER_TYPE_COLOR.kafka} isCompact>
                {t("kafka.kafkaCluster")}
              </Label>
            ),
            props: { dataLabel: t("kafka.clusterType") },
          },
          ...(showKroxyColumn
            ? [
                {
                  cell: proxy ? (
                    // placeholder route until the proxy overview page exists
                    <Link to={`/kroxylicious/${proxy.id}`}>
                      {proxy.attributes.name}
                    </Link>
                  ) : (
                    "-"
                  ),
                  props: { dataLabel: t("kafka.kroxyliciousProxy") },
                },
              ]
            : []),
          {
            cell:
              cluster.attributes.namespace || t("common.notAvailable", "N/A"),
            props: { dataLabel: t("kafka.namespace") },
          },
          {
            cell: cluster.attributes.status || t("common.notAvailable", "N/A"),
            props: { dataLabel: t("kafka.status") },
          },
          {
            cell: {
              basic: t("ClustersTable.authentication_basic"),
              oauth: t("ClustersTable.authentication_oauth"),
              anonymous: t("ClustersTable.authentication_anonymous"),
            }[cluster.meta?.authentication?.method ?? "anonymous"],
            props: { dataLabel: t("kafka.authentication") },
          },
          {
            cell: (
              <Button
                variant="primary"
                onClick={() =>
                  handleViewCluster(cluster, showLoginModal, navigate)
                }
              >
                {t("common.view")}
              </Button>
            ),
            props: { dataLabel: t("common.actions"), modifier: "fitContent" },
          },
        ],
      };
    },
    [t, showLoginModal, navigate, proxies, proxyLinks, showKroxyColumn],
  );

  const rowProvider = useMemo(
    () => ({
      dependencies: [navigate, t, proxies, proxyLinks, showKroxyColumn],
      callback: rowMapper,
    }),
    [rowMapper, navigate, t, proxies, proxyLinks, showKroxyColumn],
  );

  return (
    <Card>
      <CardHeader>
        <CardTitle>{t("kafka.clusterCardTitle")}</CardTitle>
        {platform && (
          <p>
            <strong>
              {t("common.platform", "Platform")}: {platform}
            </strong>
          </p>
        )}
        <p>
          {kafkaCount !== undefined ? (
            <>
              {t("kafka.kafkaClusterCount", { count: kafkaCount })}
              {virtualCount > 0 && (
                <>
                  {", "}
                  {t("kafka.virtualClusterCount", { count: virtualCount })}
                </>
              )}
            </>
          ) : (
            <Skeleton width="5px" style={{ display: "inline" }} />
          )}
        </p>
      </CardHeader>
      <CardBody>
        <ClustersAdvancedSearch
          filters={filters}
          onSearch={onSearch}
          projects={projects}
          hasVirtualClusters={showKroxyColumn}
          proxies={proxyOptions}
        />
        <ResourceListDataView
          resourceResult={clusterResult}
          onDataViewChange={onDataViewChange}
          ariaLabel={t("kafka.clusterList")}
          ouiaIdPrefix="kafka-clusters"
          columnProvider={colProvider}
          rowProvider={rowProvider}
        />
      </CardBody>
    </Card>
  );
}
