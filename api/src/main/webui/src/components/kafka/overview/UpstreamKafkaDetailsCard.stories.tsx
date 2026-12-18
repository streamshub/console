import type { Meta, StoryObj } from '@storybook/react';
import { MemoryRouter } from 'react-router';
import type { KafkaCluster } from '@/api/types';
import { UpstreamKafkaDetailsCard } from './UpstreamKafkaDetailsCard';

const cluster: KafkaCluster = {
  id: 'a2Fma2EtY2x1c3RlcixteS1jbHVzdGVy',
  type: 'kafkas',
  attributes: {
    name: 'my-kafka-cluster',
    kafkaVersion: '3.9.0',
  },
  meta: {
    managed: true,
  },
};

const meta = {
  component: UpstreamKafkaDetailsCard,
  parameters: {
    layout: 'padded',
  },
  decorators: [
    (Story) => (
      <MemoryRouter>
        <Story />
      </MemoryRouter>
    ),
  ],
  args: {
    cluster,
    groupsCount: 12,
    brokersOnline: 3,
    brokersTotal: 3,
    isLoading: false,
  },
} satisfies Meta<typeof UpstreamKafkaDetailsCard>;

export default meta;

type Story = StoryObj<typeof meta>;

export const Default: Story = {};

export const Loading: Story = {
  args: {
    cluster: undefined,
    groupsCount: undefined,
    brokersOnline: 0,
    brokersTotal: 0,
    isLoading: true,
  },
};

export const ClusterUnavailable: Story = {
  args: {
    cluster: undefined,
    groupsCount: 0,
    brokersOnline: 0,
    brokersTotal: 0,
    isLoading: false,
  },
};

/** The target is not a console cluster: show the KafkaService name only. */
export const TargetNotInConsole: Story = {
  args: {
    cluster: undefined,
    targetName: 'kafka-us',
    groupsCount: undefined,
    brokersOnline: 0,
    brokersTotal: 0,
    isLoading: false,
  },
};

export const KafkaVersionUnavailable: Story = {
  args: {
    cluster: {
      ...cluster,
      attributes: {
        ...cluster.attributes,
        kafkaVersion: undefined,
      },
    },
  },
};

export const UnmanagedCluster: Story = {
  args: {
    cluster: {
      ...cluster,
      meta: {
        managed: false,
      },
    },
  },
};
