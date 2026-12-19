/**
 * Filter Chain Table Component
 *
 * Lists the virtual cluster's filter chain in one direction: the filters in
 * the order they apply to messages coming in, or in the reverse order they
 * apply to messages going out. A single arrow along the side of the table
 * shows the direction the chain applies in.
 *
 * The order is the meaning of the chain, so no entry may be dropped:
 * restricted entries (filters the user may not see) and entries whose type
 * could not be read both keep their position.
 */
import { useTranslation } from 'react-i18next';
import {
  Content,
  Icon,
  Label,
  Truncate,
} from '@patternfly/react-core';
import { ArrowDownIcon, ExclamationTriangleIcon } from '@patternfly/react-icons';
import { Table, Tbody, Td, Th, Thead, Tr } from '@patternfly/react-table';
import { JsonApiError, ProxyFilter } from '@/api/types';
import { filterTypeKey, shortFilterType } from '@/utils/proxy';

export interface FilterChainTableProps {
  /** The chain in the order it is displayed (already reversed for outbound). */
  filters: ProxyFilter[];
  /** The selected filter's id, if any. */
  selectedId?: string;
  onSelect: (filter: ProxyFilter, index: number) => void;
  /** Accessible name for the table. */
  ariaLabel: string;
}

/** The filter's `spec.type` as a label, or a warning when it could not be read. */
export function FilterTypeLabel({
  filterType,
}: {
  filterType: ProxyFilter['attributes']['filterType'];
}) {
  const { t } = useTranslation();

  if (isEmbeddedError(filterType)) {
    return (
      <>
        <Icon status='warning' isInline>
          <ExclamationTriangleIcon />
        </Icon>{' '}
        {t('filterCard.typeUnavailable')}
      </>
    );
  }

  if (!filterType) return null;

  const key = filterTypeKey(filterType);
  const label = key ? t(`filters.type.${key}`) : shortFilterType(filterType);

  return (
    <Label isCompact color='blue'>
      {label}
    </Label>
  );
}

/**
 * Whether a value is an embedded JSON:API error rather than a usable value.
 * The API marks these with `meta.type === 'error'`.
 */
export function isEmbeddedError(value: unknown): value is JsonApiError {
  return (
    typeof value === 'object' &&
    value !== null &&
    (value as JsonApiError).meta?.type === 'error'
  );
}

export function FilterChainTable({
  filters,
  selectedId,
  onSelect,
  ariaLabel,
}: FilterChainTableProps) {
  const { t } = useTranslation();
  const columnCount = 3;

  return (
    <div style={{ display: 'flex', gap: '0.5rem', alignItems: 'stretch' }}>
      {/* A single arrow spanning the chain shows the order filters apply in */}
      <div
        aria-hidden='true'
        style={{
          display: 'flex',
          flexDirection: 'column',
          alignItems: 'center',
          color: 'var(--pf-t--global--icon--color--subtle)',
          paddingTop: '2.5rem',
          paddingBottom: '0.5rem',
        }}
      >
        <div
          style={{
            flex: 1,
            width: '2px',
            background: 'currentColor',
          }}
        />
        <ArrowDownIcon />
      </div>
      <Table aria-label={ariaLabel} variant='compact'>
        <Thead>
          <Tr>
            <Th width={25}>{t('filtersPage.columns.name')}</Th>
            <Th width={50}>{t('filtersPage.columns.description')}</Th>
            <Th width={25}>{t('filtersPage.columns.type')}</Th>
          </Tr>
        </Thead>
        <Tbody>
          {filters.map((filter, index) => {
            // The same filter can appear more than once in a chain, so the id
            // alone is not a unique React key.
            const key = `${index}-${filter.id}`;

            if (filter.meta?.restricted) {
              return (
                <Tr key={key}>
                  <Td colSpan={columnCount}>
                    <Icon status='warning' isInline>
                      <ExclamationTriangleIcon />
                    </Icon>{' '}
                    {t('filterCard.restricted')}
                  </Td>
                </Tr>
              );
            }

            const isSelected = filter.id === selectedId;
            const name = filter.attributes.name ?? filter.id;
            const descriptionKey = filterTypeKey(filter.attributes.filterType);
            // Kroxylicious filters have no description field, so the column is
            // filled from the filter's type. This is provisional: what belongs
            // in the column is still to be agreed with UX (issue #3177).
            const description = descriptionKey
              ? t(`filtersPage.descriptions.${descriptionKey}`)
              : '';

            return (
              <Tr
                key={key}
                isSelectable
                isRowSelected={isSelected}
                onRowClick={() => onSelect(filter, index)}
              >
                <Td dataLabel={t('filtersPage.columns.name')}>
                  <Truncate content={name} />
                </Td>
                <Td dataLabel={t('filtersPage.columns.description')}>
                  {description && (
                    <Content component='small'>{description}</Content>
                  )}
                </Td>
                <Td dataLabel={t('filtersPage.columns.type')}>
                  <FilterTypeLabel filterType={filter.attributes.filterType} />
                </Td>
              </Tr>
            );
          })}
        </Tbody>
      </Table>
    </div>
  );
}
