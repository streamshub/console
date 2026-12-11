import type { Meta, StoryObj } from "@storybook/react-vite";
import { MemoryRouter } from "react-router";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { expect, within } from "storybook/test";
import { ClusterCard } from "./ClusterCard";
import type { KafkaCluster } from "@/api/types";
import { VIRTUAL_CLUSTER_KIND } from "@/utils/virtualCluster";

const queryClient = new QueryClient();

const cluster = {
  id: "cluster-1",
  type: "kafkas",
  attributes: {
    name: "my-kafka-cluster",
    status: "Ready",
    kafkaVersion: "3.8.0",
    conditions: [],
  },
  meta: {
    managed: true,
    reconciliationPaused: false,
    privileges: ["UPDATE"],
  },
} as unknown as KafkaCluster;

const withConditions = (
  conditions: { type: string; message: string; lastTransitionTime: string }[],
  meta = {},
) =>
  ({
    ...cluster,
    attributes: { ...cluster.attributes, conditions },
    meta: { ...cluster.meta, ...meta },
  }) as unknown as KafkaCluster;

// A virtual cluster is a Kafka cluster with meta.kind set to the VKC kind.
// It has no Kafka version and is not managed by Strimzi.
const virtualCluster = {
  id: "virtual-cluster-1",
  type: "kafkas",
  attributes: {
    name: "my-virtual-cluster",
    namespace: "kroxylicious",
    status: "Ready",
    conditions: [],
  },
  meta: {
    kind: VIRTUAL_CLUSTER_KIND,
    managed: false,
    privileges: [],
  },
} as unknown as KafkaCluster;

const meta = {
  component: ClusterCard,
  decorators: [
    (Story) => (
      <QueryClientProvider client={queryClient}>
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

export const Default: Story = {
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement);
    // Regular cluster: Kafka version shown, no virtual label, no target cluster
    await expect(await canvas.findByText("3.8.0")).toBeInTheDocument();
    await expect(
      canvas.queryByText(/virtual cluster/i),
    ).not.toBeInTheDocument();
  },
};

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
        type: "Error",
        message: "Broker 1 is not reachable.",
        lastTransitionTime: "2025-01-15T10:00:00Z",
      },
      {
        type: "Warning",
        message: "Kafka version is outdated.",
        lastTransitionTime: "2025-01-14T08:30:00Z",
      },
    ]),
  },
};

export const ReconciliationPaused: Story = {
  args: {
    cluster: withConditions(
      [
        {
          type: "ReconciliationPaused",
          message: "Reconciliation is paused.",
          lastTransitionTime: "2025-01-15T10:00:00Z",
        },
      ],
      { reconciliationPaused: true },
    ),
  },
};

export const NotManaged: Story = {
  args: {
    cluster: withConditions([], { managed: false }),
  },
};

export const VirtualCluster: Story = {
  args: {
    cluster: virtualCluster,
    targetCluster: { id: "cluster-1", name: "my-kafka-cluster" },
  },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement);

    // Virtual label next to the name and the virtual card title
    await expect(
      await canvas.findByText("my-virtual-cluster"),
    ).toBeInTheDocument();
    await expect(
      canvas.getAllByText(/virtual cluster/i).length,
    ).toBeGreaterThan(0);

    // No Kafka version for virtual clusters
    await expect(canvas.queryByText(/kafka version/i)).not.toBeInTheDocument();

    // Target cluster link opens the Kafka cluster in a new tab
    const link = canvas.getByRole("link", { name: /my-kafka-cluster/i });
    await expect(link).toHaveAttribute("href", "/kafka/cluster-1");
    await expect(link).toHaveAttribute("target", "_blank");
  },
};

// The target cluster is not known (or not configured in the console)
export const VirtualClusterNoTarget: Story = {
  args: {
    cluster: virtualCluster,
    targetCluster: undefined,
  },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement);
    await canvas.findByText("my-virtual-cluster");
    await expect(
      canvas.queryByRole("link", { name: /my-kafka-cluster/i }),
    ).not.toBeInTheDocument();
  },
};

export const VirtualClusterLoading: Story = {
  args: {
    cluster: virtualCluster,
    isLoading: true,
  },
};

export const VirtualClusterWithWarnings: Story = {
  args: {
    cluster: {
      ...virtualCluster,
      attributes: {
        ...virtualCluster.attributes,
        conditions: [
          {
            type: "Warning",
            message: "Upstream cluster is unreachable.",
            lastTransitionTime: "2025-01-15T10:00:00Z",
          },
        ],
      },
    } as unknown as KafkaCluster,
    targetCluster: { id: "cluster-1", name: "my-kafka-cluster" },
  },
};
