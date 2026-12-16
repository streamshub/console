import type { Meta, StoryObj } from '@storybook/react';
import {
  QueryClient,
  QueryClientProvider,
  type UseQueryResult,
} from '@tanstack/react-query';
import { MemoryRouter } from 'react-router';
import type { KafkaCluster, KafkaProxy, ListResponse } from '@/api/types';
import { ClustersDataView } from './ClustersDataView';
import { KafkaAuthProvider } from '../auth/KafkaAuthProvider';
import { expect, fn, within } from 'storybook/test';
import { VIRTUAL_CLUSTER_KIND } from '@/utils/virtualCluster';

const queryClient = new QueryClient();

const proxies: KafkaProxy[] = [
  {
    id: 'a3JveHlsaWNpb3VzLG15LXByb3h5',
    type: 'kafkaProxies',
    attributes: {
      name: 'my-proxy',
      namespace: 'kroxylicious',
      virtualClusters: [{ name: 'virtual-connected', ready: true }],
    },
  },
];

const proxyOptions = proxies.map((p) => ({
  id: p.id,
  name: p.attributes.name,
}));

const namespaces = ['default', 'kafka-dev', 'kafka-prod', 'kroxylicious'];

const clusters = [
  {
    id: 'kafka-cluster-1',
    attributes: {
      name: 'production-kafka',
      namespace: 'kafka-prod',
      kafkaVersion: '3.9.0',
      status: 'Ready',
    },
    meta: { managed: true, authentication: { method: 'basic' } },
  },
  {
    id: 'kafka-cluster-2',
    attributes: {
      name: 'development-kafka',
      namespace: 'kafka-dev',
      kafkaVersion: '3.8.0',
      status: 'Ready',
    },
    meta: { managed: false, authentication: { method: 'oauth' } },
  },
  {
    id: 'kafka-cluster-3',
    attributes: {
      name: 'local-kafka',
      namespace: 'default',
      kafkaVersion: undefined,
      status: 'Unknown',
    },
    meta: { authentication: { method: 'anonymous' } },
  },
];

// Helper for creating query results
const makeResult = (overrides: Record<string, unknown> = {}) =>
  ({
    data: {
      data: clusters,
      meta: {
        page: {
          total: clusters.length,
        },
      },
    },
    isLoading: false,
    isPending: false,
    isError: false,
    isSuccess: true,
    error: null,
    status: 'success',
    fetchStatus: 'idle',
    ...overrides,
  }) as unknown as UseQueryResult<ListResponse<KafkaCluster>, Error>;

const meta = {
  component: ClustersDataView,
  decorators: [
    (Story) => (
      <QueryClientProvider client={queryClient}>
        <MemoryRouter>
          <KafkaAuthProvider>
            <Story />
          </KafkaAuthProvider>
        </MemoryRouter>
      </QueryClientProvider>
    ),
  ],
  args: {
    clusterResult: makeResult(),
    onDataViewChange: fn(),
    onSearch: fn(),
    filters: {},
    namespaces,
    hasVirtualClusters: false,
    proxies,
    proxyOptions,
  },
} satisfies Meta<typeof ClustersDataView>;

export default meta;

type Story = StoryObj<typeof meta>;

export const Default: Story = {};

export const Empty: Story = {
  args: {
    clusterResult: makeResult({
      data: {
        data: [],
        meta: {
          page: {
            total: 0,
          },
        },
      },
    }),
    onDataViewChange: fn(),
    onSearch: fn(),
    filters: {},
  },
};

export const Loading: Story = {
  args: {
    clusterResult: makeResult({
      data: undefined,
      isLoading: true,
      isPending: true,
      isSuccess: false,
      status: 'pending',
    }),
  },
};

export const ErrorState: Story = {
  args: {
    clusterResult: makeResult({
      data: undefined,
      isError: true,
      isSuccess: false,
      status: 'error',
      error: new Error('Failed to load clusters'),
    }),
  },
};

const virtualClusters = [
  {
    id: 'virtual-cluster-1',
    attributes: {
      name: 'virtual-connected',
      namespace: 'kroxylicious',
      kafkaVersion: '3.9.0',
      status: 'Ready',
    },
    meta: {
      kind: VIRTUAL_CLUSTER_KIND,
      authentication: { method: 'anonymous' },
    },
  },
  {
    id: 'virtual-cluster-2',
    attributes: {
      name: 'virtual-orphan',
      namespace: 'kroxylicious',
      kafkaVersion: '3.9.0',
      status: 'Ready',
    },
    meta: {
      kind: VIRTUAL_CLUSTER_KIND,
      authentication: { method: 'anonymous' },
    },
  },
];

const allClusters = [...clusters, ...virtualClusters];

export const WithVirtualClusters: Story = {
  args: {
    hasVirtualClusters: true,
    clusterResult: makeResult({
      data: {
        data: allClusters,
        meta: { page: { total: allClusters.length } },
      },
    }),
  },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement);

    await expect(
      await canvas.findByRole('columnheader', { name: /kroxylicious/i }),
    ).toBeInTheDocument();

    // const link = await canvas.findByRole("link", { name: "my-proxy" });
    // await expect(link).toHaveAttribute(
    //   "href",
    //   `/kroxylicious/${proxies[0].id}/overview`,
    // );

    // await expect(
    //   canvas.getAllByRole("link", { name: "my-proxy" }),
    // ).toHaveLength(1);
  },
};
export const OnlyVirtualClusters: Story = {
  args: {
    hasVirtualClusters: true,
    clusterResult: makeResult({
      data: {
        data: virtualClusters,
        meta: { page: { total: virtualClusters.length } },
      },
    }),
  },
};

export const NoVirtualClusters: Story = {
  // Default data has only Kafka clusters, so there is no Kroxylicious column
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement);
    await canvas.findByText('production-kafka');
    await expect(
      canvas.queryByRole('columnheader', { name: /kroxylicious/i }),
    ).not.toBeInTheDocument();
  },
};

// Virtual clusters exist but no proxy is connected to the console
export const VirtualClustersWithoutProxies: Story = {
  args: {
    hasVirtualClusters: true,
    proxies: [],
    proxyOptions: [],
    clusterResult: makeResult({
      data: {
        data: virtualClusters,
        meta: { page: { total: virtualClusters.length } },
      },
    }),
  },
  // play: async ({ canvasElement }) => {
  //   const canvas = within(canvasElement);
  //   await canvas.findByText("virtual-connected");
  //   await expect(
  //     canvas.queryByRole("link", { name: "my-proxy" }),
  //   ).not.toBeInTheDocument();
  // },
};

export const WithActiveFilters: Story = {
  args: {
    hasVirtualClusters: true,
    filters: {
      name: 'prod',
      type: 'kafka',
      namespace: 'kafka-prod',
    },
  },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement);
    await expect(canvas.getByRole('textbox')).toHaveValue(
      'type=kafka namespace=kafka-prod prod',
    );
  },
};
