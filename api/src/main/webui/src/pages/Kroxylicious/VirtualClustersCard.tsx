import { Link } from "react-router";
import { useTranslation } from "react-i18next";
import {
  Card,
  CardBody,
  CardTitle,
  Divider,
  EmptyState,
  EmptyStateActions,
  EmptyStateBody,
  EmptyStateFooter,
  List,
  ListItem,
  Skeleton,
} from "@patternfly/react-core";
import { ExternalLinkAltIcon } from "@patternfly/react-icons";
import { KafkaCluster } from "@/api/types";

export const VIRTUAL_CLUSTERS_DOCS_URL =
  "https://kroxylicious.io/documentation/0.21.0/html/kroxylicious-proxy/#con-configuring-virtual-clusters-proxy";

export interface VirtualClustersCardProps {
  virtualClusters: KafkaCluster[];
  isLoading?: boolean;
}

export function VirtualClustersCard({
  virtualClusters,
  isLoading = false,
}: VirtualClustersCardProps) {
  const { t } = useTranslation();

  return (
    <Card component="div" isFullHeight isCompact>
      <CardTitle subtitle={t("kroxyliciousProxy.virtualClustersDescription")}>
        <b>{t("kroxyliciousProxy.virtualClusters")}</b>
      </CardTitle>
      <CardBody>
        {isLoading ? (
          <Skeleton width="60%" />
        ) : virtualClusters.length === 0 ? (
          <EmptyState variant="xs">
            <EmptyStateBody>
              {t("kroxyliciousProxy.virtualClustersEmptyState")}
            </EmptyStateBody>
            <EmptyStateFooter>
              <EmptyStateActions>
                <a
                  href={VIRTUAL_CLUSTERS_DOCS_URL}
                  target="_blank"
                  rel="noopener noreferrer"
                  className="pf-v6-u-font-size-sm"
                >
                  {t("kroxyliciousProxy.learnMore")} <ExternalLinkAltIcon />
                </a>
              </EmptyStateActions>
            </EmptyStateFooter>
          </EmptyState>
        ) : (
          <>
            <Divider />
            <List isPlain style={{ paddingTop: "1rem" }}>
              {virtualClusters.map((cluster) => (
                <ListItem key={cluster.id}>
                  <Link
                    to={`/kafka/${cluster.id}`}
                    style={{ textDecoration: "none" }}
                  >
                    {cluster.attributes.name}
                  </Link>
                </ListItem>
              ))}
            </List>
          </>
        )}
      </CardBody>
    </Card>
  );
}
