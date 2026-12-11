import { useState } from "react";
import { useTranslation } from "react-i18next";
import {
  ClipboardCopyButton,
  CodeBlock,
  CodeBlockAction,
  CodeBlockCode,
  DrawerActions,
  DrawerCloseButton,
  DrawerHead,
  DrawerPanelBody,
  DrawerPanelContent,
  EmptyState,
  EmptyStateBody,
  Flex,
  FlexItem,
  Label,
  Title,
} from "@patternfly/react-core";
import { ProxyFilter } from "@/api/types";

interface FilterDefinitionPanelProps {
  filter?: ProxyFilter;
  typeLabel: string;
  onClose: () => void;
}

export function FilterDefinitionPanel({
  filter,
  typeLabel,
  onClose,
}: FilterDefinitionPanelProps) {
  const { t } = useTranslation();
  const [copied, setCopied] = useState(false);

  const onCopy = async () => {
    if (!filter?.manifest) return;
    await navigator.clipboard.writeText(filter.manifest);
    setCopied(true);
  };

  return (
    <DrawerPanelContent isResizable defaultSize="45%" minSize="300px">
      <DrawerHead>
        <Flex alignItems={{ default: "alignItemsCenter" }}>
          <FlexItem>
            <Title headingLevel="h2" size="xl">
              {filter?.name}
            </Title>
          </FlexItem>
          <FlexItem>
            <Label isCompact>{typeLabel}</Label>
          </FlexItem>
        </Flex>
        <DrawerActions>
          <DrawerCloseButton onClick={onClose} />
        </DrawerActions>
      </DrawerHead>
      <DrawerPanelBody>
        {!filter?.manifest ? (
          <EmptyState
            variant="xs"
            titleText={t("common.error")}
            headingLevel="h3"
          >
            <EmptyStateBody>
              {t("filters.definitionUnavailable")}
            </EmptyStateBody>
          </EmptyState>
        ) : (
          <CodeBlock
            actions={
              <CodeBlockAction>
                <ClipboardCopyButton
                  id="filter-yaml-copy"
                  textId="filter-yaml-code"
                  aria-label={t("common.copy", "Copy")}
                  onClick={onCopy}
                  exitDelay={copied ? 1500 : 600}
                  variant="plain"
                  onTooltipHidden={() => setCopied(false)}
                >
                  {copied
                    ? t("common.copied", "Copied")
                    : t("common.copy", "Copy")}
                </ClipboardCopyButton>
              </CodeBlockAction>
            }
          >
            <CodeBlockCode id="filter-yaml-code">
              {filter.manifest}
            </CodeBlockCode>
          </CodeBlock>
        )}
      </DrawerPanelBody>
    </DrawerPanelContent>
  );
}
