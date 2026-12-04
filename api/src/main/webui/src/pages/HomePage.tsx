/**
 * Home Page - Kafka Cluster Selection
 */

import { useState } from "react";
import { PageSection } from "@patternfly/react-core";
import { useKafkaClusters } from "../api/hooks/useKafkaClusters";
import { useMetadata } from "../api/hooks/useMetadata";
import { useShowLearning } from "../hooks/useShowLearning";
import { usePageTitle } from "@/hooks";
import { AppLayout } from "@/components/app/AppLayout";
import { ClustersDataView } from "@/components/home/ClustersDataView";
import { ResourceListParams } from "@/api/hooks/useResourceList";
import { LearningResource } from "@/components/home/LearningResource";
import { KroxyliciousDataView } from "@/components/home/KroxyliciousDataView";

export function HomePage() {
  usePageTitle();
  const [dataParams, setDataParams] = useState<ResourceListParams>({});
  const clusterResult = useKafkaClusters(dataParams);
  const { data: metadata } = useMetadata();
  const platform = metadata?.data?.attributes?.platform;
  const showLearning = useShowLearning();

  return (
    <AppLayout>
      <PageSection>
        <ClustersDataView
          clusterResult={clusterResult}
          onDataViewChange={setDataParams}
          platform={platform}
          filters={{
            name: undefined,
            type: undefined,
            project: undefined,
            proxy: undefined,
          }}
          onSearch={() => {}}
        />
      </PageSection>
      <PageSection>
        <KroxyliciousDataView proxies={[]} />
      </PageSection>
      {showLearning && (
        <PageSection>
          <LearningResource />
        </PageSection>
      )}
    </AppLayout>
  );
}
