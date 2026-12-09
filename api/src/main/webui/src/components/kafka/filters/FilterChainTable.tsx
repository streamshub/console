import { useTranslation } from "react-i18next";
import {
  EmptyState,
  EmptyStateActions,
  EmptyStateBody,
  EmptyStateFooter,
  Label,
} from "@patternfly/react-core";
import { Table, Tbody, Td, Th, Thead, Tr } from "@patternfly/react-table";
import {
  ArrowDownIcon,
  ExternalLinkAltIcon,
  SearchIcon,
} from "@patternfly/react-icons";
import { ProxyFilter } from "@/api/types";

interface FilterChainTableProps {
  filters: ProxyFilter[];
  direction: "inbound" | "outbound";
  selectedName?: string;
  onSelectFilter?: (filter: ProxyFilter) => void;
}

const TYPE_KEYS: Record<string, string> = {
  RecordValidation: "recordValidation",
  OauthBearerValidation: "oauthBearerValidation",
  RecordEncryption: "recordEncryption",
};

export function FilterChainTable({
  filters,
  direction,
  selectedName,
  onSelectFilter,
}: FilterChainTableProps) {
  const { t } = useTranslation();

  const ordered = direction === "inbound" ? filters : [...filters].reverse();

  const typeLabel = (type: string) =>
    TYPE_KEYS[type] ? t(`filters.type.${TYPE_KEYS[type]}`) : type;

  const description = (type: string) =>
    TYPE_KEYS[type]
      ? t(`filters.descriptions.${TYPE_KEYS[type]}`)
      : t("common.notAvailable", "N/A");

  if (filters.length === 0) {
    return (
      <EmptyState
        variant="lg"
        icon={SearchIcon}
        titleText={t("filters.noFilters")}
        headingLevel="h2"
      >
        <EmptyStateBody>{t("filters.noFiltersDescription")}</EmptyStateBody>
        <EmptyStateFooter>
          <EmptyStateActions>
            <a
              href={t("filters.learnMoreLink")}
              target="_blank"
              rel="noopener noreferrer"
            >
              {t("filters.learnMore")} <ExternalLinkAltIcon />
            </a>
          </EmptyStateActions>
        </EmptyStateFooter>
      </EmptyState>
    );
  }

  return (
    <div style={{ display: "flex", alignItems: "stretch", gap: "1rem" }}>
      {/* Order arrow, top to bottom */}
      <div
        aria-hidden="true"
        style={{
          display: "flex",
          flexDirection: "column",
          alignItems: "center",
          paddingTop: "3.5rem", // skip the table header row
        }}
      >
        <div
          style={{
            flex: 1,
            width: 2,
            background: "var(--pf-t--global--border--color--default)",
          }}
        />
        <ArrowDownIcon />
      </div>

      <Table
        aria-label={t(
          direction === "inbound"
            ? "filters.inboundFilterChain"
            : "filters.outboundFilterChain",
        )}
        variant="compact"
        style={{ flex: 1 }}
      >
        <Thead>
          <Tr>
            <Th>{t("filters.columns.name")}</Th>
            <Th>{t("filters.columns.description")}</Th>
            <Th>{t("filters.columns.type")}</Th>
          </Tr>
        </Thead>
        <Tbody>
          {ordered.map((filter) => (
            <Tr
              key={filter.name}
              isClickable
              isRowSelected={selectedName === filter.name}
              onRowClick={() => onSelectFilter?.(filter)}
            >
              <Td dataLabel={t("filters.columns.name")}>{filter.name}</Td>
              <Td dataLabel={t("filters.columns.description")}>
                {description(filter.type)}
              </Td>
              <Td dataLabel={t("filters.columns.type")}>
                <Label isCompact color="blue">
                  {typeLabel(filter.type)}
                </Label>
              </Td>
            </Tr>
          ))}
        </Tbody>
      </Table>
    </div>
  );
}
