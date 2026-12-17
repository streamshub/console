
import type { Meta, StoryObj } from '@storybook/react';
import type { VirtualClusterGateway } from '@/api/types';
import { VirtualClusterGateways } from './VirtualClusterGateway';

const gateways: VirtualClusterGateway[] = [
  {
    name: 'gateway-1',
    tls: true,
    bootstrapServers: 'gateway-1.example.com:9093',
  },
  {
    name: 'gateway-2',
    tls: false,
    bootstrapServers: 'gateway-2.example.com:9092',
  },
];

const meta: Meta<typeof VirtualClusterGateways> = {
  component: VirtualClusterGateways,
  args: {
    gateways,
  },
};

export default meta;

type Story = StoryObj<typeof VirtualClusterGateways>;

export const Default: Story = {};

export const Empty: Story = {
  args: {
    gateways: [],
  },
};

export const TlsEnabled: Story = {
  args: {
    gateways: [
      {
        name: 'secure-gateway',
        tls: true,
        bootstrapServers: 'secure.example.com:9093',
      },
    ],
  },
};

export const TlsDisabled: Story = {
  args: {
    gateways: [
      {
        name: 'insecure-gateway',
        tls: false,
        bootstrapServers: 'insecure.example.com:9092',
      },
    ],
  },
};

export const TlsUnknown: Story = {
  args: {
    gateways: [
      {
        name: 'gateway-with-unknown-tls',
        tls: null,
        bootstrapServers: 'gateway.example.com:9093',
      },
    ],
  },
};
