import type { Meta, StoryObj } from '@storybook/react-vite';
import { expect, within } from 'storybook/test';
import { MemoryRouter } from 'react-router';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { ProxyOverviewPageView } from './ProxyOverviewPage';
import {
  MOCK_PROXY,
  MOCK_PROXY_NO_CLUSTERS,
  MOCK_PROXY_UNKNOWN_READINESS,
  MOCK_VIRTUAL_CLUSTERS,
} from '@/api/mocks/kroxyliciousProxy';

const meta = {
  component: ProxyOverviewPageView,
  decorators: [
    (Story) => (
      <QueryClientProvider
        client={
          new QueryClient({ defaultOptions: { queries: { retry: false } } })
        }
      >
        <MemoryRouter>
          <Story />
        </MemoryRouter>
      </QueryClientProvider>
    ),
  ],
  parameters: { layout: 'fullscreen' },
  args: {
    proxy: MOCK_PROXY,
    clusters: MOCK_VIRTUAL_CLUSTERS,
    isLoading: false,
    isError: false,
  },
} satisfies Meta<typeof ProxyOverviewPageView>;

export default meta;
type Story = StoryObj<typeof meta>;

export const Default: Story = {
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement);
    await expect(
      await canvas.findByRole('heading', { level: 1, name: /proxy overview/i }),
    ).toBeInTheDocument();
    await expect(
      await canvas.findByText('Deployment details'),
    ).toBeInTheDocument();
    await expect(
      await canvas.findByText('Virtual clusters'),
    ).toBeInTheDocument();
    await expect(
      await canvas.findByText('Deployment metrics'),
    ).toBeInTheDocument();
    await expect(await canvas.findByText('local-proxy')).toBeInTheDocument();
    await expect(
      await canvas.findByText('local-virtual-cluster'),
    ).toBeInTheDocument();
  },
};

/** View configuration opens the read-only YAML side panel. */
export const ViewConfiguration: Story = {
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement);
    await canvas.getByRole('button', { name: /view configuration/i }).click();
    await expect(
      await canvas.findByText(/kind: KafkaProxy/i),
    ).toBeInTheDocument();
  },
};

export const NoVirtualClusters: Story = {
  args: { proxy: MOCK_PROXY_NO_CLUSTERS, clusters: [] },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement);
    await expect(
      await canvas.findByText(/no virtual clusters are managed by this proxy/i),
    ).toBeInTheDocument();
    await expect(
      await canvas.findByRole('link', {
        name: /learn more about virtual clusters/i,
      }),
    ).toBeInTheDocument();
  },
};

export const NoVirtualClustersWithoutLearning: Story = {
  args: { proxy: MOCK_PROXY_NO_CLUSTERS, clusters: [] },
  decorators: [
    (Story) => {
      const queryClient = new QueryClient({
        defaultOptions: { queries: { retry: false } },
      });
      queryClient.setQueryData(['metadata'], {
        data: { attributes: { options: { showLearning: false } } },
      });
      return (
        <QueryClientProvider client={queryClient}>
          <Story />
        </QueryClientProvider>
      );
    },
  ],
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement);
    await expect(
      await canvas.findByText(/no virtual clusters are managed by this proxy/i),
    ).toBeInTheDocument();
    await expect(
      canvas.queryByRole('link', {
        name: /learn more about virtual clusters/i,
      }),
    ).not.toBeInTheDocument();
  },
};

export const UnknownReadiness: Story = {
  args: { proxy: MOCK_PROXY_UNKNOWN_READINESS },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement);
    await expect(
      await canvas.findByText('local-virtual-cluster'),
    ).toBeInTheDocument();
  },
};

export const Loading: Story = {
  args: { proxy: undefined, isLoading: true },
};

export const LoadError: Story = {
  args: { proxy: undefined, isError: true },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement);
    await expect(
      await canvas.findByText(/proxy not found/i),
    ).toBeInTheDocument();
  },
};
