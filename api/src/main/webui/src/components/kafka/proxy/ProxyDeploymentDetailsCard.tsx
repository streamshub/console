/**
 * Proxy Deployment Details Card
 *
 * Shows the KafkaProxy deployment's status, name, and configured CPU/memory
 * limits.
 */
import {
  Card,
  CardBody,
  CardTitle,
  Content,
  Divider,
  Flex,
  FlexItem,
  Grid,
  GridItem,
  Icon,
  Skeleton,
  Title,
} from '@patternfly/react-core';
import { useTranslation } from 'react-i18next';
import { KafkaProxy } from '@/api/types';
import {
  CheckCircleIcon,
  ExclamationCircleIcon,
  ExclamationTriangleIcon,
} from '@patternfly/react-icons';
import { getProxyStatus, ProxyStatus } from '@/utils/proxy';

interface ProxyDetailsCardProps {
  proxy?: KafkaProxy;
  isLoading?: boolean;
}

function StatusIcon({ status }: { status?: ProxyStatus }) {
  switch (status) {
    case 'Ready':
      return (
        <Icon status='success'>
          <CheckCircleIcon />
        </Icon>
      );
    case 'NotReady':
      return (
        <Icon status='danger'>
          <ExclamationCircleIcon />
        </Icon>
      );
    default:
      return (
        <Icon status='warning'>
          <ExclamationTriangleIcon />
        </Icon>
      );
  }
}

export function ProxyDeploymentDetailsCard({
  proxy,
  isLoading = false,
}: ProxyDetailsCardProps) {
  const { t } = useTranslation();
  const na = t('common.notAvailable', 'N/A');

  const status = getProxyStatus(proxy);
  const limits = proxy?.attributes.resources?.limits;

  return (
    <Card>
      <CardTitle>{t('kroxyliciousProxy.deploymentDetails')}</CardTitle>
      <Divider />
      <CardBody>
        <Flex
          direction={{ default: 'column' }}
          spaceItems={{ default: 'spaceItemsMd' }}
        >
          <Flex
            flexWrap={{ default: 'wrap', sm: 'nowrap' }}
            spaceItems={{ default: 'spaceItemsMd' }}
            justifyContent={{ default: 'justifyContentCenter' }}
            style={{ textAlign: 'center' }}
          >
            {/* Proxy Status Section */}
            <Flex
              direction={{ default: 'column' }}
              alignSelf={{ default: 'alignSelfCenter' }}
              style={{ minWidth: '200px' }}
            >
              <FlexItem className='pf-v6-u-py-md'>
                {isLoading ? (
                  <>
                    <Icon status='success'>
                      <Skeleton shape='circle' width='1rem' />
                    </Icon>
                    <Skeleton width='100%' />
                    <Skeleton
                      width='50%'
                      height='0.7rem'
                      style={{ display: 'inline-block' }}
                    />
                  </>
                ) : (
                  <>
                    <StatusIcon status={status} />
                    <Title headingLevel='h2'>
                      {proxy?.attributes.name ?? na}
                    </Title>
                    <Content>
                      <Content component='small'>
                        {status
                          ? t(`kroxyliciousProxy.status.${status}`)
                          : na}
                      </Content>
                    </Content>
                  </>
                )}
              </FlexItem>
            </Flex>

            <Divider orientation={{ default: 'horizontal', sm: 'vertical' }} />

            {/* Resource Limits Section */}
            <Flex
              direction={{ default: 'column' }}
              alignSelf={{ default: 'alignSelfCenter' }}
              flex={{ default: 'flex_1' }}
              style={{ minWidth: '200px', textAlign: 'center' }}
            >
              <Grid>
                {/* CPU limit */}
                <GridItem span={12} xl={6}>
                  <div className='pf-v6-u-font-size-xl'>
                    {isLoading ? <Skeleton /> : (limits?.cpu ?? na)}
                  </div>
                  <Content>
                    <Content component='small'>
                      {t('kroxyliciousProxy.cpuLimit')}
                    </Content>
                  </Content>
                </GridItem>

                {/* Memory limit */}
                <GridItem span={12} xl={6}>
                  <div className='pf-v6-u-font-size-xl'>
                    {isLoading ? <Skeleton /> : (limits?.memory ?? na)}
                  </div>
                  <Content>
                    <Content component='small'>
                      {t('kroxyliciousProxy.memoryLimit')}
                    </Content>
                  </Content>
                </GridItem>
              </Grid>
            </Flex>
          </Flex>
        </Flex>
      </CardBody>
    </Card>
  );
}
