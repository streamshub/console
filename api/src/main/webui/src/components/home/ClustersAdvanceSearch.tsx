import { useEffect, useRef, useState } from "react";
import { useTranslation } from "react-i18next";
import {
  ActionList,
  ActionListGroup,
  ActionListItem,
  Button,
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
  Popper,
  SearchInput,
  Select,
  SelectList,
  SelectOption,
} from "@patternfly/react-core";
import { ClusterSearchParams, ClusterType } from "@/api/types";

const ALL = "all";

type Proxy = { id: string; name: string };

const TYPE_TO_TOKEN: Record<ClusterType, string> = {
  physical: "kafka",
  virtual: "virtual",
};

function tokenToType(token: string): ClusterType | undefined {
  if (token === "kafka" || token === "physical") return "physical";
  if (token === "virtual") return "virtual";
  return undefined;
}

interface Parsed {
  name?: string;
  type?: ClusterType;
  namespace?: string;
  proxy?: string;
}

interface Option {
  value: string;
  label: string;
  color?: LabelProps["color"];
}

interface ClustersAdvancedSearchProps {
  filters: ClusterSearchParams;
  onSearch: (params: ClusterSearchParams) => void;
  namespaces: string[];
  hasVirtualClusters: boolean;
  proxies: Proxy[];
}

function buildSearchString(p: Parsed, proxies: Proxy[]): string {
  const parts: string[] = [];
  if (p.type) parts.push(`type=${TYPE_TO_TOKEN[p.type]}`);
  if (p.namespace) parts.push(`namespace=${p.namespace}`);
  if (p.proxy) {
    const proxyName = proxies.find((x) => x.id === p.proxy)?.name ?? p.proxy;
    parts.push(`proxy=${proxyName}`);
  }
  if (p.name) parts.push(p.name);
  return parts.join(" ");
}

