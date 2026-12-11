import React, {
  useEffect,
  useMemo,
  useRef,
  useState,
  useCallback,
} from 'react';
import { useSearchParams } from 'react-router';
import { useTranslation } from 'react-i18next';
import {
  DataView,
  DataViewCheckboxFilter,
  DataViewTable,
  DataViewToolbar,
  DataViewTextFilter,
  useDataViewFilters,
  useDataViewPagination,
  DataViewEventsProvider,
  DataViewTr,
  DataViewState,
  useDataViewSort,
  DataViewTextFilterProps,
  ExpandableContent,
} from '@patternfly/react-data-view';
/*
 * The following import is a work-around for
 * https://github.com/patternfly/react-data-view/issues/662
 * and should be removed when upgrading to a version of react-data-view
 * that includes the fix. The DataViewTh import should be moved above to
 * be from '@patternfly/react-data-view'.
 */
import { DataViewTh } from '@patternfly/react-data-view/dist/cjs/DataViewTable';
import {
  EmptyState,
  EmptyStateBody,
  Pagination,
  Switch,
} from '@patternfly/react-core';
import {
  SkeletonTableBody,
  SkeletonTableHead,
} from '@patternfly/react-component-groups';
import {
  CubesIcon,
  ErrorCircleOIcon,
  SearchIcon,
} from '@patternfly/react-icons';
import { ISortBy, Tbody, Td, Tr } from '@patternfly/react-table';
import { ListResponse, Resource } from '@/api/types';
import { DataViewFilters } from './DataViewFilters';
import { ResourceListParams } from '@/api/hooks/useResourceList';
import { UseQueryResult } from '@tanstack/react-query';
import { ApiError } from '@/api/client';

const perPageOptions = [
  { title: '5', value: 5 },
  { title: '10', value: 10 },
  { title: '20', value: 20 },
  { title: '50', value: 50 },
  { title: '100', value: 100 },
];

const DEFAULT_PAGE_SIZE = 10;

type FilterValue = string | string[] | boolean;

interface ResourceListTextFilterConfig {
  type: 'text';
  title: string;
  placeholder: string;
  initialValue?: string;
  chipLabel?: string;
}

interface ResourceListCheckboxFilterOption {
  value: string;
  label: React.ReactNode;
}

interface ResourceListCheckboxFilterConfig {
  type: 'checkbox';
  title: string;
  placeholder: string;
  initialValue?: string[];
  chipLabel?: string;
  options: ResourceListCheckboxFilterOption[];
}

interface ResourceListToggleFilterConfig {
  type: 'toggle';
  title: string;
  placeholder?: string;
  initialValue?: boolean;
  chipLabel?: string;
  label: React.ReactNode;
}

export type ResourceListFilterConfig =
  | ResourceListTextFilterConfig
  | ResourceListCheckboxFilterConfig
  | ResourceListToggleFilterConfig;

// Custom hook for text filter handlers
const useTextFilterHandlers = (
  filterId: string,
  pendingFilters: Record<string, string>,
  setPendingFilters: React.Dispatch<
    React.SetStateAction<Record<string, string>>
  >,
  onSetFilters: (newFilters: Partial<Record<string, FilterValue>>) => void,
) => {
  const handleChange = useCallback(
    (_event: React.FormEvent<HTMLInputElement> | undefined, value: string) => {
      if (value) {
        setPendingFilters((prev) => ({ ...prev, [filterId]: value }));
      } else {
        onSetFilters({ [filterId]: '' });
        setPendingFilters((prev) => {
          const { [filterId]: _, ...rest } = prev;
          return rest;
        });
      }
    },
    [filterId, onSetFilters, setPendingFilters],
  );

  const handleClear = useCallback(() => {
    onSetFilters({ [filterId]: '' });
    setPendingFilters((prev) => {
      const { [filterId]: _, ...rest } = prev;
      return rest;
    });
  }, [filterId, onSetFilters, setPendingFilters]);

  const handleSearch = useCallback(
    (_event: React.SyntheticEvent<HTMLButtonElement>, value: string) => {
      onSetFilters({ [filterId]: pendingFilters[filterId] ?? value });
      setPendingFilters((prev) => {
        const { [filterId]: _, ...rest } = prev;
        return rest;
      });
    },
    [filterId, pendingFilters, onSetFilters, setPendingFilters],
  );

  return { handleChange, handleClear, handleSearch };
};

