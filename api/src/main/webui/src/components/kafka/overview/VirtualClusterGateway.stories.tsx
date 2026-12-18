
import type { Meta, StoryObj } from '@storybook/react';
import type { VirtualClusterGateway } from '@/api/types';
import { VirtualClusterGateways } from './VirtualClusterGateway';

const gateways: VirtualClusterGateway[] = [
  {
    name: 'gateway-1',
    protocol: 'TLS',
    bootstrapServer: 'gateway-1.example.com:9093',
  },
  {
    name: 'gateway-2',
    protocol: 'TCP',
    bootstrapServer: 'gateway-2.example.com:9092',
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
        protocol: 'TLS',
        bootstrapServer: 'secure.example.com:9093',
      },
    ],
  },
};

export const TlsDisabled: Story = {
  args: {
    gateways: [
      {
        name: 'insecure-gateway',
        protocol: 'TCP',
        bootstrapServer: 'insecure.example.com:9092',
      },
    ],
  },
};

export const TlsUnknown: Story = {
  args: {
    gateways: [
      {
        name: 'gateway-with-unknown-tls',
        protocol: null,
        bootstrapServer: 'gateway.example.com:9093',
      },
    ],
  },
};

export const PendingGateway: Story = {
  args: {
    gateways: [
      {
        name: 'load-balancer',
        protocol: 'TLS',
        bootstrapServer: null,
      },
    ],
  },
};
