/**
 * Home Page - Kafka Cluster Selection
 */

import { useState } from 'react';
import { useTranslation } from 'react-i18next';
import {
  PageSection,
  Skeleton,
} from '@patternfly/react-core';
import { useKafkaClusters } from '../api/hooks/useKafkaClusters';
import { useMetadata } from '../api/hooks/useMetadata';
import { useShowLearning } from '../hooks/useShowLearning';
import { usePageTitle } from '@/hooks';
import { AppLayout } from '@/components/app/AppLayout';
import { ClustersDataView } from '@/components/home/ClustersDataView';
import { ResourceListParams } from '@/api/hooks/useResourceList';
import { LearningResource } from '@/components/home/LearningResource';

export function HomePage() {
  const { t } = useTranslation();
  usePageTitle();
  const [dataParams, setDataParams] = useState<ResourceListParams>({});
  const clusterResult = useKafkaClusters(dataParams);
  const { data: metadata } = useMetadata();
  const totalCount = clusterResult.data?.meta?.page?.total;
  const platform = metadata?.data?.attributes?.platform;
  const showLearning = useShowLearning();
  
  return (
    <AppLayout>
      <PageSection variant="default">
        {platform && (
          <p>
            <strong>{t('common.platform', 'Platform')}:</strong> {platform}
          </p>
        )}
        <p>
          { totalCount 
            ? totalCount + ' ' + t('kafka.connectedClusters') 
            : <Skeleton width='5px' style={{display: 'inline'}}/>
          }
        </p>
      </PageSection>
      <PageSection>
        <ClustersDataView
          clusterResult={clusterResult}
          onDataViewChange={setDataParams}
        />
      </PageSection>
      {showLearning && (
        <PageSection>
          <LearningResource/>
        </PageSection>
      )}
    </AppLayout>
  );
}
