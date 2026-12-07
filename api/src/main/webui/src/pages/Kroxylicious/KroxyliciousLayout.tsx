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
  Page,
  PageSection,
  Spinner,
  Title,
} from "@patternfly/react-core";
import { HomeIcon } from "@patternfly/react-icons";
import { useKafkaProxy } from "@/api/hooks/useKafkaProxies";
import { AppMasthead } from "@/components/app/AppMasthead";
import { KroxyliciousSidebar } from "@/components/kroxyliciousProxy/KroxyliciousSidebar";

export function KroxyliciousLayout() {
  const { t } = useTranslation();
  const { proxyId } = useParams<{ proxyId: string }>();

  usePageTitle();

  const { isLoading } = useKafkaProxy(proxyId);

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

  const breadcrumb = (
    <Breadcrumb ouiaId="breadcrumb-trail">
      <BreadcrumbItem>
        <Link to="/" aria-label={t("common.home", "Home")}>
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