type TextFilterWrapperProps = DataViewTextFilterProps & {
  pendingFilters: Record<string, string>;
  setPendingFilters: React.Dispatch<
    React.SetStateAction<Record<string, string>>
  >;
  onSetFilters: (newFilters: Partial<Record<string, FilterValue>>) => void;
};

// Component wrapper for text filter to avoid hooks-in-callback issue
const TextFilterWrapper: React.FC<TextFilterWrapperProps> = (props) => {
  const { pendingFilters, setPendingFilters, onSetFilters, ...filterProps } =
    props;
  const { handleChange, handleClear, handleSearch } = useTextFilterHandlers(
    filterProps.filterId,
    pendingFilters,
    setPendingFilters,
    onSetFilters,
  );
  return useMemo(
    () => (
      <DataViewTextFilter
        {...filterProps}
        onChange={handleChange}
        onClear={handleClear}
        onSearch={handleSearch}
      />
    ),
    [filterProps, handleChange, handleClear, handleSearch],
  );
};

function ToggleFilter({
  filterId,
  ouiaId,
  filter,
  isChecked,
  onChange,
}: {
  filterId: string;
  ouiaId?: string;
  filter: ResourceListToggleFilterConfig;
  isChecked: boolean;
  onChange: (checked: boolean) => void;
}) {
  return (
    <div style={{ display: 'inline-flex', alignSelf: 'center' }}>
      <Switch
        id={`${filterId}-filter-toggle`}
        ouiaId={ouiaId}
        label={filter.label}
        isChecked={isChecked}
        onChange={(_event, checked) => onChange(checked)}
      />
    </div>
  );
}

export interface ResourceListDataViewColumnMapper {
  (
    sortBy?: string,
    direction?: ISortBy['direction'],
    onSort?: (
      _event: React.MouseEvent | React.KeyboardEvent | MouseEvent | undefined,
      newSortBy: string,
      newSortDirection: ISortBy['direction'],
    ) => void,
  ): DataViewTh[];
}

export interface ResourceListDataViewRowResult {
  row: DataViewTr;
  expandedRows?: ExpandableContent[];
}

function isRowResult(
  v: DataViewTr | ResourceListDataViewRowResult,
): v is ResourceListDataViewRowResult {
  return v !== null && typeof v === 'object' && !Array.isArray(v) && 'row' in v;
}

export interface ResourceListDataViewRowMapper<T extends Resource> {
  (entity: T): DataViewTr | ResourceListDataViewRowResult;
}

export interface ResourceListDataViewProps<T extends Resource> {
  resourceResult: UseQueryResult<ListResponse<T>, Error>;
  columnProvider: {
    dependencies: unknown[];
    callback: ResourceListDataViewColumnMapper;
  };
  rowProvider: {
    dependencies: unknown[];
    callback: ResourceListDataViewRowMapper<T>;
  };
  dataFilters?: Record<string, ResourceListFilterConfig>;
  ariaLabel?: string;
  ouiaIdPrefix?: string;
  onDataViewChange: (params: ResourceListParams) => void;
  paramPrefix?: string;
}

