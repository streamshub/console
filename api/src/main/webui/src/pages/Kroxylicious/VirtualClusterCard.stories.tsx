import type { Meta, StoryObj } from "@storybook/react";
import { MemoryRouter } from "react-router";
import { expect, userEvent, within } from "storybook/test";
import type { KafkaCluster } from "@/api/types";
import { VirtualClustersCard } from "./VirtualClustersCard";
import { VIRTUAL_CLUSTER_KIND } from "@/utils/virtualCluster";

const makeCluster = (id: string, name: string): KafkaCluster =>
  ({
    id,
    type: "kafkas",
    attributes: { name, namespace: "kroxylicious", status: "Ready" },
    meta: {
      kind: VIRTUAL_CLUSTER_KIND,
      authentication: { method: "anonymous" },
    },
  }) as KafkaCluster;

const meta = {
  component: VirtualClustersCard,
  decorators: [
    (Story) => (
      <MemoryRouter>
        <Story />
      </MemoryRouter>
    ),
  ],
  args: {
    virtualClusters: [
      makeCluster("vc-1", "virtual-one"),
      makeCluster("vc-2", "virtual-two"),
    ],
    isLoading: false,
  },
} satisfies Meta<typeof VirtualClustersCard>;

export default meta;
type Story = StoryObj<typeof meta>;

export const WithVirtualClusters: Story = {
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement);

    const first = await canvas.findByRole("link", { name: "virtual-one" });
    await expect(first).toHaveAttribute("href", "/kafka/vc-1");

    const second = canvas.getByRole("link", { name: "virtual-two" });
    await expect(second).toHaveAttribute("href", "/kafka/vc-2");

    // The empty state and its docs link are not shown
    await expect(
      canvas.queryByRole("link", { name: /learn more/i }),
    ).not.toBeInTheDocument();
  },
};

export const SingleVirtualCluster: Story = {
  args: { virtualClusters: [makeCluster("vc-1", "virtual-one")] },
};

export const ManyVirtualClusters: Story = {
  args: {
    virtualClusters: Array.from({ length: 15 }, (_, i) =>
      makeCluster(`vc-${i + 1}`, `virtual-cluster-${i + 1}`),
    ),
  },
};

export const LongNames: Story = {
  args: {
    virtualClusters: [
      makeCluster(
        "vc-1",
        "a-very-long-virtual-cluster-name-that-might-overflow-the-card-body",
      ),
    ],
  },
};

export const Empty: Story = {
  args: { virtualClusters: [] },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement);

    const link = await canvas.findByRole("link", { name: /learn more/i });
    await expect(link).toHaveAttribute("href", "#");
    await expect(link).toHaveAttribute("target", "_blank");
    await expect(link).toHaveAttribute(
      "rel",
      expect.stringContaining("noopener"),
    );
  },
};

export const Loading: Story = {
  args: { virtualClusters: [], isLoading: true },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement);
    // Neither the list nor the empty state is shown while loading
    await expect(
      canvas.queryByRole("link", { name: /learn more/i }),
    ).not.toBeInTheDocument();
  },
};

export const Collapsed: Story = {
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement);

    await expect(
      await canvas.findByRole("link", { name: "virtual-one" }),
    ).toBeVisible();

    // PatternFly's expand toggle is the only button in the header
    await userEvent.click(canvas.getByRole("button"));

    await expect(
      canvas.getByRole("link", { name: "virtual-one" }),
    ).not.toBeVisible();
  },
};
