import type { Meta, StoryObj } from '@storybook/react-vite';
import { MemoryRouter } from 'react-router';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { ClusterCard } from './ClusterCard';
import type { KafkaCluster } from '@/api/types';
import { VIRTUAL_CLUSTER_KIND } from '@/utils/virtualCluster';

const cluster = {
  id: 'cluster-1',
  type: 'kafkas',
  attributes: {
    name: 'my-kafka-cluster',
    status: 'Ready',
    kafkaVersion: '3.8.0',
    conditions: [],
  },
  meta: {
    managed: true,
    reconciliationPaused: false,
    privileges: ['UPDATE'],
  },
} as unknown as KafkaCluster;

const withConditions = (
  conditions: { type: string; message: string; lastTransitionTime: string }[],
  meta = {}
) =>
  ({
    ...cluster,
    attributes: { ...cluster.attributes, conditions },
    meta: { ...cluster.meta, ...meta },
  } as unknown as KafkaCluster);

const meta = {
  component: ClusterCard,
  decorators: [
    (Story) => (
      <QueryClientProvider client={new QueryClient()}>
        <MemoryRouter>
          <Story />
        </MemoryRouter>
      </QueryClientProvider>
    ),
  ],
  args: {
    cluster,
    groupsCount: 12,
    brokersOnline: 3,
    brokersTotal: 3,
    isLoading: false,
  },
} satisfies Meta<typeof ClusterCard>;

export default meta;
type Story = StoryObj<typeof meta>;

export const Default: Story = {};

export const Loading: Story = {
  args: { isLoading: true },
};

export const BrokersDown: Story = {
  args: {
    brokersOnline: 2,
    cluster: withConditions([]),
    groupsCount: 0,
  },
};

export const WithErrorsAndWarnings: Story = {
  args: {
    cluster: withConditions([
      {
        type: 'Error',
        message: 'Broker 1 is not reachable.',
        lastTransitionTime: '2025-01-15T10:00:00Z',
      },
      {
        type: 'Warning',
        message: 'Kafka version is outdated.',
        lastTransitionTime: '2025-01-14T08:30:00Z',
      },
    ]),
  },
};

export const ReconciliationPaused: Story = {
  args: {
    cluster: withConditions(
      [
        {
          type: 'ReconciliationPaused',
          message: 'Reconciliation is paused.',
          lastTransitionTime: '2025-01-15T10:00:00Z',
        },
      ],
      { reconciliationPaused: true }
    ),
  },
};

export const NotManaged: Story = {
  args: {
    cluster: withConditions([], { managed: false }),
  },
};

const virtualCluster = (
  status: string | undefined,
  conditions: { type: string; status: string; message: string; reason?: string }[] = []
) =>
  ({
    id: 'virtual-1',
    type: 'kafkas',
    attributes: { name: 'my-virtual-cluster', status, conditions },
    meta: { kind: VIRTUAL_CLUSTER_KIND, managed: false },
  }) as unknown as KafkaCluster;

const virtualArgs = {
  groupsCount: undefined,
  // Broker counts are not meaningful for a virtual cluster and must not
  // influence its status.
  brokersOnline: 0,
  brokersTotal: 3,
  targetCluster: { id: 'cluster-1', name: 'my-kafka-cluster' },
};

export const VirtualReady: Story = {
  args: { ...virtualArgs, cluster: virtualCluster('Ready') },
};

export const VirtualNotReady: Story = {
  args: {
    ...virtualArgs,
    cluster: virtualCluster('NotReady', [
      {
        type: 'ResolvedRefs',
        status: 'False',
        reason: 'RefsNotFound',
        message: 'Referenced KafkaService "kafka-us" not found.',
      },
    ]),
  },
};

/** No VirtualKafkaCluster could be read: no status, one synthesised condition. */
export const VirtualClusterNotFound: Story = {
  args: {
    ...virtualArgs,
    targetCluster: undefined,
    cluster: virtualCluster(undefined, [
      {
        type: 'VirtualKafkaClusterResolved',
        status: 'False',
        reason: 'VirtualKafkaClusterNotFound',
        message: 'The VirtualKafkaCluster could not be found.',
      },
    ]),
  },
};

/** The target is a KafkaService that is not a console cluster. */
export const VirtualTargetNotInConsole: Story = {
  args: {
    ...virtualArgs,
    cluster: virtualCluster('Ready'),
    targetCluster: { name: 'kafka-us' },
  },
};
