/**
 * Mock Kroxylicious data.
 *
 * The backend does not yet expose Kroxylicious proxies, gateways or filters,
 * so the Kroxylicious UI is built against this data. Every consumer goes
 * through the hooks in `@/api/hooks/useKafkaProxies` and
 * `@/api/hooks/useVirtualCluster`; those hooks are the only places that
 * need to change once the real API is available.
 *
 * TODO(live-api): delete this module when the proxy API is available.
 */

import type {
  KafkaProxy,
  ProxyFilter,
  VirtualClusterGateway,
} from '@/api/types';

export const MOCK_PROXY_ID = 'a3JveHlsaWNpb3VzLG15LXByb3h5';

export const MOCK_PROXY_MANIFEST = `apiVersion: kroxylicious.io/v1alpha1
kind: KafkaProxy
metadata:
  name: my-proxy
  namespace: kroxylicious
spec:
  infrastructure:
    proxyContainer:
      resources:
        limits:
          cpu: 500m
          memory: 512Mi
`;

export const MOCK_PROXIES: KafkaProxy[] = [
  {
    id: MOCK_PROXY_ID,
    type: 'kafkaProxies',
    attributes: {
      name: 'my-proxy',
      namespace: 'kroxylicious',
      creationTimestamp: '2025-01-15T10:00:00Z',
      conditions: [{ type: 'Ready', status: 'True' }],
      replicas: 1,
      virtualClusters: [{ name: 'my-virtual-cluster', ready: true }],
      resources: {
        limits: { cpu: '500m', memory: '512Mi' },
        requests: { cpu: '250m', memory: '256Mi' },
      },
      manifest: MOCK_PROXY_MANIFEST,
    },
  },
];

export const MOCK_GATEWAYS: VirtualClusterGateway[] = [
  {
    name: 'default',
    protocol: 'TCP',
    bootstrapServer: 'my-virtual-cluster.kroxylicious.svc:9092',
  },
  {
    name: 'external',
    protocol: 'TLS',
    bootstrapServer: 'my-virtual-cluster.example.com:443',
  },
];

export const MOCK_FILTERS: ProxyFilter[] = [
  {
    name: 'validate-records',
    type: 'RecordValidation',
    manifest: `apiVersion: kroxylicious.io/v1alpha1
kind: KafkaProtocolFilter
metadata:
  name: validate-records
  namespace: kroxylicious
spec:
  type: RecordValidation
`,
  },
  {
    name: 'validate-oauth',
    type: 'OauthBearerValidation',
    manifest: `apiVersion: kroxylicious.io/v1alpha1
kind: KafkaProtocolFilter
metadata:
  name: validate-oauth
  namespace: kroxylicious
spec:
  type: OauthBearerValidation
`,
  },
  {
    name: 'encrypt-records',
    type: 'RecordEncryption',
    manifest: `apiVersion: kroxylicious.io/v1alpha1
kind: KafkaProtocolFilter
metadata:
  name: encrypt-records
  namespace: kroxylicious
spec:
  type: RecordEncryption
`,
  },
];