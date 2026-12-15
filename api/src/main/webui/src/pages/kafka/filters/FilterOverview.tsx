import { useState } from "react";
import {
  Content,
  Drawer,
  DrawerContent,
  DrawerContentBody,
  Flex,
  FlexItem,
  PageSection,
  Tab,
  Tabs,
  TabTitleText,
  Title,
} from "@patternfly/react-core";
import { useTranslation } from "react-i18next";
import { ProxyFilter } from "@/api/types";
import { FILTER_TYPE_KEYS } from "@/utils/proxy";
import { FilterDefinitionPanel } from "@/components/kafka/filters/FilterDefinitionPanel";
import { FilterChainTable } from "@/components/kafka/filters/FilterChainTable";

type ChainKey = "inbound" | "outbound";

export function FilterOverview({ filters }: { filters: ProxyFilter[] }) {
  const { t } = useTranslation();
  const [activeTab, setActiveTab] = useState<ChainKey>("inbound");
  const [selected, setSelected] = useState<ProxyFilter>();

  const typeLabel = (type: string) =>
    FILTER_TYPE_KEYS[type] ? t(`filters.type.${FILTER_TYPE_KEYS[type]}`) : type;

  const panel = (
    <FilterDefinitionPanel
      filter={selected}
      typeLabel={selected ? typeLabel(selected.type) : ""}
      onClose={() => setSelected(undefined)}
    />
  );

  return (
    <Drawer isExpanded={!!selected}>
      <DrawerContent panelContent={panel}>
        <DrawerContentBody>
          <PageSection>
            <Flex
              justifyContent={{ default: "justifyContentSpaceBetween" }}
              alignItems={{ default: "alignItemsCenter" }}
            >
              <FlexItem>
                <Title headingLevel="h1" size="2xl">
                  {t("filters.name")}
                </Title>
                <Content component="p">{t("filters.description")}</Content>
              </FlexItem>
            </Flex>
          </PageSection>

          <PageSection type="tabs">
            <Tabs
              activeKey={activeTab}
              onSelect={(_e, key) => setActiveTab(key as ChainKey)}
              aria-label={t("filters.name")}
              ouiaId="filter-chain-tabs"
              mountOnEnter
              unmountOnExit
            >
              <Tab
                eventKey="inbound"
                title={
                  <TabTitleText>{t("filters.inboundFilterChain")}</TabTitleText>
                }
              >
                <PageSection>
                  <FilterChainTable
                    direction="inbound"
                    filters={filters}
                    selectedName={selected?.name}
                    onSelectFilter={setSelected}
                  />
                </PageSection>
              </Tab>
              <Tab
                eventKey="outbound"
                title={
                  <TabTitleText>
                    {t("filters.outboundFilterChain")}
                  </TabTitleText>
                }
              >
                <PageSection>
                  <FilterChainTable
                    direction="outbound"
                    filters={filters}
                    selectedName={selected?.name}
                    onSelectFilter={setSelected}
                  />
                </PageSection>
              </Tab>
            </Tabs>
          </PageSection>
        </DrawerContentBody>
      </DrawerContent>
    </Drawer>
  );
}
