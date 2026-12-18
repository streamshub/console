/**
 * Kafka Cluster Sidebar Navigation
 * Provides navigation for individual Kafka cluster pages
 */

import { Content, Flex, FlexItem, Label, Nav, NavItem, NavList, PageSidebar, PageSidebarBody, Truncate } from '@patternfly/react-core';
import { useTranslation } from 'react-i18next';
import { NavLink, useParams, useLocation } from 'react-router';
import { useAppLayout } from '@/components/app/AppLayoutProvider';
import { useKafkaCluster } from '@/api/hooks/useKafkaClusters';
import { CLUSTER_TYPE_COLOR, isVirtualCluster } from '@/utils/virtualCluster';

interface NavItemConfig {
  id: string;
  label: string;
  path: string;
}

export function KafkaClusterSidebar() {
  const { t } = useTranslation();
  const { kafkaId } = useParams<{ kafkaId: string }>();
  const { sidebarExpanded } = useAppLayout();
  const location = useLocation();

  // Same fields as KafkaLayout, so both share one cached request
  const { data } = useKafkaCluster(kafkaId, {
    fields:
      'name,namespace,status,kafkaVersion,creationTimestamp,listeners,conditions',
  });
  const kafkaCluster = data?.data;
  const isVirtual = kafkaCluster ? isVirtualCluster(kafkaCluster) : false;
  // Kafka Connect and Kafka Users only apply to Kafka clusters. Wait for the
  // cluster to load so they do not flash up for a virtual cluster.
  const isKafka = kafkaCluster !== undefined && !isVirtual;

  const navItems: NavItemConfig[] = [
    {
      id: 'overview',
      label: t('kafka.clusterOverview'),
      path: `/kafka/${kafkaId}/overview`,
    },
    {
      id: 'topics',
      label: t('kafka.topics'),
      path: `/kafka/${kafkaId}/topics`,
    },
    ...(isVirtual
      ? [
          {
            id: 'filters',
            label: t('kafka.filters'),
            path: `/kafka/${kafkaId}/filters`,
          },
        ]
      : []),
    {
      id: 'nodes',
      label: t('kafka.nodes'),
      path: `/kafka/${kafkaId}/nodes`,
    },
    ...(isKafka
      ? [
          {
            id: 'connect',
            label: t('kafka.connect.title'),
            path: `/kafka/${kafkaId}/connect`,
          },
          {
            id: 'users',
            label: t('kafka.users'),
            path: `/kafka/${kafkaId}/users`,
          },
        ]
      : []),
    {
      id: 'groups',
      label: t('kafka.groups'),
      path: `/kafka/${kafkaId}/groups`,
    },
  ];

  const navigation = (
    <Nav aria-label={t('common.navigation')}>
      <NavList>
        {navItems.map((item) => {
          const isActive = location.pathname.startsWith(item.path);
          return (
            <NavItem key={item.id} itemId={item.id} isActive={isActive}>
              <NavLink to={item.path}>
                {item.label}
              </NavLink>
            </NavItem>
          );
        })}
      </NavList>
    </Nav>
  );

  return (
    <PageSidebar isSidebarOpen={sidebarExpanded}>
      <PageSidebarBody>
        {isVirtual && (
          <Flex
            direction={{ default: 'column' }}
            flexWrap={{ default: 'nowrap' }}
            spaceItems={{ default: 'spaceItemsSm' }}
          >
            <FlexItem style={{ minWidth: 0 }}>
              <Content component="h2">
                <Truncate
                  content={kafkaCluster?.attributes.name ?? kafkaId ?? ''}
                />
              </Content>
            </FlexItem>
            <FlexItem>
              <Label color={CLUSTER_TYPE_COLOR.virtual} isCompact>
                {t('kafka.virtualCluster')}
              </Label>
            </FlexItem>
          </Flex>
        )}
        {navigation}
      </PageSidebarBody>
    </PageSidebar>
  );
}
