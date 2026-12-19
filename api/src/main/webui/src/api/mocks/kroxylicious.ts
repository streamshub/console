/**
 * Mock Kroxylicious data.
 *
 * The filters API (`GET /api/kafkas/{clusterId}/filters`) is not yet wired to
 * the UI, so the Kroxylicious UI is built against this data. The mocks have
 * the shape of the real JSON:API response, so switching to live data only
 * means replacing the `queryFn` in `@/api/hooks/useVirtualCluster`.
 *
 * Gateways and target clusters are not mocked here: they are attributes of
 * the cluster resource (`fields[kafkas]=gateways,targetClusters`).
 *
 * TODO(live-api, #3172): delete this module when the filters API is wired up.
 */

import type { JsonApiError, ProxyFilter } from '@/api/types';

const filterId = (name: string) => btoa(`kroxylicious,${name}`);

const error = (
  status: string,
  title: string,
  detail: string
): JsonApiError => ({ status, title, detail, meta: { type: 'error' } });

/**
 * A chain entry as the list endpoint returns it: `name` and `filterType` only.
 * The manifest is not in the list's default fields; it is returned only by
 * the describe endpoint, or when requested with `fields[kafkaProxyFilters]`.
 */
const filter = (name: string, filterType: string): ProxyFilter => ({
  id: filterId(name),
  type: 'kafkaProxyFilters',
  attributes: { name, filterType },
  meta: { privileges: ['GET'] },
});

/** A chain entry the user's rules do not cover, kept in its position. */
export const restrictedFilter = (position: number): ProxyFilter => ({
  id: `restricted-${position}`,
  type: 'kafkaProxyFilters',
  attributes: {},
  meta: { restricted: true },
});

/** A chain entry the console is not permitted to read from Kubernetes. */
export const unreadableFilter = (name: string): ProxyFilter => ({
  id: filterId(name),
  type: 'kafkaProxyFilters',
  attributes: {
    name,
    filterType: error(
      '403',
      'Unable to read filter',
      'The console is not permitted to read this filter'
    ),
  },
  meta: { privileges: ['GET'] },
});

/**
 * A filter the VirtualKafkaCluster references that does not exist. It keeps
 * its position in the chain, with the error in place of its type.
 */
export const missingFilter = (name: string): ProxyFilter => ({
  id: filterId(name),
  type: 'kafkaProxyFilters',
  attributes: {
    name,
    filterType: error(
      '404',
      'Filter not found',
      `KafkaProtocolFilter ${name} in namespace kroxylicious, referenced by VirtualKafkaCluster my-virtual-cluster, does not exist`
    ),
  },
  meta: { privileges: ['GET'] },
});

/** The filter chain, in the order filters are applied to requests. */
export const MOCK_FILTERS: ProxyFilter[] = [
  filter('validate-records', 'RecordValidation'),
  filter('validate-oauth', 'OauthBearerValidation'),
  filter('encrypt-records', 'RecordEncryption'),
];

/** Response document for `GET /api/kafkas/{clusterId}/filters`. */
export const MOCK_FILTERS_RESPONSE = { data: MOCK_FILTERS };

/**
 * The clean manifests the describe endpoint returns, keyed by filter id. The
 * shape matches `KubeManifest.clean`: Kubernetes-managed metadata and status
 * removed, `spec` exactly as authored.
 */
export const MOCK_FILTER_MANIFESTS: Record<string, Record<string, unknown>> = {
  [filterId('validate-records')]: {
    apiVersion: 'kroxylicious.io/v1alpha1',
    kind: 'KafkaProtocolFilter',
    metadata: {
      name: 'validate-records',
      namespace: 'kroxylicious',
    },
    spec: {
      type: 'RecordValidation',
      configTemplate: {
        rules: [
          { topicNames: ['orders'], rules: ['allow'] },
          { topicNames: ['payments'], rules: ['deny'], errorMessage: 'Denied by policy' },
        ],
      },
    },
  },
  [filterId('validate-oauth')]: {
    apiVersion: 'kroxylicious.io/v1alpha1',
    kind: 'KafkaProtocolFilter',
    metadata: {
      name: 'validate-oauth',
      namespace: 'kroxylicious',
    },
    spec: {
      type: 'OauthBearerValidation',
      configTemplate: {
        principalClaimName: 'sub',
        authorizerClassName: 'example.oauth.ClaimBasedAuthorizer',
      },
    },
  },
  [filterId('encrypt-records')]: {
    apiVersion: 'kroxylicious.io/v1alpha1',
    kind: 'KafkaProtocolFilter',
    metadata: {
      name: 'encrypt-records',
      namespace: 'kroxylicious',
    },
    spec: {
      type: 'RecordEncryption',
      configTemplate: {
        kms: 'vault',
        vault: {
          address: 'https://vault.example.com',
        },
      },
    },
  },
};

/** Response documents for `GET /api/kafkas/{clusterId}/filters/{filterId}`. */
export const MOCK_FILTER_DESCRIPTIONS: Record<string, ProxyFilter> = Object.fromEntries(
  MOCK_FILTERS.map((entry) => [
    entry.id,
    {
      ...entry,
      attributes: {
        ...entry.attributes,
        manifest: MOCK_FILTER_MANIFESTS[entry.id],
      },
    },
  ]),
);
