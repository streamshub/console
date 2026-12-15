import { useTranslation } from "react-i18next";
import {
  Card,
  CardBody,
  ClipboardCopy,
  EmptyState,
  EmptyStateBody,
  Flex,
  FlexItem,
  Icon,
  Stack,
  StackItem,
} from "@patternfly/react-core";
import { LockIcon, LockOpenIcon } from "@patternfly/react-icons";
import { VirtualClusterGateway } from "@/api/types";

function TlsIndicator({ tls }: { tls?: boolean | null }) {
  const { t } = useTranslation();

  if (tls == null) return null;

  return (
    <Flex
      alignItems={{ default: "alignItemsCenter" }}
      spaceItems={{ default: "spaceItemsXs" }}
      flexWrap={{ default: "nowrap" }}
    >
      <FlexItem>
        <Icon status={tls ? "success" : "danger"}>
          {tls ? <LockIcon /> : <LockOpenIcon />}
        </Icon>
      </FlexItem>
      <FlexItem>
        {tls
          ? t("ClusterConnectionDetails.tlsEnabled")
          : t("ClusterConnectionDetails.tlsDisabled")}
      </FlexItem>
    </Flex>
  );
}

export function VirtualClusterGateways({
  gateways,
}: {
  gateways: VirtualClusterGateway[];
}) {
  const { t } = useTranslation();

  if (gateways.length === 0) {
    return (
      <EmptyState
        variant="xs"
        titleText={t("ClusterConnectionDetails.noGateways")}
        headingLevel="h3"
      >
        <EmptyStateBody>
          {t("ClusterConnectionDetails.noGatewaysDescription")}
        </EmptyStateBody>
      </EmptyState>
    );
  }

  return (
    <Stack hasGutter>
      {gateways.map((gw) => (
        <StackItem key={gw.name}>
          <Card isCompact ouiaId={`gateway-${gw.name}`} variant="secondary">
            <CardBody>
              {/* Gateway: label directly above the name */}
              <div>
                <div className="pf-v6-u-font-size-sm pf-v6-u-color-200">
                  {t("ClusterConnectionDetails.gateway")}
                </div>
                <strong>{gw.name}</strong>
              </div>

              {/* Endpoint label with TLS indication */}
              <Flex
                className="pf-v6-u-mt-md"
                alignItems={{ default: "alignItemsCenter" }}
                spaceItems={{ default: "spaceItemsMd" }}
              >
                <FlexItem>
                  <div>
                    <span>{t("ClusterConnectionDetails.endpoint")}</span>
                    <div>
                      <TlsIndicator tls={gw.tls} />
                    </div>
                  </div>
                </FlexItem>
              </Flex>

              {/* Endpoint URL */}
              <div className="pf-v6-u-mt-xs">
                <ClipboardCopy
                  isReadOnly
                  aria-label={`${gw.name} ${t("ClusterConnectionDetails.endpoint")}`}
                >
                  {gw.bootstrapServers ?? ""}
                </ClipboardCopy>
              </div>
            </CardBody>
          </Card>
        </StackItem>
      ))}
    </Stack>
  );
}
