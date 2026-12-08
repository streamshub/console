import { KafkaCluster } from "@/api/types";
import {
  Card,
  CardBody,
  CardTitle,
  Divider,
  Grid,
  GridItem,
  Skeleton,
  Title,
  Tooltip,
  Truncate,
} from "@patternfly/react-core";
import { HelpIcon } from "@patternfly/react-icons";
import { useTranslation } from "react-i18next";
import { Link } from "react-router";

export interface UpstreamKafkaDetailsCardProps {
  cluster: KafkaCluster | undefined;
  groupsCount: number | undefined;
  brokersOnline: number;
  brokersTotal: number;
  isLoading: boolean;
}

export function UpstreamKafkaDetailsCard({
  cluster,
  groupsCount,
  brokersOnline,
  brokersTotal,
  isLoading,
}: UpstreamKafkaDetailsCardProps) {
  const { t } = useTranslation();
  const isManaged = cluster?.meta?.managed;

  const COLS = { span: 12, md: 6, xl: 3 } as const;

  const headers = [
    t("ClusterCard.clusterName"),
    t("ClusterCard.online_brokers"),
    t("ClusterCard.consumer_groups"),
    t("ClusterCard.kafka_version"),
  ];

  const values = [
    isLoading ? (
      <Skeleton width="60%" />
    ) : (
      <Truncate content={cluster?.attributes.name ?? "N/A"} />
    ),
    isLoading ? (
      <Skeleton width="40%" />
    ) : (
      <>
        {brokersOnline}/{brokersTotal}
      </>
    ),
    isLoading ? (
      <Skeleton width="40%" />
    ) : (
      <Link to="../groups">{groupsCount ?? 0}</Link>
    ),
    isLoading ? (
      <Skeleton width="50%" />
    ) : cluster?.attributes.kafkaVersion ? (
      <>
        {cluster.attributes.kafkaVersion}
        {!isManaged && (
          <>
            {" "}
            <Tooltip content={t("ClustersTable.version_derived")}>
              <HelpIcon />
            </Tooltip>
          </>
        )}
      </>
    ) : (
      t("ClustersTable.not_available")
    ),
  ];

  return (
    <Card>
      <CardTitle>
        {t("kafka.upstreamKafkaDetails")}{" "}
        <Tooltip content={t("kafka.upstreamKafkaDetailsTooltip")}>
          <HelpIcon />
        </Tooltip>
      </CardTitle>
      <CardBody>
        <CardBody>
          {/* Row 1: headers */}
          <Grid hasGutter>
            {headers.map((h) => (
              <GridItem key={h} {...COLS}>
                <Title headingLevel="h3" size="md">
                  {h}
                </Title>
              </GridItem>
            ))}
          </Grid>

          {/* Row 2: one divider across the card */}
          <Divider className="pf-v6-u-my-md" />

          {/* Row 3: values */}
          <Grid hasGutter>
            {values.map((v, i) => (
              <GridItem key={headers[i]} {...COLS}>
                {v}
              </GridItem>
            ))}
          </Grid>
        </CardBody>
      </CardBody>
    </Card>
  );
}
