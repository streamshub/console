import type { KafkaCluster, KafkaProxy } from '@/api/types';
import { VIRTUAL_CLUSTER_KIND } from '@/utils/virtualCluster';

export const MOCK_PROXY_ID = btoa('kafka,local-proxy');

export const MOCK_PROXY_MANIFEST = {
  apiVersion: 'kroxylicious.io/v1alpha1',
  kind: 'KafkaProxy',
  metadata: {
    name: 'local-proxy',
    namespace: 'kafka',
  },
  spec: {
    infrastructure: {
      proxyContainer: {
        resources: {
          limits: {
            cpu: '2',
            memory: '1Gi',
          },
          requests: {
            cpu: '500m',
            memory: '512Mi',
          },
        },
      },
      serviceAccountName: 'local-proxy',
    },
    virtualClusters: [
      {
        name: 'local-virtual-cluster',
        targetCluster: {
          name: 'local-kafka-service',
        },
        gateways: [
          {
            name: 'local-ingress',
            portIdentifiesNode: {
              bootstrapAddress: 'localhost:9292',
              nodeStartPort: 9293,
            },
          },
        ],
      },
      {
        name: 'orders-virtual-cluster',
        targetCluster: {
          name: 'orders-kafka-service',
        },
        gateways: [
          {
            name: 'orders-ingress',
            portIdentifiesNode: {
              bootstrapAddress: 'localhost:9392',
              nodeStartPort: 9393,
            },
          },
        ],
      },
    ],
  },
};

export const MOCK_PROXY: KafkaProxy = {
  id: MOCK_PROXY_ID,
  type: 'kafkaProxies',
  attributes: {
    name: 'local-proxy',
    namespace: 'kafka',
    creationTimestamp: '2026-12-20T09:15:00Z',
    conditions: [
      {
        type: 'Accepted',
        status: 'True',
        reason: 'Accepted',
        message: 'KafkaProxy has been accepted',
        lastTransitionTime: '2026-12-20T09:15:10Z',
      },
      {
        type: 'Ready',
        status: 'True',
        reason: 'Ready',
        message: 'KafkaProxy is ready',
        lastTransitionTime: '2026-12-20T09:16:00Z',
      },
    ],
    replicas: 1,
    virtualClusters: [
      { name: 'local-virtual-cluster', ready: true },
      { name: 'orders-virtual-cluster', ready: true },
    ],
    serviceAccountName: 'local-proxy',
    resources: {
      limits: { cpu: '2', memory: '1Gi' },
      requests: { cpu: '500m', memory: '512Mi' },
    },
    manifest: MOCK_PROXY_MANIFEST,
  },
  meta: { privileges: ['GET', 'LIST'] },
};

/** The console's virtual clusters, matching the proxy's virtual cluster names. */
export const MOCK_VIRTUAL_CLUSTERS: KafkaCluster[] = [
  {
    id: 'local-vc-id',
    type: 'kafkas',
    attributes: { name: 'local-virtual-cluster', namespace: 'kafka' },
    meta: { kind: VIRTUAL_CLUSTER_KIND },
  },
  {
    id: 'orders-vc-id',
    type: 'kafkas',
    attributes: { name: 'orders-virtual-cluster', namespace: 'kafka' },
    meta: { kind: VIRTUAL_CLUSTER_KIND },
  },
];

/** A proxy with no virtual clusters configured. */
export const MOCK_PROXY_NO_CLUSTERS: KafkaProxy = {
  ...MOCK_PROXY,
  attributes: {
    ...MOCK_PROXY.attributes,
    virtualClusters: [],
  },
};

/** A proxy whose virtual cluster readiness is unknown. */
export const MOCK_PROXY_UNKNOWN_READINESS: KafkaProxy = {
  ...MOCK_PROXY,
  attributes: {
    ...MOCK_PROXY.attributes,
    virtualClusters: [{ name: 'local-virtual-cluster', ready: null }],
  },
};
