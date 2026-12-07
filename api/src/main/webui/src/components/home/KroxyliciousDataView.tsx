import { useCallback, useMemo } from "react";
import { useNavigate } from "react-router";
import { useTranslation } from "react-i18next";
import {
  Button,
  Card,
  CardBody,
  CardHeader,
  CardTitle,
  Skeleton,
  Truncate,
} from "@patternfly/react-core";
import { UseQueryResult } from "@tanstack/react-query";
import { KafkaProxy, ListResponse } from "@/api/types";
import { ResourceListParams } from "@/api/hooks/useResourceList";
import {
  ResourceListDataView,
  ResourceListDataViewColumnMapper,
  ResourceListDataViewRowMapper,
} from "../common/ResourceListDataView";

interface KroxyliciousDataViewProps {
  /** Result of the (filtered, paged) table query */
  proxyResult: UseQueryResult<ListResponse<KafkaProxy>, Error>;
  onDataViewChange: (params: ResourceListParams) => void;
  /** Unfiltered number of connected proxies. undefined while loading. */
  totalCount?: number;
  platform?: string;
}

export function KroxyliciousDataView({
  proxyResult,
  onDataViewChange,
  totalCount,
  platform,
}: KroxyliciousDataViewProps) {
  const { t } = useTranslation();
  const navigate = useNavigate();

  const colMapper: ResourceListDataViewColumnMapper = useCallback(
    () => [
      { cell: t("kroxyliciousProxy.name"), props: { width: 40 } },
      { cell: t("kroxyliciousProxy.project"), props: { width: 40 } },
      { cell: t("common.actions"), props: { modifier: "fitContent" } },
    ],
    [t],
  );

  const colProvider = useMemo(
    () => ({ dependencies: [t], callback: colMapper }),
    [colMapper, t],
  );

  const rowMapper: ResourceListDataViewRowMapper<KafkaProxy> = useCallback(
    (proxy) => ({
      id: proxy.id,
      row: [
        {
          cell: <Truncate content={proxy.attributes.name} />,
          props: { dataLabel: t("kroxyliciousProxy.name") },
        },
        {
          cell: proxy.attributes.namespace || t("common.notAvailable", "N/A"),
          props: { dataLabel: t("kroxyliciousProxy.project") },
        },
        {
          cell: (
            <Button
              variant="primary"
              onClick={() => navigate(`/kroxylicious/${proxy.id}/overview`)}
            >
              {t("kroxyliciousProxy.viewConfiguration")}
            </Button>
          ),
          props: { dataLabel: t("common.actions"), modifier: "fitContent" },
        },
      ],
    }),
    [t, navigate],
  );

  const rowProvider = useMemo(
    () => ({ dependencies: [t, navigate], callback: rowMapper }),
    [rowMapper, t, navigate],
  );

  // Hide only when the UNFILTERED total is 0. A filter with no matches
  // must still show the table so the user can clear the filter.
  if (totalCount === 0) {
    return null;
  }

  return (
    <Card>
      <CardHeader>
        <CardTitle>{t("kroxyliciousProxy.title")}</CardTitle>
        {platform && (
          <p>
            <strong>
              {t("common.platform", "Platform")}: {platform}
            </strong>
          </p>
        )}
        <p>
          {totalCount === undefined ? (
            <Skeleton width="5px" style={{ display: "inline" }} />
          ) : (
            t("kroxyliciousProxy.connectedCount", { count: totalCount })
          )}
        </p>
      </CardHeader>
      <CardBody>
        <ResourceListDataView
          resourceResult={proxyResult}
          onDataViewChange={onDataViewChange}
          ariaLabel={t("kroxyliciousProxy.tableLabel")}
          ouiaIdPrefix="kroxylicious-proxies"
          dataFilters={{
            name: {
              type: "text",
              title: t("kroxyliciousProxy.filter.name"),
              placeholder: t("kroxyliciousProxy.filter.namePlaceholder"),
            },
          }}
          columnProvider={colProvider}
          rowProvider={rowProvider}
        />
      </CardBody>
    </Card>
  );
}
