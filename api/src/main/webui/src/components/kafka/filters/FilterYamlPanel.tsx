/**
 * Filter YAML Panel
 *
 * The read-only side panel shown when a filter in the chain is selected. It
 * renders the filter's manifest as YAML, with a copy action.
 *
 * TODO(#3175): replace this with the shared read-only YAML side panel once it
 * is built. It has the same contract: a selected resource's manifest as
 * read-only YAML. The manifest arrives as JSON: a value the console could not
 * read is an embedded JSON:API error rather than a manifest, and is shown as
 * an error in place of the YAML.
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
import { JsonApiError, ProxyFilter } from '@/api/types';
import { isJsonApiError } from '@/api/hooks/useVirtualCluster';

export interface FilterYamlPanelProps {
  /** The selected entry of the chain, or undefined when nothing is selected. */
  filter: ProxyFilter | undefined;
  /** The described filter (manifest included), once it has loaded. */
  described: ProxyFilter | undefined;
  isDescribing: boolean;
  describeError: unknown;
  onClose: () => void;
}

export function FilterYamlPanel({
  filter,
  described,
  isDescribing,
  describeError,
  onClose,
}: FilterYamlPanelProps) {
  const { t } = useTranslation();
  const [copied, setCopied] = useState(false);

  if (!filter) return null;

  const name = filter.attributes.name ?? filter.id;
  const manifest = described?.attributes.manifest;

  let content: React.ReactNode;
  if (isDescribing) {
    content = (
      <EmptyState>
        <Spinner size='lg' />
        <Title headingLevel='h4' size='md'>
          {t('common.loading')}
        </Title>
      </EmptyState>
    );
  } else if (describeError) {
    content = (
      <Alert
        variant='danger'
        isInline
        title={t('filtersPage.yaml.loadErrorTitle')}
      >
        {describeError instanceof Error
          ? describeError.message
          : t('filtersPage.yaml.loadErrorDescription')}
      </Alert>
    );
  } else if (isJsonApiError(manifest)) {
    content = <ManifestError error={manifest} />;
  } else if (!manifest) {
    content = (
      <EmptyState>
        <EmptyStateBody>{t('filtersPage.yaml.noManifest')}</EmptyStateBody>
      </EmptyState>
    );
  } else {
    const text = yaml.dump(manifest, { lineWidth: -1 });
    content = (
      <CodeBlock
        actions={
          <CodeBlockAction>
            <ClipboardCopyButton
              id={`filter-yaml-copy-${filter.id}`}
              aria-label={t('filtersPage.yaml.copyAriaLabel')}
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
                ? t('filtersPage.yaml.copied')
                : t('filtersPage.yaml.copy')}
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
 * A manifest the API could not read (for example, the user may see the filter
 * in the chain but not its `KafkaProtocolFilter` configuration).
 */
function ManifestError({ error }: { error: JsonApiError }) {
  return (
    <Alert
      variant='warning'
      isInline
      title={error.title ?? 'Unable to read filter'}
    >
      {error.detail}
    </Alert>
  );
}