export function ResourceListDataView<T extends Resource>({
  resourceResult,
  columnProvider,
  rowProvider,
  dataFilters,
  ariaLabel,
  ouiaIdPrefix = 'noid',
  onDataViewChange,
  paramPrefix,
}: ResourceListDataViewProps<T>) {
  const { t } = useTranslation();
  const [searchParams, setSearchParams] = useSearchParams();

  const searchParamsRef = useRef(searchParams);

  useEffect(() => {
    searchParamsRef.current = searchParams;
  }, [searchParams]);

  const key = useCallback(
    (name: string) => (paramPrefix ? `${paramPrefix}.${name}` : name),
    [paramPrefix],
  );

  const initialFilters = useMemo(() => {
    if (!dataFilters) {
      return {};
    }

    return Object.entries(dataFilters).reduce(
      (acc, [filterId, config]) => {
        if (config.type === 'checkbox') {
          acc[filterId] = config.initialValue ?? [];
        } else if (config.type === 'toggle') {
          acc[filterId] = config.initialValue ?? false;
        } else {
          acc[filterId] = config.initialValue ?? '';
        }
        return acc;
      },
      {} as Record<string, FilterValue>,
    );
  }, [dataFilters]);

  const filterIdsKey = Object.keys(dataFilters ?? {}).join('\u0000');

  const ownedNames = useMemo(
    () => [
      ...(filterIdsKey ? filterIdsKey.split('\u0000') : []),
      'sort',
      'page[size]',
      'page[before]',
      'page[after]',
    ],
    [filterIdsKey],
  );

  const scopedKey = useMemo(() => {
    const scoped = new URLSearchParams();
    ownedNames.forEach((name) => {
      const value = searchParams.get(key(name));
      if (value !== null) scoped.set(name, value);
    });
    return scoped.toString();
  }, [searchParams, ownedNames, key]);

  const scopedParams = useMemo(
    () => new URLSearchParams(scopedKey),
    [scopedKey],
  );

  const { filters, onSetFilters, clearAllFilters } = useDataViewFilters<
    Record<string, FilterValue>
  >({
    initialFilters,
    searchParams: scopedParams,
    setSearchParams: () => {
      /* Do nothing (block the hook's update of the params).
       *
       * The `useDataViewFilters` hook requires both search param functions
       * in order to retrieve current filters from the URL. URL updates are handled
       * separately in a useEffect below to avoid race conditions between the hooks. */
    },
  });

  const [pendingFilters, setPendingFilters] = useState<Record<string, string>>(
    {},
  );
  const [beforeCursor, setBeforeCursor] = useState(
    scopedParams.get('page[before]') ?? undefined,
  );
  const [afterCursor, setAfterCursor] = useState(
    scopedParams.get('page[after]') ?? undefined,
  );

  /*
   * synthetic URLSearchParams to convert single sort parameter
   * to two parameters expected by the hook
   */
  const sortParam = useMemo(() => scopedParams.get('sort'), [scopedParams]);
  const sortSearchParams = useMemo(() => {
    const params = new URLSearchParams();

    if (sortParam) {
      let sortBy: string;

      if (sortParam.startsWith('-')) {
        params.set('direction', 'desc');
        sortBy = sortParam.substring(1);
      } else {
        params.set('direction', 'asc');
        sortBy = sortParam;
      }

      params.set('sortBy', sortBy);
    }
    return params;
  }, [sortParam]);

  const {
    sortBy,
    direction,
    onSort: originalOnSort,
  } = useDataViewSort({
    searchParams: sortSearchParams,
  });

  const onSort = useCallback(
    (
      event: React.MouseEvent | React.KeyboardEvent | MouseEvent | undefined,
      newSortBy: string,
      newDirection: ISortBy['direction'],
    ) => {
      setBeforeCursor(undefined);
      setAfterCursor(undefined);
      originalOnSort?.(event, newSortBy, newDirection);
    },
    [originalOnSort],
  );

  const listResponse = resourceResult.data;
  const totalCount = listResponse?.meta?.page?.total ?? 0;
  const currentPage = listResponse?.meta?.page?.pageNumber ?? 1;

  /*
   * synthetic URLSearchParams that includes the current page number.
   * Uses local state to avoid flashing during navigation.
   */
  const pageSizeParam = useMemo(
    () => scopedParams.get('page[size]'),
    [scopedParams],
  );
  const paginationSearchParams = useMemo(() => {
    const params = new URLSearchParams();
    params.set('page', String(currentPage));

    // Only copy the page size param if it exists
    if (pageSizeParam) {
      params.set('page[size]', pageSizeParam);
    }

    return params;
  }, [currentPage, pageSizeParam]);

  // DataView manages pagination state internally
  const pagination = useDataViewPagination({
    perPage: DEFAULT_PAGE_SIZE,
    perPageParam: 'page[size]',
    searchParams: paginationSearchParams,
  });

  const { perPage } = pagination;

  // Memoized pagination handlers
  const handlePerPageSelect = useCallback(
    (
      event: React.MouseEvent | React.KeyboardEvent | MouseEvent,
      newPerPage: number,
    ) => {
      setBeforeCursor(undefined);
      setAfterCursor(undefined);
      pagination.onPerPageSelect(event, newPerPage);
    },
    [pagination],
  );

  const handleNextPage = useCallback(() => {
    const nextPage = listResponse?.links?.next;
    const cursor =
      new URLSearchParams(nextPage).get('page[after]') ?? undefined;
    setBeforeCursor(undefined);
    setAfterCursor(cursor);
  }, [listResponse?.links?.next]);

  const handlePreviousPage = useCallback(() => {
    const prevPage = listResponse?.links?.prev;
    const cursor =
      new URLSearchParams(prevPage).get('page[before]') ?? undefined;
    setBeforeCursor(cursor);
    setAfterCursor(undefined);
  }, [listResponse?.links?.prev]);

  // Memoized filter handlers
  const handleClearAllFilters = useCallback(() => {
    clearAllFilters();
    setPendingFilters({});
  }, [clearAllFilters]);

  const handleFilterChange = useCallback(
    (_key: string, newValues: Partial<Record<string, FilterValue>>) => {
      onSetFilters(newValues as Record<string, FilterValue>);
    },
    [onSetFilters],
  );

  // Manually sync to URL in a single effect
  useEffect(() => {
    // CHANGED: read the current params from the ref instead of the
    // setSearchParams callback, so we can skip navigating entirely when
    // nothing changed (setSearchParams always navigates, even if the
    // updater returns the same params, which re-renders and can loop).
    const params = searchParamsRef.current;

    // Keep params that belong to other tables or to the page itself
    const newParams = new URLSearchParams(params);
    ownedNames.forEach((name) => newParams.delete(key(name)));

    let filtersChanged = false;

    Object.entries(filters).forEach(([name, value]) => {
      const oldValue = params.get(key(name)) ?? undefined;
      let newValue: string | undefined;

      if (Array.isArray(value)) {
        newValue = value.length > 0 ? value.join(',') : undefined;
      } else if (typeof value === 'boolean') {
        newValue = value ? 'true' : undefined;
      } else {
        newValue = value || undefined;
      }

      if (newValue !== undefined) {
        newParams.set(key(name), newValue);
      }
      if (oldValue !== newValue) {
        filtersChanged = true;
      }
    });

    let sort: string | undefined;

    if (sortBy && direction) {
      sort = `${direction === 'desc' ? '-' : ''}${sortBy}`;
      newParams.set(key('sort'), sort);
    }

    const oldSort = params.get(key('sort')) ?? undefined;

    if (perPage && perPage !== DEFAULT_PAGE_SIZE) {
      newParams.set(key('page[size]'), String(perPage));
    }

    if (!filtersChanged && oldSort === sort) {
      // Only set page cursors if sorting is unchanged
      if (beforeCursor) {
        newParams.set(key('page[before]'), beforeCursor);
      }
      if (afterCursor) {
        newParams.set(key('page[after]'), afterCursor);
      }
    }

    // CHANGED: only navigate when the URL would actually change
    if (newParams.toString() !== params.toString()) {
      setSearchParams(newParams, { replace: true });
    }
  }, [
    filters,
    sortBy,
    direction,
    perPage,
    beforeCursor,
    afterCursor,
    setSearchParams,
    ownedNames,
    key,
  ]);

  // Define columns
  const columns: DataViewTh[] = useMemo(() => {
    return columnProvider.callback(sortBy, direction, onSort);
  }, [sortBy, direction, onSort, columnProvider]);

  // Determine the active state, errors, table rows, and expanded rows for DataView
  const [activeState, errors, rows, expandedRows] = useMemo(() => {
    if (resourceResult.isLoading) {
      return [DataViewState.loading, undefined, [], []];
    }

    if (resourceResult?.error) {
      const e = resourceResult.error;

      if (e instanceof ApiError) {
        return [DataViewState.error, e.errors, [], []];
      }

      const errObjects = [
        {
          title: e.message,
          detail: e.toString(),
        },
      ];

      return [DataViewState.error, errObjects, [], []];
    }

    if (listResponse?.data && listResponse?.data.length === 0) {
      return [DataViewState.empty, [], [], []];
    }

    const results =
      listResponse?.data?.map((entry) => rowProvider.callback(entry)) ?? [];
    const tableRows = results.map((r) => (isRowResult(r) ? r.row : r));
    const allExpandedRows = results.flatMap((r) =>
      isRowResult(r) ? (r.expandedRows ?? []) : [],
    );

    return [undefined, [], tableRows, allExpandedRows];
  }, [
    resourceResult.isLoading,
    resourceResult.error,
    listResponse,
    rowProvider,
  ]);

  useEffect(() => {
    const pageSize = scopedParams.get('page[size]');
    const searchFilters: Record<string, string | string[]> = {};

    Object.entries(filters).forEach(([name, value]) => {
      if (Array.isArray(value)) {
        if (value.length > 0) {
          searchFilters[name] = value;
        }
      } else if (typeof value === 'boolean') {
        if (value) {
          searchFilters[name] = 'true';
        }
      } else if (value) {
        searchFilters[name] = value;
      }
    });

    const modifiedParams: ResourceListParams = {
      filters: searchFilters,
      page: {
        size: pageSize ? Number(pageSize) : DEFAULT_PAGE_SIZE,
        sort: scopedParams.get('sort') ?? undefined,
        beforeCursor: scopedParams.get('page[before]'),
        afterCursor: scopedParams.get('page[after]'),
      },
    };

    onDataViewChange(modifiedParams);
  }, [scopedParams, filters, onDataViewChange]);

  // Use the same pagination component in the header and footer
  const paginationControl = useMemo(() => {
    return totalCount > 0 ? (
      <Pagination
        itemCount={totalCount}
        perPageOptions={perPageOptions}
        {...pagination}
        isCompact
        onPerPageSelect={handlePerPageSelect}
        onNextClick={handleNextPage}
        onPreviousClick={handlePreviousPage}
      />
    ) : undefined;
  }, [
    totalCount,
    pagination,
    handlePerPageSelect,
    handleNextPage,
    handlePreviousPage,
  ]);

  // Define empty state content
  const emptyBody = useMemo(() => {
    const isFiltered = Object.values(filters).some((value) => {
      if (Array.isArray(value)) {
        return value.length > 0;
      }
      if (typeof value === 'boolean') {
        return value;
      }
      return value?.trim().length > 0;
    });

    return (
      <Tbody>
        <Tr key="empty">
          <Td colSpan={columns.length}>
            {errors && errors.length > 0 ? (
              <EmptyState
                headingLevel="h4"
                icon={ErrorCircleOIcon}
                titleText={errors[0].title}
              >
                <EmptyStateBody>{errors[0].detail}</EmptyStateBody>
              </EmptyState>
            ) : isFiltered ? (
              <EmptyState
                headingLevel="h4"
                icon={SearchIcon}
                titleText={t('common.noResultsFound')}
              >
                <EmptyStateBody>
                  {t('common.noResultsFoundDescription')}
                </EmptyStateBody>
              </EmptyState>
            ) : (
              <EmptyState
                headingLevel="h4"
                icon={CubesIcon}
                titleText={t('common.noData')}
              >
                <EmptyStateBody>{t('common.noDataDescription')}</EmptyStateBody>
              </EmptyState>
            )}
          </Td>
        </Tr>
      </Tbody>
    );
  }, [errors, filters, columns, t]);

  const headLoading = useMemo(
    () => <SkeletonTableHead columns={columns} />,
    [columns],
  );

  const bodyLoading = useMemo(
    () => (
      <SkeletonTableBody
        rowsCount={perPage ?? DEFAULT_PAGE_SIZE}
        columnsCount={columns.length}
      />
    ),
    [perPage, columns.length],
  );

  const serializableFilters = dataFilters
    ? Object.entries(dataFilters).filter(
        ([, filter]) => filter.type !== 'toggle',
      )
    : [];

  const toggleFilters = dataFilters
    ? Object.entries(dataFilters).filter(
        ([, filter]) => filter.type === 'toggle',
      )
    : [];

  return (
    <DataViewEventsProvider>
      <DataView ouiaId={`${ouiaIdPrefix}-dataview`} activeState={activeState}>
        {/* Toolbar with filters and pagination */}
        <DataViewToolbar
          ouiaId={`${ouiaIdPrefix}-toolbar`}
          clearAllFilters={handleClearAllFilters}
          filters={
            serializableFilters.length > 0 && (
              <>
                <DataViewFilters
                  ouiaId={`${ouiaIdPrefix}-filters`}
                  onChange={handleFilterChange}
                  values={filters}
                >
                  {serializableFilters
                    .map(([name, filter]) => {
                      if (filter.type === 'checkbox') {
                        return (
                          <DataViewCheckboxFilter
                            key={`filter-${name}`}
                            ouiaId={`${ouiaIdPrefix}-filter-value`}
                            filterId={name}
                            title={filter.title}
                            chipTitle={filter.chipLabel}
                            placeholder={filter.placeholder}
                            value={
                              Array.isArray(filters[name])
                                ? (filters[name] as string[])
                                : []
                            }
                            options={filter.options.map((option) => ({
                              label: option.label,
                              value: option.value,
                            }))}
                            onChange={(_event, newValues) =>
                              onSetFilters({ [name]: newValues ?? [] })
                            }
                          />
                        );
                      }

                      if (filter.type === 'text') {
                        return (
                          <TextFilterWrapper
                            key={`filter-${name}`}
                            ouiaId={`${ouiaIdPrefix}-filter-value`}
                            filterId={name}
                            title={filter.title}
                            placeholder={filter.placeholder}
                            pendingFilters={pendingFilters}
                            setPendingFilters={setPendingFilters}
                            onSetFilters={onSetFilters}
                          />
                        );
                      }
                    })
                    .filter((entry) => entry !== undefined)}
                </DataViewFilters>
                {toggleFilters.map(([name, filter]) => (
                  <ToggleFilter
                    key={`filter-${name}`}
                    ouiaId={`${ouiaIdPrefix}-filter-${name}-toggle`}
                    filterId={name}
                    filter={filter as ResourceListToggleFilterConfig}
                    isChecked={String(filters[name]) === 'true'}
                    onChange={(checked) => onSetFilters({ [name]: checked })}
                  />
                ))}
              </>
            )
          }
          pagination={paginationControl}
        />

        {/* Table view */}
        <DataViewTable
          aria-label={ariaLabel}
          variant="compact"
          ouiaId={`${ouiaIdPrefix}-table`}
          columns={columns}
          rows={rows}
          isExpandable={expandedRows.length > 0}
          expandedRows={expandedRows}
          headStates={{
            [DataViewState.loading]: headLoading,
          }}
          bodyStates={{
            [DataViewState.error]: emptyBody,
            [DataViewState.empty]: emptyBody,
            [DataViewState.loading]: bodyLoading,
          }}
        />

        {/* Bottom pagination */}
        <DataViewToolbar pagination={paginationControl} />
      </DataView>
    </DataViewEventsProvider>
  );
}
