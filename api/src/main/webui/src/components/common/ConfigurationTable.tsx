import { useTranslation } from 'react-i18next';
import { useState, useMemo, useCallback } from 'react';
import {
  PageSection,
  EmptyState,
  EmptyStateBody,
  Title,
  Button,
  Label,
  LabelGroup,
  List,
  ListItem,
  Toolbar,
  ToolbarContent,
  ToolbarItem,
  SearchInput,
  MenuToggle,
  MenuToggleElement,
  Select,
  SelectList,
  SelectOption,
} from '@patternfly/react-core';
import {
  Table,
  Thead,
  Tr,
  Th,
  Tbody,
  Td,
  ThProps,
} from '@patternfly/react-table';
import { SearchIcon } from '@patternfly/react-icons';
import { AttributeError, ConfigValue } from '@/api/types';
import {
  ConfigDocumentation,
  useExpandedConfigRows,
} from '@/components/kafka/configs/ConfigDocumentation';

type SortableColumn = 'property' | 'source' | 'value';

const COLUMN_INDEX: Record<SortableColumn, number> = {
  property: 0,
  source: 1,
  value: 2,
};

const DOCUMENTATION_COLUMN_INDEX: Record<SortableColumn, number> = {
  property: 1,
  source: 2,
  value: 3,
};

export function formatConfigValue(property: ConfigValue): React.ReactNode {
  switch (property.type) {
    case 'INT':
    case 'LONG':
      return property.value
        ? parseInt(property.value, 10).toLocaleString()
        : '-';
    case 'STRING':
      if (property.source === 'STATIC_BROKER_CONFIG') {
        // STATIC_BROKER_CONFIG strings are actually lists in disguise
        return (
          <List isPlain isBordered>
            {property.value?.split(',').map((v, idx) => (
              <ListItem key={idx}>{v || '-'}</ListItem>
            ))}
          </List>
        );
      }
      return property.value || '-';
    case 'LIST':
      return (
        <List isPlain isBordered>
          {property.value?.split(',').map((v, idx) => (
            <ListItem key={idx}>{v || '-'}</ListItem>
          ))}
        </List>
      );
    default:
      if (property.sensitive) {
        return '******';
      }
      return property.value || '-';
  }
}

function NoResultsEmptyState({ onReset }: { onReset: () => void }) {
  const { t } = useTranslation();
  return (
    <EmptyState variant="lg" icon={SearchIcon}>
      <Title headingLevel="h4" size="lg">
        {t('topics.configuration.noResultsTitle')}
      </Title>
      <EmptyStateBody>{t('topics.configuration.noResultsBody')}</EmptyStateBody>
      <Button variant="link" onClick={onReset}>
        {t('topics.configuration.noResultsReset')}
      </Button>
    </EmptyState>
  );
}

/**
 * The API returns an error object in place of the config map when the configs
 * could not be described (for example, access was denied).
 */
export function isAttributeError(
  configs: Record<string, ConfigValue> | AttributeError | undefined
): configs is AttributeError {
  return (
    configs !== undefined &&
    (configs as AttributeError).meta?.type === 'error'
  );
}

export interface ConfigurationTableProps {
  configs: Record<string, ConfigValue> | AttributeError | undefined;
  ariaLabel: string;
  ouiaId?: string;
  isFilled?: boolean;
  defaultComparator?: (a: string, b: string) => number;
  renderValue?: (name: string, property: ConfigValue) => React.ReactNode;
  renderActions?: (name: string, property: ConfigValue) => React.ReactNode;
  showDocumentation?: boolean;
}

