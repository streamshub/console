import { useCallback, useMemo, useState } from "react";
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
  proxies: KafkaProxy[];
  isLoading?: boolean;
  platform?: string;
}

export function KroxyliciousDataView({
  platform,
  proxies,
  isLoading,
}: KroxyliciousDataViewProps) {
  const { t } = useTranslation();
  const navigate = useNavigate();
  const proxyCount = proxies.length;
  const [nameFilter, setNameFilter] = useState<string>("");

  const proxyResult = useMemo(() => {
    const filtered = proxies.filter((p) =>
      p.attributes.name.toLowerCase().includes(nameFilter.toLowerCase()),
    );
    return {
      data: { data: filtered, meta: { page: { total: filtered.length } } },
      isLoading,
      isError: false,
      error: null,
    } as unknown as UseQueryResult<ListResponse<KafkaProxy>, Error>;
  }, [proxies, nameFilter, isLoading]);

  const handleDataViewChange = useCallback((params: ResourceListParams) => {
    setNameFilter((params.filters?.name as string | undefined) ?? "");
  }, []);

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
              onClick={() => navigate(`/kroxylicious/${proxy.id}`)} // overview page route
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

  // No connected Kroxylicious CRs -> don't render the table at all
  if (!isLoading && proxies.length === 0) {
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
          {isLoading ? (
            <Skeleton width="5px" style={{ display: "inline" }} />
          ) : (
            t("kroxyliciousProxy.connectedCount", { count: proxyCount })
          )}
        </p>
      </CardHeader>
      <CardBody>
        <ResourceListDataView
          resourceResult={proxyResult}
          onDataViewChange={handleDataViewChange}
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
