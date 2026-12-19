/**
 * Filter Card Component
 *
 * Lists the filters of a virtual cluster in the order they are applied to
 * requests. The chain may contain restricted entries (filters the user is not
 * permitted to see) and entries whose type could not be read; neither may be
 * dropped, because the chain's order and completeness matter.
 */

import { useState } from 'react';
import { Link } from 'react-router';
import { useTranslation } from 'react-i18next';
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
  Icon,
} from '@patternfly/react-core';
import {
  HelpIcon,
  ExternalLinkAltIcon,
  ExclamationTriangleIcon,
} from '@patternfly/react-icons';
import { useShowLearning } from '@/hooks/useShowLearning';
import { ProxyFilter } from '@/api/types';
import { FILTER_TYPE_KEYS, shortFilterType } from '@/utils/proxy';
import { isJsonApiError } from '@/api/hooks/useVirtualCluster';
import { Table, Tbody, Td, Tr } from '@patternfly/react-table';

export interface FilterCardProps {
  filters: ProxyFilter[];
  isLoading?: boolean;
  /** The filters could not be loaded. Never shown as an empty chain. */
  isError?: boolean;
}

export function FilterCard({
  filters,
  isLoading = false,
  isError = false,
}: FilterCardProps) {
  const { t } = useTranslation();
  const [isExpanded, setIsExpanded] = useState(true);
  const showLearning = useShowLearning();

  const typeLabel = (filter: ProxyFilter) => {
    const filterType = filter.attributes.filterType;
    if (isJsonApiError(filterType)) return t('filterCard.typeUnavailable');
    if (!filterType) return null;
    const key = FILTER_TYPE_KEYS[shortFilterType(filterType)];
    return key ? t(`filters.type.${key}`) : shortFilterType(filterType);
  };

  return (
    <Card component='div' isFullHeight isExpanded={isExpanded} isCompact>
      <CardHeader onExpand={() => setIsExpanded(!isExpanded)}>
        <Content>
          <CardTitle>
            <b>
              {t('filterCard.activeFilters')}{' '}
              <Tooltip content={t('filterCard.activeFiltersTooltip')}>
                <HelpIcon />
              </Tooltip>
            </b>
          </CardTitle>
          <Content component='small'>
            {t('filterCard.activeFiltersDescription')}
          </Content>
        </Content>
      </CardHeader>
      <CardExpandableContent>
        <CardBody>
          {isLoading ? (
            <EmptyState>
              <Title headingLevel='h4' size='lg'>
                {t('common.loading')}
              </Title>
            </EmptyState>
          ) : isError ? (
            <EmptyState
              variant='xs'
              status='danger'
              titleText={t('filterCard.errorTitle')}
              headingLevel='h4'
            >
              <EmptyStateBody>{t('filterCard.errorDescription')}</EmptyStateBody>
            </EmptyState>
          ) : filters.length === 0 ? (
            <EmptyState variant='xs'>
              <EmptyStateBody>{t('filterCard.noFilters')}</EmptyStateBody>
              {showLearning && (
                <EmptyStateFooter>
                  <EmptyStateActions>
                    <a
                      href={t('filterCard.learnMoreLink')}
                      target='_blank'
                      rel='noopener noreferrer'
                      style={{ fontSize: 'var(--pf-v6-global--FontSize--sm)' }}
                    >
                      {t('filterCard.learnMore')} <ExternalLinkAltIcon />
                    </a>
                  </EmptyStateActions>
                </EmptyStateFooter>
              )}
            </EmptyState>
          ) : (
            <>
              <Divider />
              <Table aria-label={t('filterCard.activeFilters')} variant='compact'>
                <Tbody>
                  {filters.map((filter, index) => {
                    // The same filter can appear more than once in a chain, so
                    // the id alone is not a unique key.
                    const key = `${index}-${filter.id}`;

                    if (filter.meta?.restricted) {
                      return (
                        <Tr key={key}>
                          <Td colSpan={2}>
                            <Icon status='warning' isInline>
                              <ExclamationTriangleIcon />
                            </Icon>{' '}
                            {t('filterCard.restricted')}
                          </Td>
                        </Tr>
                      );
                    }

                    const label = typeLabel(filter);

                    return (
                      <Tr key={key}>
                        <Td>
                          <Link
                            to={`../filters?filter=${encodeURIComponent(filter.id)}`}
                            style={{ textDecoration: 'none' }}
                          >
                            <Truncate
                              content={filter.attributes.name ?? filter.id}
                            />
                          </Link>
                        </Td>
                        <Td>
                          {label && (
                            <Label isCompact color='blue'>
                              {label}
                            </Label>
                          )}
                        </Td>
                      </Tr>
                    );
                  })}
                </Tbody>
              </Table>
            </>
          )}
        </CardBody>
      </CardExpandableContent>
    </Card>
  );
}
