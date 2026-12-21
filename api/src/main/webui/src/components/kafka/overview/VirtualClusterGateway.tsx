import { useTranslation } from 'react-i18next';
import {
  Card,
  CardBody,
  ClipboardCopy,
  EmptyState,
  EmptyStateBody,
  Flex,
  FlexItem,
  Icon,
  Stack,
  StackItem,
} from '@patternfly/react-core';
import { LockIcon, LockOpenIcon } from '@patternfly/react-icons';
import { VirtualClusterGateway } from '@/api/types';

function TlsIndicator({ protocol }: { protocol?: string | null }) {
  const { t } = useTranslation();

  if (protocol == null) return null;

  const tls = protocol === 'TLS';

  return (
    <Flex
      alignItems={{ default: 'alignItemsCenter' }}
      spaceItems={{ default: 'spaceItemsXs' }}
      flexWrap={{ default: 'nowrap' }}
    >
      <FlexItem>
        <Icon status={tls ? 'success' : 'danger'}>
          {tls ? <LockIcon /> : <LockOpenIcon />}
        </Icon>
      </FlexItem>
      <FlexItem>
        {tls
          ? t('ClusterConnectionDetails.tlsEnabled')
          : t('ClusterConnectionDetails.tlsDisabled')}
      </FlexItem>
    </Flex>
  );
}

export function VirtualClusterGateways({
  gateways,
}: {
  gateways: VirtualClusterGateway[];
}) {
  const { t } = useTranslation();

  if (gateways.length === 0) {
    return (
      <EmptyState
        variant='xs'
        titleText={t('ClusterConnectionDetails.noGateways')}
        headingLevel='h3'
      >
        <EmptyStateBody>
          {t('ClusterConnectionDetails.noGatewaysDescription')}
        </EmptyStateBody>
      </EmptyState>
    );
  }

  return (
    <Stack hasGutter>
      {gateways.map((gw) => (
        <StackItem key={gw.name}>
          <Card isCompact ouiaId={`gateway-${gw.name}`} variant='secondary'>
            <CardBody>
              <div>
                <div className='pf-v6-u-font-size-sm pf-v6-u-color-200'>
                  {t('ClusterConnectionDetails.gateway')}
                </div>
                <strong>{gw.name}</strong>
              </div>

              <Flex
                className='pf-v6-u-mt-md'
                alignItems={{ default: 'alignItemsCenter' }}
                spaceItems={{ default: 'spaceItemsMd' }}
              >
                <FlexItem>
                  <div>
                    <span>{t('ClusterConnectionDetails.endpoint')}</span>
                    <div>
                      <TlsIndicator protocol={gw.protocol} />
                    </div>
                  </div>
                </FlexItem>
              </Flex>

              <div className='pf-v6-u-mt-xs'>
                {gw.bootstrapServer ? (
                  <ClipboardCopy
                    isReadOnly
                    aria-label={`${gw.name} ${t('ClusterConnectionDetails.endpoint')}`}
                  >
                    {gw.bootstrapServer}
                  </ClipboardCopy>
                ) : (
                  <span>{t('ClusterConnectionDetails.gatewayPending')}</span>
                )}
              </div>
            </CardBody>
          </Card>
        </StackItem>
      ))}
    </Stack>
  );
}
