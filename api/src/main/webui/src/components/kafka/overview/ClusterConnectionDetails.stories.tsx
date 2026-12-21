import type { Meta, StoryObj } from '@storybook/react';
import { expect, within } from 'storybook/test';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { ClusterConnectionDetails } from './ClusterConnectionDetails';
import type { KafkaCluster } from '@/api/types';
import { VIRTUAL_CLUSTER_KIND } from '@/utils/virtualCluster';

const mockCluster = {
  attributes: {
    listeners: [
      {
        type: 'external',
        bootstrapServers: 'kafka.example.com:9094',
        authType: 'TLS',
      },
      {
        type: 'external',
        bootstrapServers: 'kafka-public.example.com:9095',
        authType: 'SASL/SCRAM',
      },
      {
        type: 'internal',
        bootstrapServers: 'kafka.kafka-ns.svc:9092',
        authType: 'none',
      },
    ],
  },
} as unknown as KafkaCluster;

const makeVirtualCluster = (
  gateways: NonNullable<KafkaCluster['attributes']['gateways']>,
) =>
  ({
    id: 'virtual-cluster-1',
    type: 'kafkas',
    attributes: { name: 'my-virtual-cluster', gateways },
    meta: { kind: VIRTUAL_CLUSTER_KIND },
  }) as unknown as KafkaCluster;

const meta = {
  component: ClusterConnectionDetails,
  decorators: [
    (Story) => (
      <QueryClientProvider
        client={
          new QueryClient({ defaultOptions: { queries: { retry: false } } })
        }
      >
        <Story />
      </QueryClientProvider>
    ),
  ],
  args: {
    cluster: mockCluster,
    showLearning: false,
  },
} satisfies Meta<typeof ClusterConnectionDetails>;

export default meta;

type Story = StoryObj<typeof meta>;

export const Default: Story = {
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement);
    // Kafka cluster: bootstrap servers are shown, no gateway cards
    await expect(
      await canvas.findByDisplayValue('kafka.example.com:9094'),
    ).toBeInTheDocument();
  },
};

export const WithLearningLinks: Story = {
  args: {
    showLearning: true,
  },
};

export const UndefinedCluster: Story = {
  args: {
    cluster: undefined,
  },
};

export const VirtualClusterWithGateways: Story = {
  args: {
    cluster: makeVirtualCluster([
      {
        name: 'default',
        protocol: 'TCP',
        bootstrapServer: 'my-vc.kroxylicious.svc:9092',
      },
      {
        name: 'external',
        protocol: 'TLS',
        bootstrapServer: 'my-vc.example.com:443',
      },
    ]),
  },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement);

    // One card per gateway, titled with the gateway name
    await expect(await canvas.findByText('default')).toBeInTheDocument();
    await expect(canvas.getByText('external')).toBeInTheDocument();

    // Read-only endpoint text boxes
    await expect(
      canvas.getByDisplayValue('my-vc.kroxylicious.svc:9092'),
    ).toBeInTheDocument();
    await expect(
      canvas.getByDisplayValue('my-vc.example.com:443'),
    ).toBeInTheDocument();

    // Kafka listener sections are not shown for virtual clusters
    await expect(
      canvas.queryByDisplayValue('kafka.example.com:9094'),
    ).not.toBeInTheDocument();
  },
};

export const VirtualClusterSingleGateway: Story = {
  args: {
    cluster: makeVirtualCluster([
      {
        name: 'default',
        protocol: 'TLS',
        bootstrapServer: 'my-vc.kroxylicious.svc:9092',
      },
    ]),
  },
};

// The backend does not know whether the gateway uses TLS: no label is shown
export const VirtualClusterUnknownTls: Story = {
  args: {
    cluster: makeVirtualCluster([
      {
        name: 'default',
        protocol: null,
        bootstrapServer: 'my-vc.kroxylicious.svc:9092',
      },
    ]),
  },
};

export const VirtualClusterNoGateways: Story = {
  args: {
    cluster: makeVirtualCluster([]),
  },
};

export const VirtualClusterWithLearningLinks: Story = {
  args: {
    cluster: makeVirtualCluster([
      {
        name: 'default',
        protocol: 'TLS',
        bootstrapServer: 'my-vc.kroxylicious.svc:9092',
      },
    ]),
    showLearning: true,
  },
};