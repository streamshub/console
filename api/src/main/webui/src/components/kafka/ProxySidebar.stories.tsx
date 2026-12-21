import type { Meta, StoryObj } from '@storybook/react';
import { expect, within } from 'storybook/test';
import { MemoryRouter, Route, Routes } from 'react-router';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { AppLayoutProvider } from '@/components/app/AppLayoutProvider';
import { ProxySidebar } from './ProxySidebar';
import { MOCK_PROXY, MOCK_PROXY_ID } from '@/api/mocks/kroxyliciousProxy';
import type { KafkaProxy } from '@/api/types';

const withProxy =
  (proxy: KafkaProxy | undefined) => (Story: React.ComponentType) => {
    const queryClient = new QueryClient({
      defaultOptions: { queries: { retry: false } },
    });
    if (proxy) {
      queryClient.setQueryData(['kafka-proxy', MOCK_PROXY_ID], {
        data: proxy,
      });
    }
    return (
      <QueryClientProvider client={queryClient}>
        <MemoryRouter initialEntries={[`/kroxylicious/${MOCK_PROXY_ID}/overview`]}>
          <AppLayoutProvider>
            <Routes>
              <Route path='/kroxylicious/:proxyId/*' element={<Story />} />
            </Routes>
          </AppLayoutProvider>
        </MemoryRouter>
      </QueryClientProvider>
    );
  };

const meta: Meta<typeof ProxySidebar> = {
  component: ProxySidebar,
};

export default meta;

type Story = StoryObj<typeof ProxySidebar>;

export const Default: Story = {
  decorators: [withProxy(MOCK_PROXY)],
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement);
    await expect(await canvas.findByText('local-proxy')).toBeInTheDocument();
    await expect(await canvas.findByText('Kroxylicious')).toBeInTheDocument();
    await expect(await canvas.findByText('Overview')).toBeInTheDocument();
  },
};

export const WithoutProxy: Story = {
  decorators: [withProxy(undefined)],
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement);
    await expect(await canvas.findByText('Kroxylicious')).toBeInTheDocument();
    await expect(await canvas.findByText('Overview')).toBeInTheDocument();
  },
};

export const LongProxyName: Story = {
  decorators: [
    withProxy({
      ...MOCK_PROXY,
      attributes: {
        ...MOCK_PROXY.attributes,
        name: 'my-very-long-kroxylicious-proxy-name',
      },
    }),
  ],
};
