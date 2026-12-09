/**
 * Filter Card Component
 *
 */

import { useState } from "react";
import { Link } from "react-router";
import { useTranslation } from "react-i18next";
import {
  Card,
  CardBody,
  CardExpandableContent,
  CardHeader,
  CardTitle,
  Divider,
  EmptyState,
  EmptyStateBody,
  EmptyStateFooter,
  EmptyStateActions,
  Title,
  Content,
  Tooltip,
  Truncate,
  Label,
} from "@patternfly/react-core";
import { HelpIcon, ExternalLinkAltIcon } from "@patternfly/react-icons";
import { useShowLearning } from "@/hooks/useShowLearning";
import { ProxyFilter } from "@/api/types";
import { Table, Tbody, Td, Tr } from "@patternfly/react-table";

export interface FilterCardProps {
  filters: ProxyFilter[];
  isLoading?: boolean;
}

export const FILTER_TYPE_KEYS: Record<string, string> = {
  RecordValidation: "recordValidation",
  OauthBearerValidation: "oauthBearerValidation",
  RecordEncryption: "recordEncryption",
};

export function FilterCard({ filters, isLoading = false }: FilterCardProps) {
  const { t } = useTranslation();
  const [isExpanded, setIsExpanded] = useState(true);
  const showLearning = useShowLearning();

  return (
    <Card component="div" isFullHeight isExpanded={isExpanded} isCompact>
      <CardHeader onExpand={() => setIsExpanded(!isExpanded)}>
        <Content>
          <CardTitle>
            <b>
              {t("filterCard.activeFilters")}{" "}
              <Tooltip content={t("filterCard.activeFiltersTooltip")}>
                <HelpIcon />
              </Tooltip>
            </b>
          </CardTitle>
          <Content component="small">
            {t("filterCard.activeFiltersdescription")}
          </Content>
        </Content>
      </CardHeader>
      <CardExpandableContent>
        <CardBody>
          {isLoading ? (
            <EmptyState>
              <Title headingLevel="h4" size="lg">
                {t("common.loading")}
              </Title>
            </EmptyState>
          ) : filters.length === 0 ? (
            <EmptyState variant="xs">
              <EmptyStateBody>{t("filterCard.noFilters")}</EmptyStateBody>
              {showLearning && (
                <EmptyStateFooter>
                  <EmptyStateActions>
                    <a
                      href={t("filterCard.learnMoreLink")}
                      target="_blank"
                      rel="noopener noreferrer"
                      style={{ fontSize: "var(--pf-v6-global--FontSize--sm)" }}
                    >
                      {t("filterCard.learnMore")} <ExternalLinkAltIcon />
                    </a>
                  </EmptyStateActions>
                </EmptyStateFooter>
              )}
            </EmptyState>
          ) : (
            <>
              <Divider />
              <Table aria-label="Active filters" variant="compact">
                <Tbody>
                  {filters.map((filter, index) => (
                    <Tr key={`${index}-${filter.name}`}>
                      <Td>
                        <Link
                          to="../filters"
                          style={{ textDecoration: "none" }}
                        >
                          <Truncate content={filter.name} />
                        </Link>
                      </Td>
                      <Td>
                        <Label isCompact color="blue">
                          {FILTER_TYPE_KEYS[filter.type]
                            ? t(`filters.type.${FILTER_TYPE_KEYS[filter.type]}`)
                            : filter.type}
                        </Label>
                      </Td>
                    </Tr>
                  ))}
                </Tbody>
              </Table>
            </>
          )}
        </CardBody>
      </CardExpandableContent>
    </Card>
  );
}
