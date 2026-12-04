import type { Meta, StoryObj } from '@storybook/react';
import { MemoryRouter } from 'react-router';
import { KafkaProxy } from '@/api/types';
import { KroxyliciousDataView } from './KroxyliciousDataView';

const makeProxy = (n: number, namespace = 'kroxylicious'): KafkaProxy => ({
  id: `proxy-${n}`,
  type: 'kafkaproxies',
  attributes: { name: `proxy-${n}`, namespace },
});

const meta = {
  component: KroxyliciousDataView,
  decorators: [
    (Story) => (
      <MemoryRouter>
        <Story />
      </MemoryRouter>
    ),
  ],
  args: {
    platform: 'Kubernetes v1.29',
    isLoading: false,
    proxies: [makeProxy(1), makeProxy(2, 'messaging')],
  },
} satisfies Meta<typeof KroxyliciousDataView>;

export default meta;
type Story = StoryObj<typeof meta>;

export const Default: Story = {};

export const SingleProxy: Story = {
  args: { proxies: [makeProxy(1)] },
};

export const ManyProxies: Story = {
  args: {
    proxies: Array.from({ length: 25 }, (_, i) =>
      makeProxy(i + 1, i % 2 === 0 ? 'kroxylicious' : 'messaging'),
    ),
  },
};

export const LongNames: Story = {
  args: {
    proxies: [
      {
        ...makeProxy(1),
        attributes: {
          name: 'a-very-long-proxy-name-that-should-truncate-in-the-table-cell',
          namespace: 'a-very-long-namespace-name',
        },
      },
    ],
  },
};

export const NoPlatform: Story = {
  args: { platform: undefined },
};

export const Loading: Story = {
  args: { isLoading: true, proxies: [] },
};

// The component returns null here, so the canvas is intentionally blank.
export const NoProxies: Story = {
  args: { proxies: [] },
};