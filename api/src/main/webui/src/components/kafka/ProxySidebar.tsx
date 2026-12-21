/**
 * Kroxylicious Proxy Sidebar Navigation
 * Provides navigation for an individual Kroxylicious proxy's pages
 */
import {
  Content,
  Flex,
  FlexItem,
  Label,
  Nav,
  NavItem,
  NavList,
  PageSidebar,
  PageSidebarBody,
  Truncate,
} from '@patternfly/react-core';
import { useTranslation } from 'react-i18next';
import { NavLink, useParams, useLocation } from 'react-router';
import { useAppLayout } from '@/components/app/AppLayoutProvider';
import { useKafkaProxy } from '@/api/hooks/useKafkaProxies';

interface NavItemConfig {
  id: string;
  label: string;
  path: string;
}

export function ProxySidebar() {
  const { t } = useTranslation();
  const { proxyId } = useParams<{ proxyId: string }>();
  const { sidebarExpanded } = useAppLayout();
  const location = useLocation();
  const { data } = useKafkaProxy(proxyId);
  const proxy = data?.data;

  const navItems: NavItemConfig[] = [
    {
      id: 'overview',
      label: t('kroxyliciousProxy.overview'),
      path: `/kroxylicious/${proxyId}/overview`,
    },
  ];

  return (
    <PageSidebar isSidebarOpen={sidebarExpanded}>
      <PageSidebarBody>
        <Flex
          direction={{ default: 'column' }}
          flexWrap={{ default: 'nowrap' }}
          spaceItems={{ default: 'spaceItemsSm' }}
        >
          <FlexItem style={{ minWidth: 0 }}>
            <Content component='h2'>
              <Truncate content={proxy?.attributes.name ?? ''} />
            </Content>
          </FlexItem>
          <FlexItem>
            <Label color='green' isCompact>
              {t('kroxyliciousProxy.label')}
            </Label>
          </FlexItem>
        </Flex>

        <Nav aria-label={t('common.navigation')}>
          <NavList>
            {navItems.map((item) => (
              <NavItem
                key={item.id}
                itemId={item.id}
                isActive={location.pathname.startsWith(item.path)}
              >
                <NavLink to={item.path}>{item.label}</NavLink>
              </NavItem>
            ))}
          </NavList>
        </Nav>
      </PageSidebarBody>
    </PageSidebar>
  );
}
