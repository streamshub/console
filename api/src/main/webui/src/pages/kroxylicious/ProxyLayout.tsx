/**
 * Kroxylicious Layout - Wrapper for Kroxylicious proxy pages
 */
import { Outlet, useParams, Link } from 'react-router';
import { useTranslation } from 'react-i18next';
import {
  Breadcrumb,
  BreadcrumbItem,
  Page,
  PageSection,
  EmptyState,
  EmptyStateBody,
  Spinner,
  Title,
} from '@patternfly/react-core';
import { HomeIcon } from '@patternfly/react-icons';
import { usePageTitle } from '@/hooks';
import { useKafkaProxy } from '@/api/hooks/useKafkaProxies';
import { AppMasthead } from '@/components/app/AppMasthead';
import { ProxySidebar } from '@/components/kafka/ProxySidebar';

export function ProxyLayout() {
  const { t } = useTranslation();
  const { proxyId } = useParams<{ proxyId: string }>();
  usePageTitle();

  const { data, isLoading, error } = useKafkaProxy(proxyId);

  if (isLoading) {
    return (
      <Page masthead={<AppMasthead showSidebarToggle={false} />}>
        <PageSection>
          <EmptyState>
            <Spinner size='xl' />
            <Title headingLevel='h1' size='lg'>
              {t('common.loading')}
            </Title>
          </EmptyState>
        </PageSection>
      </Page>
    );
  }

  if (error) {
    return (
      <Page masthead={<AppMasthead showSidebarToggle={false} />}>
        <PageSection>
          <EmptyState>
            <Title headingLevel='h1' size='lg'>
              {t('common.error')}
            </Title>
            <EmptyStateBody>{error.message}</EmptyStateBody>
          </EmptyState>
        </PageSection>
      </Page>
    );
  }

  const proxyName = data?.data?.attributes.name || proxyId || '';

  const breadcrumb = (
    <Breadcrumb ouiaId='breadcrumb-trail'>
      <BreadcrumbItem>
        <Link to='/'>
          <HomeIcon />
        </Link>
      </BreadcrumbItem>
      <BreadcrumbItem>
        <Link to={`/kroxylicious/${proxyId}/overview`}>{proxyName}</Link>
      </BreadcrumbItem>
      <BreadcrumbItem isActive>{t('kafka.overview')}</BreadcrumbItem>
    </Breadcrumb>
  );

  return (
    <Page
      masthead={
        <AppMasthead showSidebarToggle={true} showUserDropdown={false} />
      }
      sidebar={<ProxySidebar />}
      breadcrumb={breadcrumb}
      isBreadcrumbWidthLimited
    >
      <Outlet />
    </Page>
  );
}
