
import type { Meta, StoryObj } from '@storybook/react';
import type { UseQueryResult } from '@tanstack/react-query';
import { MemoryRouter } from 'react-router';
import type { ClusterSearchParams, KafkaCluster, ListResponse } from '@/api/types';
import { ClustersDataView } from './ClustersDataView';
import { KafkaAuthProvider } from '../auth/KafkaAuthProvider';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { expect, fn, userEvent, within } from 'storybook/test';
import { VIRTUAL_CLUSTER_KIND } from '@/utils/virtualCluster';
import { useState } from 'react';

const queryClient = new QueryClient();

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
  platform: 'OpenShift 4.18.28',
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
  platform: 'OpenShift 4.18.28',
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
    meta: { kind: VIRTUAL_CLUSTER_KIND, authentication: { method: 'anonymous' } },
  },
  {
    id: 'virtual-cluster-2',
    attributes: {
      name: 'virtual-orphan',
      namespace: 'kroxylicious',
      kafkaVersion: '3.9.0',
      status: 'Ready',
    },
    meta: { kind: VIRTUAL_CLUSTER_KIND, authentication: { method: 'anonymous' } },
  },
];

const allClusters = [...clusters, ...virtualClusters];

export const WithVirtualClusters: Story = {
  args: {
    clusterResult: makeResult({
      data: {
        data: allClusters,
        meta: { page: { total: allClusters.length } },
      },
    }),
  },
play: async ({ canvasElement }) => {
  const canvas = within(canvasElement);

  // The Kroxylicious column appears because virtual clusters are present
  await expect(
    await canvas.findByRole('columnheader', { name: /kroxylicious/i })
  ).toBeInTheDocument();

  // Both virtual clusters are linked to a proxy by the mock hook
  const myProxy = await canvas.findByRole('link', { name: 'my-proxy' });
  await expect(myProxy).toHaveAttribute('href', '/kroxylicious/proxy-1');

  const edgeProxy = await canvas.findByRole('link', { name: 'edge-proxy' });
  await expect(edgeProxy).toHaveAttribute('href', '/kroxylicious/proxy-2');
},
};

export const OnlyVirtualClusters: Story = {
  args: {
    clusterResult: makeResult({
      data: {
        data: virtualClusters,
        meta: { page: { total: virtualClusters.length } },
      },
    }),
  },
};

export const WithActiveFilters: Story = {
  args: {
    filters: { name: 'prod', type: 'kafka', project: 'kafka-prod' },
  },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement);
    await expect(canvas.getByRole('searchbox')).toHaveValue('prod');
  },
};

export const AdvancedSearchOpen: Story = {
  args: { clusterResult: makeResult({
    data: { data: allClusters, meta: { page: { total: allClusters.length } } },
  }) },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement);
    await userEvent.click(
      await canvas.findByRole('button', { name: /advanced search/i })
    );

    // The panel is portaled to document.body, so query from there, not canvasElement
    const body = within(document.body);
    await expect(await body.findByText(/type/i)).toBeInTheDocument();
    await expect(body.getByRole('button', { name: /kroxylicious/i })).toBeInTheDocument();
  },
};

export const InteractiveFilters: Story = {
  render: (args) => {
    // eslint-disable-next-line react-hooks/rules-of-hooks
    const [filters, setFilters] = useState<ClusterSearchParams>({});
    return <ClustersDataView {...args} filters={filters} onSearch={setFilters} />;
  },
};