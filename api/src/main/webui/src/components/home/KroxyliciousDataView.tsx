import { useCallback, useMemo } from 'react';
import { useNavigate } from 'react-router';
import { useTranslation } from 'react-i18next';
import { Button, Truncate } from '@patternfly/react-core';
import { ThProps } from '@patternfly/react-table';
import { UseQueryResult } from '@tanstack/react-query';
import { KafkaProxy, ListResponse } from '@/api/types';
import { ResourceListParams } from '@/api/hooks/useResourceList';
import {
  ResourceListDataView,
  ResourceListDataViewColumnMapper,
  ResourceListDataViewRowMapper,
} from '../common/ResourceListDataView';

const columnNames = ['name', 'namespace', 'actions'] as const;

interface KroxyliciousDataViewProps {
  proxyResult: UseQueryResult<ListResponse<KafkaProxy>, Error>;
  onDataViewChange: (params: ResourceListParams) => void;
  paramPrefix?: string;
}

export function KroxyliciousDataView({
  proxyResult,
  onDataViewChange,
  paramPrefix = 'proxies',
}: KroxyliciousDataViewProps) {
  const { t } = useTranslation();
  const navigate = useNavigate();

  const handleSort = useCallback(
    (
      onSort:
        | ((
            event: React.MouseEvent,
            sortBy: string,
            direction: 'asc' | 'desc',
          ) => void)
        | undefined,
      event: React.MouseEvent,
      columnIndex: number,
      direction: 'asc' | 'desc',
    ) => {
      onSort?.(event, columnNames[columnIndex], direction);
    },
    [],
  );

  const colMapper: ResourceListDataViewColumnMapper = useCallback(
    (sortBy, direction, onSort) => [
      {
        cell: t('kroxyliciousProxy.name'),
        props: {
          width: 40,
          sort: {
            sortBy: {
              index: sortBy
                ? columnNames.indexOf(sortBy as (typeof columnNames)[number])
                : undefined,
              direction,
            },
            columnIndex: 0,
            onSort: (event, columnIndex, sortDirection) =>
              handleSort(onSort, event, columnIndex, sortDirection),
          } as ThProps['sort'],
        },
      },
      {
        cell: t('kroxyliciousProxy.namespace'),
        props: { width: 40 },
      },
      {
        cell: t('common.actions'),
        props: { modifier: 'fitContent' },
      },
    ],
    [t, handleSort],
  );

  const colProvider = useMemo(
    () => ({
      dependencies: [t, handleSort],
      callback: colMapper,
    }),
    [colMapper, t, handleSort],
  );

  const rowMapper: ResourceListDataViewRowMapper<KafkaProxy> = useCallback(
    (proxy) => ({
      id: proxy.id,
      row: [
        {
          cell: <Truncate content={proxy.attributes.name} />,
          props: { dataLabel: t('kroxyliciousProxy.name') },
        },
        {
          cell: proxy.attributes.namespace || t('common.notAvailable', 'N/A'),
          props: { dataLabel: t('kroxyliciousProxy.namespace') },
        },
        {
          cell: (
            <Button
              variant="primary"
              onClick={() => navigate(`/kroxylicious/${proxy.id}/overview`)}
              isDisabled={true}
            >
              {t('kroxyliciousProxy.viewConfiguration')}
            </Button>
          ),
          props: { dataLabel: t('common.actions'), modifier: 'fitContent' },
        },
      ],
    }),
    [t, navigate],
  );

  const rowProvider = useMemo(
    () => ({ dependencies: [t, navigate], callback: rowMapper }),
    [rowMapper, t, navigate],
  );

  return (
    <ResourceListDataView
      paramPrefix={paramPrefix}
      resourceResult={proxyResult}
      onDataViewChange={onDataViewChange}
      ariaLabel={t('kroxyliciousProxy.tableLabel')}
      ouiaIdPrefix="kroxylicious-proxies"
      dataFilters={{
        name: {
          type: 'text',
          title: t('kroxyliciousProxy.filter.name'),
          placeholder: t('kroxyliciousProxy.filter.namePlaceholder'),
        },
      }}
      columnProvider={colProvider}
      rowProvider={rowProvider}
    />
  );
}