function parseSearchString(value: string, proxies: Proxy[]): Parsed {
  const result: Parsed = {};
  const words: string[] = [];

  for (const token of value.split(/\s+/).filter(Boolean)) {
    const match = token.match(/^(type|namespace|proxy)=(.+)$/);
    if (!match) {
      words.push(token);
      continue;
    }
    const [, key, v] = match;
    if (key === "type") {
      const type = tokenToType(v);
      if (type) {
        result.type = type;
      } else {
        words.push(token);
      }
    } else if (key === "namespace") {
      result.namespace = v;
    } else {
      result.proxy = proxies.find((p) => p.name === v || p.id === v)?.id ?? v;
    }
  }

  result.name = words.join(" ") || undefined;
  return result;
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
      popperProps={{ appendTo: "inline" }}
      toggle={(toggleRef) => (
        <MenuToggle
          ref={toggleRef}
          aria-label={ariaLabel}
          onClick={() => setIsOpen(!isOpen)}
          isExpanded={isOpen}
          style={{ width: "100%" }}
        >
          {selected ? <OptionContent option={selected} /> : value}
        </MenuToggle>
      )}
    >
      <SelectList>
        {options.map((o) => (
          <SelectOption
            key={o.value}
            value={o.value}
            isSelected={o.value === value}
          >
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
  namespaces,
  hasVirtualClusters,
  proxies,
}: ClustersAdvancedSearchProps) {
  const { t } = useTranslation();
  const [isExpanded, setIsExpanded] = useState(false);

  const appliedString = buildSearchString(
    {
      name: filters.name,
      type: filters.type,
      namespace: filters.namespace,
      proxy: filters.proxy,
    },
    proxies,
  );
  const [inputValue, setInputValue] = useState(appliedString);

  const [prevApplied, setPrevApplied] = useState(appliedString);
  if (prevApplied !== appliedString) {
    setPrevApplied(appliedString);
    setInputValue(appliedString);
  }

  const parsed = parseSearchString(inputValue, proxies);

  const anchorRef = useRef<HTMLDivElement>(null);
  const paneRef = useRef<HTMLDivElement>(null);
  const isInitialMount = useRef(true);

  const focusSearchInput = () =>
    anchorRef.current?.querySelector<HTMLInputElement>("input")?.focus();

  useEffect(() => {
    if (isInitialMount.current) {
      isInitialMount.current = false;
      return;
    }
    if (isExpanded) {
      const id = setTimeout(() => {
        paneRef.current?.querySelector<HTMLElement>("button")?.focus();
      }, 0);
      return () => clearTimeout(id);
    }
    focusSearchInput();
  }, [isExpanded]);

  useEffect(() => {
    if (!isExpanded) return;

    const handleKeys = (event: KeyboardEvent) => {
      const pane = paneRef.current;
      if (!pane || !pane.contains(event.target as Node)) return;

      if (event.key === "Escape") {
        if ((event.target as HTMLElement).closest('[role="listbox"]')) return;
        setIsExpanded(false);
        return;
      }

      if (
        event.key === "Tab" &&
        !event.shiftKey &&
        pane.querySelector("button[type=reset]") === event.target
      ) {
        setIsExpanded(false);
      }
    };

    const handleClickOutside = (event: MouseEvent) => {
      if (paneRef.current && !event.composedPath().includes(paneRef.current)) {
        setIsExpanded(false);
      }
    };

    window.addEventListener("keydown", handleKeys);
    window.addEventListener("click", handleClickOutside);
    return () => {
      window.removeEventListener("keydown", handleKeys);
      window.removeEventListener("click", handleClickOutside);
    };
  }, [isExpanded]);

  const typeOptions: Option[] = [
    { value: ALL, label: t("kafka.filter.all") },
    { value: "physical", label: t("kafka.kafkaCluster"), color: "blue" },
    ...(hasVirtualClusters
      ? [
          {
            value: "virtual",
            label: t("kafka.virtualCluster"),
            color: "purple" as const,
          },
        ]
      : []),
  ];

  const namespaceOptions: Option[] = [
    { value: ALL, label: t("kafka.filter.all") },
    ...namespaces.map((p) => ({ value: p, label: p })),
  ];

  const proxyOptions: Option[] = [
    { value: ALL, label: t("kafka.filter.all") },
    ...proxies.map((p) => ({ value: p.id, label: p.name })),
  ];

  const patch = (change: Partial<Parsed>) =>
    setInputValue(buildSearchString({ ...parsed, ...change }, proxies));

  const onSubmit = (event?: React.SyntheticEvent) => {
    event?.preventDefault();
    onSearch({
      ...filters,
      name: parsed.name,
      type: parsed.type,
      namespace: parsed.namespace,
      proxy: parsed.proxy,
    });
    setIsExpanded(false);
  };

  const onReset = () => setInputValue("");

  const onClear = () => {
    setInputValue("");
    onSearch({
      ...filters,
      name: undefined,
      type: undefined,
      namespace: undefined,
      proxy: undefined,
    });
  };

  const searchInput = (
    <SearchInput
      aria-label={t("kafka.filterByName")}
      placeholder={t("kafka.filterByName")}
      value={inputValue}
      onChange={(_, v) => setInputValue(v)}
      onSearch={(e) => onSubmit(e)}
      onClear={onClear}
      onToggleAdvancedSearch={(e, isOpen) => {
        e.stopPropagation();
        setIsExpanded(!!isOpen);
      }}
      isAdvancedSearchOpen={isExpanded}
    />
  );

  const advancedPanel = (
    <div ref={paneRef} role="dialog" aria-label={t("common.filter.label")}>
      <Panel variant="raised">
        <PanelMain>
          <PanelMainBody>
            <Form onSubmit={onSubmit} isHorizontal>
              <FormSection title={t("common.filter.label")}>
                <Grid hasGutter>
                  <GridItem>
                    <FormGroup label={t("kafka.filter.type")}>
                      <FilterSelect
                        ariaLabel={t("kafka.filter.type")}
                        value={parsed.type ?? ALL}
                        options={typeOptions}
                        onChange={(v) =>
                          patch({
                            type: v === ALL ? undefined : (v as ClusterType),
                          })
                        }
                      />
                    </FormGroup>
                  </GridItem>

                  <GridItem>
                    <FormGroup label={t("kafka.filter.namespace")}>
                      <FilterSelect
                        ariaLabel={t("kafka.filter.namespace")}
                        value={parsed.namespace ?? ALL}
                        options={namespaceOptions}
                        onChange={(v) =>
                          patch({ namespace: v === ALL ? undefined : v })
                        }
                      />
                    </FormGroup>
                  </GridItem>

                  {proxies.length > 0 && (
                    <GridItem>
                      <FormGroup label={t("kafka.kroxyliciousDeployment")}>
                        <FilterSelect
                          ariaLabel={t("kafka.kroxyliciousDeployment")}
                          value={parsed.proxy ?? ALL}
                          options={proxyOptions}
                          onChange={(v) =>
                            patch({ proxy: v === ALL ? undefined : v })
                          }
                        />
                      </FormGroup>
                    </GridItem>
                  )}
                </Grid>
              </FormSection>

              <FormGroup>
                <ActionList>
                  <ActionListGroup>
                    <ActionListItem>
                      <Button variant="primary" type="submit">
                        {t("common.submit")}
                      </Button>
                    </ActionListItem>
                    <ActionListItem>
                      <Button variant="link" type="reset" onClick={onReset}>
                        {t("common.reset")}
                      </Button>
                    </ActionListItem>
                  </ActionListGroup>
                </ActionList>
              </FormGroup>
            </Form>
          </PanelMainBody>
        </PanelMain>
      </Panel>
    </div>
  );

  return (
    <div ref={anchorRef} style={{ position: "relative", width: "35%" }}>
      <Popper
        trigger={searchInput}
        popper={advancedPanel}
        popperRef={paneRef}
        isVisible={isExpanded}
        enableFlip={false}
        appendTo={() => anchorRef.current as HTMLElement}
      />
    </div>
  );
}
