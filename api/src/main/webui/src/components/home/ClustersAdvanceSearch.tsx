import { useCallback, useLayoutEffect, useRef, useState } from 'react';
import { createPortal } from 'react-dom';
import { useTranslation } from 'react-i18next';
import {
  Form,
  FormGroup,
  FormSection,
  Grid,
  GridItem,
  Label,
  LabelProps,
  MenuToggle,
  Panel,
  PanelMain,
  PanelMainBody,
  SearchInput,
  Select,
  SelectList,
  SelectOption,
} from '@patternfly/react-core';
import { ClusterSearchParams } from '@/api/types';

const ALL = 'all';

interface Option {
  value: string;
  label: string;
  color?: LabelProps['color'];
}

interface ClustersAdvancedSearchProps {
  filters: ClusterSearchParams;
  onSearch: (params: ClusterSearchParams) => void;
  projects: string[];
  hasVirtualClusters: boolean;
  proxies: { id: string; name: string }[];
}

function OptionContent({ option }: { option: Option }) {
  return option.color ? (
    <Label color={option.color} isCompact>
      {option.label}
    </Label>
  ) : (
    <>{option.label}</>
  );
}

function FilterSelect({
  value,
  options,
  onChange,
  ariaLabel,
}: {
  value: string;
  options: Option[];
  onChange: (value: string) => void;
  ariaLabel: string;
}) {
  const [isOpen, setIsOpen] = useState(false);
  const selected = options.find((o) => o.value === value);

  return (
    <Select
      isOpen={isOpen}
      onOpenChange={setIsOpen}
      isScrollable
      selected={value}
      onSelect={(_, v) => {
        onChange(String(v));
        setIsOpen(false);
      }}
      toggle={(toggleRef) => (
        <MenuToggle
          ref={toggleRef}
          aria-label={ariaLabel}
          onClick={() => setIsOpen(!isOpen)}
          isExpanded={isOpen}
          style={{ width: '100%' }}
        >
          {selected ? <OptionContent option={selected} /> : value}
        </MenuToggle>
      )}
    >
      <SelectList>
        {options.map((o) => (
          <SelectOption key={o.value} value={o.value} isSelected={o.value === value}>
            <OptionContent option={o} />
          </SelectOption>
        ))}
      </SelectList>
    </Select>
  );
}

export function ClustersAdvancedSearch({
  filters,
  onSearch,
  projects,
  hasVirtualClusters,
  proxies,
}: ClustersAdvancedSearchProps) {
  const { t } = useTranslation();
  const [isExpanded, setIsExpanded] = useState(false);
  const [searchText, setSearchText] = useState(filters.name ?? '');

  const anchorRef = useRef<HTMLDivElement>(null);
  const [panelStyle, setPanelStyle] = useState<React.CSSProperties>({});

  const updatePanelPosition = useCallback(() => {
    if (!anchorRef.current) return;
    const rect = anchorRef.current.getBoundingClientRect();
    const top = rect.bottom + 8;
    setPanelStyle({
      position: 'fixed',
      top,
      left: rect.left,
      width: rect.width,
      maxHeight: `calc(100vh - ${top}px - 16px)`,
      overflowY: 'auto',
      zIndex: 9999,
    });
  }, []);

  useLayoutEffect(() => {
    if (!isExpanded) return;
    updatePanelPosition();
    window.addEventListener('scroll', updatePanelPosition, true);
    window.addEventListener('resize', updatePanelPosition);
    return () => {
      window.removeEventListener('scroll', updatePanelPosition, true);
      window.removeEventListener('resize', updatePanelPosition);
    };
  }, [isExpanded, updatePanelPosition]);

  const typeOptions: Option[] = [
    { value: ALL, label: t('kafka.filter.all') },
    { value: 'kafka', label: t('kafka.kafkaCluster'), color: 'blue' },
    ...(hasVirtualClusters
      ? [
        {
          value: 'virtual',
          label: t('kafka.virtualCluster'),
          color: 'purple' as const,
        },
      ]
      : []),
  ];

  const projectOptions: Option[] = [
    { value: ALL, label: t('kafka.filter.all') },
    ...projects.map((p) => ({ value: p, label: p })),
  ];

  const proxyOptions: Option[] = [
    { value: ALL, label: t('kafka.filter.all') },
    ...proxies.map((p) => ({ value: p.id, label: p.name })),
  ];

  const update = (patch: Partial<ClusterSearchParams>) =>
    onSearch({ ...filters, ...patch });

  const applyName = (value: string) => {
    const name = value.trim() || undefined;
    setSearchText(name ?? '');
    update({ name });
  };

  return (
    <div ref={anchorRef} style={{ position: 'relative', width: '100%' }}>
      <SearchInput
        aria-label={t('kafka.filterByName')}
        placeholder={t('kafka.filterByName')}
        value={searchText}
        onChange={(_, v) => setSearchText(v)}
        onSearch={(_, v) => applyName(v)}
        onClear={() => applyName('')}
        onToggleAdvancedSearch={() => setIsExpanded(!isExpanded)}
        isAdvancedSearchOpen={isExpanded}
      />

      {isExpanded &&
        createPortal(
          <Panel variant="raised" style={panelStyle}>
            <PanelMain>
              <PanelMainBody>
                <Form onSubmit={(e) => e.preventDefault()} isHorizontal>
                  <FormSection title={t('common.filter.label')}>
                    <Grid hasGutter>
                      <GridItem>
                        <FormGroup label={t('kafka.filter.type')}>
                          <FilterSelect
                            ariaLabel={t('kafka.filter.type')}
                            value={filters.type ?? ALL}
                            options={typeOptions}
                            onChange={(v) =>
                              update({
                                type: v === ALL ? undefined : (v as 'kafka' | 'virtual'),
                              })
                            }
                          />
                        </FormGroup>
                      </GridItem>

                      <GridItem>
                        <FormGroup label={t('kafka.filter.project')}>
                          <FilterSelect
                            ariaLabel={t('kafka.filter.project')}
                            value={filters.project ?? ALL}
                            options={projectOptions}
                            onChange={(v) =>
                              update({ project: v === ALL ? undefined : v })
                            }
                          />
                        </FormGroup>
                      </GridItem>

                      {/* Not shown when no Kroxylicious deployments are connected */}
                      {proxies.length > 0 && (
                        <GridItem>
                          <FormGroup label={t('kafka.kroxyliciousDeployment')}>
                            <FilterSelect
                              ariaLabel={t('kafka.kroxyliciousDeployment')}
                              value={filters.proxy ?? ALL}
                              options={proxyOptions}
                              onChange={(v) =>
                                update({ proxy: v === ALL ? undefined : v })
                              }
                            />
                          </FormGroup>
                        </GridItem>
                      )}
                    </Grid>
                  </FormSection>
                </Form>
              </PanelMainBody>
            </PanelMain>
          </Panel>,
          document.body
        )}
    </div>
  );
}