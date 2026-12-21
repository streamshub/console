/**
 * Kroxylicious Cluster Label Component
 *
 * Displays a badge indicating that a cluster is a Kroxylicious virtual cluster.
 */

import { KafkaCluster } from '@/api/types';
import { Label } from '@patternfly/react-core';
import { useTranslation } from 'react-i18next';
import { CLUSTER_TYPE_COLOR, VIRTUAL_CLUSTER_KIND } from '@/utils/virtualCluster';

export function KroxyliciousClusterLabel({
  cluster,
  clusterKind,
}: {
  cluster?: KafkaCluster;
  clusterKind?: string;
}) {
  const { t } = useTranslation();
  const kind = clusterKind || cluster?.meta?.kind;

  if (kind !== VIRTUAL_CLUSTER_KIND) {
    return null;
  }

  return (
    <Label
      isCompact
      color={CLUSTER_TYPE_COLOR.virtual}
      className="pf-v6-u-ml-sm"
    >
      {t('kafka.virtualCluster')}
    </Label>
  );
}