export function ConfigurationTable({
  configs,
  ariaLabel,
  ouiaId,
  isFilled,
  defaultComparator,
  renderValue,
  renderActions,
  showDocumentation,
}: ConfigurationTableProps) {
  const { t } = useTranslation();
  const { expandedRows, toggleRow } = useExpandedConfigRows();

  const [propertyFilter, setPropertyFilter] = useState('');
  const [selectedDataSources, setSelectedDataSources] = useState<string[]>([]);
  const [isDataSourceSelectOpen, setIsDataSourceSelectOpen] = useState(false);
  const [sortColumn, setSortColumn] = useState<SortableColumn | null>(
    defaultComparator ? null : 'property'
  );
  const [sortDirection, setSortDirection] = useState<'asc' | 'desc'>('asc');

  const configError = isAttributeError(configs) ? configs : undefined;

  const allData = useMemo(
    () =>
      Object.entries(
        (configError ? undefined : (configs as Record<string, ConfigValue>)) ||
          {}
      ),
    [configs, configError]
  );

  const dataSources = useMemo(
    () => Array.from(new Set(allData.map(([, property]) => property.source))),
    [allData]
  );

  if (dataSources.length > 0 && selectedDataSources.length === 0) {
    setSelectedDataSources(dataSources);
  }

  const filteredAndSortedData = useMemo(() => {
    const byName =
      defaultComparator ?? ((a: string, b: string) => a.localeCompare(b));

    const filtered = allData
      .filter(([name]) =>
        propertyFilter ? name.includes(propertyFilter) : true
      )
      .filter(([, property]) =>
        selectedDataSources.length > 0
          ? selectedDataSources.includes(property.source)
          : true
      );

    return [...filtered].sort((a, b) => {
      if (sortColumn === null) {
        return byName(a[0], b[0]);
      }

      let comparison: number;
      switch (sortColumn) {
        case 'source':
          comparison = (a[1].source || '').localeCompare(b[1].source || '');
          break;
        case 'value':
          comparison = (a[1].value || '').localeCompare(b[1].value || '');
          break;
        case 'property':
        default:
          comparison = a[0].localeCompare(b[0]);
          break;
      }

      const directed = sortDirection === 'asc' ? comparison : -comparison;

      if (directed === 0 && sortColumn !== 'property') {
        return byName(a[0], b[0]);
      }
      return directed;
    });
  }, [
    allData,
    propertyFilter,
    selectedDataSources,
    sortColumn,
    sortDirection,
    defaultComparator,
  ]);

  const handleSort = (column: SortableColumn) => {
    if (sortColumn === column) {
      setSortDirection(sortDirection === 'asc' ? 'desc' : 'asc');
    } else {
      setSortColumn(column);
      setSortDirection('asc');
    }
  };

  const columnIndices = showDocumentation
    ? DOCUMENTATION_COLUMN_INDEX
    : COLUMN_INDEX;

  const getSortParams = (column: SortableColumn): ThProps['sort'] => ({
    sortBy: {
      index: sortColumn ? columnIndices[sortColumn] : undefined,
      direction: sortColumn ? sortDirection : undefined,
    },
    onSort: () => handleSort(column),
    columnIndex: columnIndices[column],
  });

  const handleReset = useCallback(() => {
    setPropertyFilter('');
    setSelectedDataSources(dataSources);
  }, [dataSources]);

  const handleDataSourceToggle = (source: string) => {
    setSelectedDataSources((prev) =>
      prev.includes(source)
        ? prev.filter((s) => s !== source)
        : [...prev, source]
    );
  };

  if (configError) {
    return (
      <PageSection isFilled={isFilled}>
        <EmptyState>
          <Title headingLevel="h2" size="lg">
            {configError.title || t('common.error')}
          </Title>
          {configError.detail && (
            <EmptyStateBody>{configError.detail}</EmptyStateBody>
          )}
        </EmptyState>
      </PageSection>
    );
  }

  if (allData.length === 0) {
    return (
      <PageSection isFilled={isFilled}>
        <EmptyState>
          <Title headingLevel="h2" size="lg">
            {t('topics.configuration.noConfiguration')}
          </Title>
          <EmptyStateBody>
            {t('topics.configuration.noConfigurationDescription')}
          </EmptyStateBody>
        </EmptyState>
      </PageSection>
    );
  }

  const isFiltered =
    propertyFilter !== '' || selectedDataSources.length !== dataSources.length;
  const showEmptyState = isFiltered && filteredAndSortedData.length === 0;

  return (
    <PageSection isFilled={isFilled}>
      <Toolbar>
        <ToolbarContent>
          <ToolbarItem>
            <SearchInput
              placeholder={t('topics.configuration.searchPlaceholder')}
              value={propertyFilter}
              onChange={(_, value: string) => setPropertyFilter(value)}
              onClear={() => setPropertyFilter('')}
              aria-label={t('topics.configuration.searchPlaceholder')}
            />
          </ToolbarItem>
          <ToolbarItem>
            <Select
              id="data-source-select"
              isOpen={isDataSourceSelectOpen}
              selected={selectedDataSources}
              onSelect={(_, selection: string | number | undefined) =>
                handleDataSourceToggle(selection as string)
              }
              onOpenChange={(isOpen: boolean) =>
                setIsDataSourceSelectOpen(isOpen)
              }
              toggle={(toggleRef: React.Ref<MenuToggleElement>) => (
                <MenuToggle
                  ref={toggleRef}
                  onClick={() =>
                    setIsDataSourceSelectOpen(!isDataSourceSelectOpen)
                  }
                  isExpanded={isDataSourceSelectOpen}
                >
                  {t('topics.configuration.dataSource')} (
                  {selectedDataSources.length === dataSources.length
                    ? t('topics.configuration.all')
                    : selectedDataSources.length}
                  )
                </MenuToggle>
              )}
            >
              <SelectList>
                {dataSources.map((source) => (
                  <SelectOption
                    key={source}
                    value={source}
                    hasCheckbox
                    isSelected={selectedDataSources.includes(source)}
                  >
                    {source}
                  </SelectOption>
                ))}
              </SelectList>
            </Select>
          </ToolbarItem>
          {isFiltered && (
            <ToolbarItem>
              <Button variant="link" onClick={handleReset}>
                {t('topics.configuration.clearFilters')}
              </Button>
            </ToolbarItem>
          )}
        </ToolbarContent>
      </Toolbar>

      {showEmptyState ? (
        <NoResultsEmptyState onReset={handleReset} />
      ) : (
        <Table ouiaId={ouiaId} aria-label={ariaLabel} variant="compact">
          <Thead>
            <Tr>
              {showDocumentation && (
                <Th aria-label={t('topics.configuration.expandRow')} />
              )}
              <Th width={40} sort={getSortParams('property')}>
                {t('topics.configuration.property')}
              </Th>
              <Th sort={getSortParams('source')}>
                {t('topics.configuration.source')}
              </Th>
              <Th sort={getSortParams('value')}>
                {t('topics.configuration.value')}
              </Th>
              {renderActions && <Th screenReaderText={t('common.actions')} />}
            </Tr>
          </Thead>
          {filteredAndSortedData.map(([name, property], rowIndex) => {
            const isExpanded = expandedRows.has(name);

            return (
              <Tbody key={name} isExpanded={isExpanded}>
                <Tr>
                  {showDocumentation && (
                    <Td
                      expand={{
                        rowIndex,
                        isExpanded,
                        onToggle: () => toggleRow(name),
                      }}
                    />
                  )}
                  <Td
                    dataLabel={t('topics.configuration.property')}
                    style={{ verticalAlign: 'middle' }}
                  >
                    <div>{name}</div>
                    <LabelGroup>
                      {property.readOnly && (
                        <Label isCompact color="grey">
                          {t('topics.configuration.readOnly')}
                        </Label>
                      )}
                    </LabelGroup>
                  </Td>
                  <Td
                    dataLabel={t('topics.configuration.source')}
                    style={{ verticalAlign: 'middle' }}
                  >
                    {property.source}
                  </Td>
                  <Td
                    dataLabel={t('topics.configuration.value')}
                    style={{ verticalAlign: 'middle' }}
                  >
                    {renderValue
                      ? renderValue(name, property)
                      : formatConfigValue(property)}
                  </Td>
                  {renderActions && (
                    <Td isActionCell style={{ verticalAlign: 'middle' }}>
                      {renderActions(name, property)}
                    </Td>
                  )}
                </Tr>
                {showDocumentation && (
                  <ConfigDocumentation
                    documentation={property.documentation}
                    colSpan={4 + (renderActions ? 1 : 0)}
                    isExpanded={isExpanded}
                  />
                )}
              </Tbody>
            );
          })}
        </Table>
      )}
    </PageSection>
  );
}
