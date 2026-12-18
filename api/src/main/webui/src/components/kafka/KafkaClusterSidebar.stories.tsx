import type { Meta, StoryObj } from '@storybook/react';
import { MemoryRouter, Route, Routes } from 'react-router';
import { AppLayoutProvider } from '@/components/app/AppLayoutProvider';
import { KafkaClusterSidebar } from './KafkaClusterSidebar';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { expect, within } from 'storybook/test';
import type { KafkaCluster } from '@/api/types';
import { VIRTUAL_CLUSTER_KIND } from '@/utils/virtualCluster';

// Must match the fields requested by KafkaClusterSidebar, as they are part of
// the query key the cluster is cached under.
const SIDEBAR_FIELDS =
  'name,namespace,status,kafkaVersion,creationTimestamp,listeners,conditions';

const clusterOf = (kind?: string) =>
  ({
    id: 'kafka-1',
    type: 'kafkas',
    attributes: { name: 'my-cluster' },
    meta: kind ? { kind } : {},
  }) as unknown as KafkaCluster;

// Renders the sidebar at a given URL so the matching item is highlighted.
// The cluster is seeded in the query cache; without one, the cluster has not
// loaded yet.
const withRoute =
  (path: string, cluster?: KafkaCluster) => (Story: React.ComponentType) => {
  const queryClient = new QueryClient({
    defaultOptions: {
      queries: {
        retry: false,
      },
    },
  });

  if (cluster) {
    queryClient.setQueryData(['kafka-cluster', cluster.id, SIDEBAR_FIELDS], {
      data: cluster,
    });
  }

  return (
    <QueryClientProvider client={queryClient}>
      <MemoryRouter initialEntries={[path]}>
        <Routes>
          <Route
            path="/kafka/:kafkaId/*"
            element={
              <AppLayoutProvider>
                <Story />
              </AppLayoutProvider>
            }
          />
        </Routes>
      </MemoryRouter>
    </QueryClientProvider>
  );
}
const meta = {
  component: KafkaClusterSidebar,
} satisfies Meta<typeof KafkaClusterSidebar>;

export default meta;
type Story = StoryObj<typeof meta>;

export const Overview: Story = {
  decorators: [withRoute('/kafka/kafka-1/overview')],
};

export const Topics: Story = {
  decorators: [withRoute('/kafka/kafka-1/topics')],
};

export const TopicDetail: Story = {
  // startsWith matching keeps "Topics" active on nested pages
  decorators: [withRoute('/kafka/kafka-1/topics/topic-1/partitions')],
};

export const Nodes: Story = {
  decorators: [withRoute('/kafka/kafka-1/nodes')],
};

export const Connect: Story = {
  decorators: [withRoute('/kafka/kafka-1/connect/connectors', clusterOf())],
};

export const Users: Story = {
  decorators: [withRoute('/kafka/kafka-1/users', clusterOf())],
};

// Kafka clusters keep Connect and Users, and get no Filters item
export const KafkaClusterNavigation: Story = {
  decorators: [withRoute('/kafka/kafka-1/overview', clusterOf())],
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement);
    await expect(await canvas.findByText('Kafka Connect')).toBeInTheDocument();
    await expect(canvas.getByText('Kafka Users')).toBeInTheDocument();
    await expect(canvas.queryByText('Filters')).not.toBeInTheDocument();
    await expect(canvas.queryByText('Virtual cluster')).not.toBeInTheDocument();
  },
};

// Virtual clusters get a label and a Filters item, and no Connect or Users
export const VirtualClusterNavigation: Story = {
  decorators: [
    withRoute('/kafka/kafka-1/overview', clusterOf(VIRTUAL_CLUSTER_KIND)),
  ],
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement);
    await expect(await canvas.findByText('Virtual cluster')).toBeInTheDocument();
    await expect(canvas.getByText('Filters')).toBeInTheDocument();
    await expect(canvas.queryByText('Kafka Connect')).not.toBeInTheDocument();
    await expect(canvas.queryByText('Kafka Users')).not.toBeInTheDocument();
  },
};

export const Groups: Story = {
  decorators: [withRoute('/kafka/kafka-1/groups')],
};
