import { KafkaCluster } from "@/api/types";
import {
  Card,
  CardBody,
  CardTitle,
  Content,
  Flex,
  Grid,
  GridItem,
  Skeleton,
  Tooltip,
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

export function UpstreamKafkaDetailsCar({
  cluster,
  groupsCount,
  brokersOnline,
  brokersTotal,
  isLoading,
}: UpstreamKafkaDetailsCardProps) {
  const { t } = useTranslation();
  const isManaged = cluster?.meta?.managed;

  return (
    <Card>
      <CardTitle>
        {t("kafka.upstreamKafkaDetails")}{" "}
        <Tooltip content={t("kafka.upstreamKafkaDetailsTooltip")}>
          <HelpIcon />
        </Tooltip>
      </CardTitle>
      <CardBody>
        <Flex
          direction={{ default: "column" }}
          alignSelf={{ default: "alignSelfCenter" }}
          flex={{ default: "flex_1" }}
          style={{ minWidth: "200px", textAlign: "center" }}
        >
          <Grid>
            <GridItem span={12} xl={4}>
              {isLoading ? (
                <Skeleton
                  shape="circle"
                  width="1.5rem"
                  style={{ display: "inline-block" }}
                />
              ) : (
                (cluster?.attributes.name ?? "N/A")
              )}
              <Content>
                <Content component="small">
                  {t("ClusterCard.clusterName")}
                </Content>
              </Content>
            </GridItem>
            <GridItem span={12} xl={4}>
              {isLoading ? (
                <Skeleton
                  shape="circle"
                  width="1.5rem"
                  style={{ display: "inline-block" }}
                />
              ) : (
                <>
                  {brokersOnline}/{brokersTotal}
                </>
              )}
              <Content>
                <Content component="small">
                  {t("ClusterCard.online_brokers")}
                </Content>
              </Content>
            </GridItem>

            {/* Consumer Groups */}
            <GridItem span={12} xl={4}>
              <Link
                to="../groups"
                className="pf-v6-u-font-size-xl"
                style={{ textDecoration: "none" }}
              >
                {isLoading ? (
                  <Skeleton
                    shape="circle"
                    width="1.5rem"
                    style={{ display: "inline-block" }}
                  />
                ) : (
                  (groupsCount ?? 0)
                )}
              </Link>
              <Content>
                <Content component="small">
                  {t("ClusterCard.consumer_groups")}
                </Content>
              </Content>
            </GridItem>

            {/* Kafka Version */}
            <GridItem span={12} xl={4}>
              <div className="pf-v6-u-font-size-xl">
                {isLoading ? (
                  <Skeleton />
                ) : (
                  <>
                    {cluster?.attributes.kafkaVersion ? (
                      <>
                        {cluster.attributes.kafkaVersion}
                        {!isManaged && (
                          <>
                            {" "}
                            <Tooltip
                              content={t("ClustersTable.version_derived")}
                            >
                              <HelpIcon />
                            </Tooltip>
                          </>
                        )}
                      </>
                    ) : (
                      t("ClustersTable.not_available")
                    )}
                  </>
                )}
              </div>
              <Content>
                <Content component="small">
                  {t("ClusterCard.kafka_version")}
                </Content>
              </Content>
            </GridItem>
          </Grid>
        </Flex>
      </CardBody>
    </Card>
  );
}
