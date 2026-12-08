import { ReactNode, useState } from "react";
import {
  Button,
  ClipboardCopyButton,
  CodeBlock,
  CodeBlockAction,
  CodeBlockCode,
  Content,
  Drawer,
  DrawerActions,
  DrawerCloseButton,
  DrawerContent,
  DrawerContentBody,
  DrawerHead,
  DrawerPanelBody,
  DrawerPanelContent,
  EmptyState,
  EmptyStateBody,
  Flex,
  FlexItem,
  PageSection,
  Skeleton,
  Title,
} from "@patternfly/react-core";
import { useTranslation } from "react-i18next";
import { useKafkaProxy } from "@/api/hooks/useKafkaProxies";

interface KroxyliciousOverviewProps {
  proxyId?: string;
  children?: ReactNode;
}

export function KroxyliciousOverview({
  proxyId,
  children,
}: KroxyliciousOverviewProps) {
  const { t } = useTranslation();
  const [isOpen, setIsOpen] = useState(false);
  const [copied, setCopied] = useState(false);

  const { data, isLoading } = useKafkaProxy(proxyId);
  const proxy = data?.data;
  const manifest = proxy?.attributes.manifest;

  const onCopy = async () => {
    if (!manifest) return;
    await navigator.clipboard.writeText(manifest);
    setCopied(true);
  };

  const panel = (
    <DrawerPanelContent isResizable defaultSize="45%" minSize="300px">
      <DrawerHead>
        <Title headingLevel="h2" size="xl">
          {t("kroxyliciousProxy.configurationTitle")}
        </Title>
        <DrawerActions>
          <DrawerCloseButton onClick={() => setIsOpen(false)} />
        </DrawerActions>
      </DrawerHead>
      <DrawerPanelBody>
        {isLoading ? (
          <>
            <Skeleton width="80%" />
            <Skeleton width="60%" />
            <Skeleton width="70%" />
          </>
        ) : !manifest ? (
          <EmptyState
            variant="xs"
            titleText={t("common.error")}
            headingLevel="h3"
          >
            <EmptyStateBody>
              {t("kroxyliciousProxy.configurationError")}
            </EmptyStateBody>
          </EmptyState>
        ) : (
          <CodeBlock
            actions={
              <CodeBlockAction>
                <ClipboardCopyButton
                  id="proxy-manifest-copy"
                  textId="proxy-manifest-code"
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
            <CodeBlockCode id="proxy-manifest-code">{manifest}</CodeBlockCode>
          </CodeBlock>
        )}
      </DrawerPanelBody>
    </DrawerPanelContent>
  );

  return (
    <Drawer isExpanded={isOpen}>
      <DrawerContent panelContent={panel}>
        <DrawerContentBody>
          <PageSection>
            <Flex
              justifyContent={{ default: "justifyContentSpaceBetween" }}
              alignItems={{ default: "alignItemsCenter" }}
            >
              <FlexItem>
                <Title headingLevel="h1" size="2xl">
                  {t("kroxyliciousProxy.header")}
                </Title>
                <Content component="p">
                  {t("kroxyliciousProxy.description")}
                </Content>
              </FlexItem>
              <FlexItem>
                <Button
                  ouiaId="proxy_configuration"
                  variant="primary"
                  onClick={() => setIsOpen(true)}
                  isDisabled={isOpen}
                >
                  {t("kroxyliciousProxy.viewConfiguration")}
                </Button>
              </FlexItem>
            </Flex>
          </PageSection>
          {children}
        </DrawerContentBody>
      </DrawerContent>
    </Drawer>
  );
}
