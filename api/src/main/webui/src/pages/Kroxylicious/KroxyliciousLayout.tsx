/**
 * Kroxylicious Layout - Wrapper for Kroxylicious proxy pages
 */

import { Outlet, useParams, Link } from "react-router";
import { useTranslation } from "react-i18next";
import { usePageTitle } from "@/hooks";
import {
  Breadcrumb,
  BreadcrumbItem,
  EmptyState,
  EmptyStateBody,
  Page,
  PageSection,
  Spinner,
  Title,
} from "@patternfly/react-core";
import { HomeIcon } from "@patternfly/react-icons";
import { useKafkaProxy } from "@/api/hooks/useKafkaProxies";
import { ApiError } from "@/api/client";
import { AppMasthead } from "@/components/app/AppMasthead";
import { KroxyliciousSidebar } from "@/components/kroxyliciousProxy/KroxyliciousSidebar";

export function KroxyliciousLayout() {
  const { t } = useTranslation();
  const { proxyId } = useParams<{ proxyId: string }>();

  usePageTitle();

  const { isLoading, error } = useKafkaProxy(proxyId);

  if (isLoading) {
    return (
      <Page masthead={<AppMasthead showSidebarToggle={false} />}>
        <PageSection>
          <EmptyState>
            <Spinner size="xl" />
            <Title headingLevel="h1" size="lg">
              {t("common.loading")}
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
            <Title headingLevel="h1" size="lg">
              {error instanceof ApiError && error.status === 404
                ? t("kroxyliciousProxy.notFound")
                : t("common.error")}
            </Title>
            <EmptyStateBody>
              {error instanceof ApiError && error.status === 404
                ? t("kroxyliciousProxy.notFoundDescription")
                : error.message}
            </EmptyStateBody>
          </EmptyState>
        </PageSection>
      </Page>
    );
  }

  const breadcrumb = (
    <Breadcrumb ouiaId="breadcrumb-trail">
      <BreadcrumbItem>
        <Link to="/" aria-label={t("common.home")}>
          <HomeIcon />
        </Link>
      </BreadcrumbItem>
      <BreadcrumbItem isActive>
        {t("kroxyliciousProxy.overview")}
      </BreadcrumbItem>
    </Breadcrumb>
  );

  return (
    <Page
      data-ouia-component-id="kroxylicious-overview-page"
      masthead={<AppMasthead showSidebarToggle={true} />}
      sidebar={<KroxyliciousSidebar />}
      breadcrumb={breadcrumb}
      isBreadcrumbWidthLimited
    >
      <Outlet />
    </Page>
  );
}
