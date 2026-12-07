import {
  Button,
  Content,
  Flex,
  FlexItem,
  PageSection,
  Title,
} from "@patternfly/react-core";
import { useTranslation } from "react-i18next";

export function KroxyliciousOverview() {
  const { t } = useTranslation();

  return (
    <PageSection>
      <Flex
        justifyContent={{ default: "justifyContentSpaceBetween" }}
        alignItems={{ default: "alignItemsCenter" }}
      >
        <FlexItem>
          <Title headingLevel="h1" size="2xl">
            {t("kroxyliciousProxy.header")}
          </Title>
          <Content component="p">{t("kroxyliciousProxy.description")}</Content>
        </FlexItem>
        <FlexItem>
          <Button
            ouiaId={"cluster_connection_details"}
            variant="primary"
            onClick={() => {}}
          >
            {t("kroxyliciousProxy.viewConfiguration")}
          </Button>
        </FlexItem>
      </Flex>
    </PageSection>
  );
}
