/**
 * Read-only YAML side panel.
 *
 * Shows the clean manifest of a Kubernetes resource as read-only YAML with a
 * copy action. Used by the proxy overview ("View configuration").
 *
 * The manifest arrives as JSON: a value the console could not read is an
 * embedded JSON:API error rather than a manifest, and is shown as an error in
 * place of the YAML.
 */
import { useState } from 'react';
import { useTranslation } from 'react-i18next';
import {
  Alert,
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
  Spinner,
  Title,
} from '@patternfly/react-core';
import yaml from 'js-yaml';
import { JsonApiError } from '@/api/types';
import { isJsonApiError } from '@/utils/jsonApi';

export interface YamlSidePanelProps {
  /** The resource's name, shown as the panel title. */
  name: string;
  /** The manifest as returned by the API. */
  manifest: unknown;
  isLoading?: boolean;
  /** The describe request itself failed. */
  error?: unknown;
  onClose: () => void;
  /** Prefix for the copy button's DOM id. */
  idPrefix?: string;
}

export function YamlSidePanel({
  name,
  manifest,
  isLoading = false,
  error,
  onClose,
  idPrefix = 'yaml',
}: YamlSidePanelProps) {
  const { t } = useTranslation();
  const [copied, setCopied] = useState(false);

  let content: React.ReactNode;
  if (isLoading) {
    content = (
      <EmptyState>
        <Spinner size='lg' />
        <Title headingLevel='h4' size='md'>
          {t('common.loading')}
        </Title>
      </EmptyState>
    );
  } else if (error) {
    content = (
      <Alert
        variant='danger'
        isInline
        title={t('yamlSidePanel.loadErrorTitle')}
      >
        {error instanceof Error
          ? error.message
          : t('yamlSidePanel.loadErrorDescription')}
      </Alert>
    );
  } else if (isJsonApiError(manifest)) {
    content = <ManifestError error={manifest} />;
  } else if (!manifest) {
    content = (
      <EmptyState>
        <EmptyStateBody>{t('yamlSidePanel.noManifest')}</EmptyStateBody>
      </EmptyState>
    );
  } else {
    const text = yaml.dump(manifest, { lineWidth: -1 });
    content = (
      <CodeBlock
        actions={
          <CodeBlockAction>
            <ClipboardCopyButton
              id={`${idPrefix}-copy`}
              aria-label={t('yamlSidePanel.copyAriaLabel')}
              onClick={() => {
                navigator.clipboard.writeText(text);
                setCopied(true);
              }}
              exitDelay={copied ? 1500 : 600}
              maxWidth='110px'
              variant='plain'
              onTooltipHidden={() => setCopied(false)}
            >
              {copied
                ? t('yamlSidePanel.copied')
                : t('yamlSidePanel.copy')}
            </ClipboardCopyButton>
          </CodeBlockAction>
        }
      >
        <CodeBlockCode>{text}</CodeBlockCode>
      </CodeBlock>
    );
  }

  return (
    <DrawerPanelContent>
      <DrawerHead>
        <Title headingLevel='h3' size='lg'>
          {name}
        </Title>
        <DrawerActions>
          <DrawerCloseButton onClick={onClose} />
        </DrawerActions>
      </DrawerHead>
      <DrawerPanelBody>{content}</DrawerPanelBody>
    </DrawerPanelContent>
  );
}

/**
 * A manifest the API could not read (for example, the user may see the
 * resource but not its configuration).
 */
function ManifestError({ error }: { error: JsonApiError }) {
  return (
    <Alert
      variant='warning'
      isInline
      title={error.title ?? 'Unable to read configuration'}
    >
      {error.detail}
    </Alert>
  );
}
