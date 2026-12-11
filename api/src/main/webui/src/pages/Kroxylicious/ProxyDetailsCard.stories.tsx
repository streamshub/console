import type { Meta, StoryObj } from "@storybook/react";
import { expect, within } from "storybook/test";
import type { KafkaProxy } from "@/api/types";
import { ProxyDetailsCard } from "./ProxyDetailsCard";

const makeProxy = (
  overrides: Partial<KafkaProxy["attributes"]> = {},
): KafkaProxy => ({
  id: "proxy-1",
  type: "kafkaproxies",
  attributes: {
    name: "my-proxy",
    namespace: "kroxylicious",
    conditions: [{ type: "Ready", status: "True" }],
    resources: { limits: { cpu: "500m", memory: "512Mi" } },
    ...overrides,
  },
});

const meta = {
  component: ProxyDetailsCard,
  args: {
    proxy: makeProxy(),
    isLoading: false,
  },
} satisfies Meta<typeof ProxyDetailsCard>;

export default meta;
type Story = StoryObj<typeof meta>;

export const Default: Story = {
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement);
    await expect(canvas.getByText("my-proxy")).toBeInTheDocument();
    await expect(canvas.getByText("Ready")).toBeInTheDocument();
    await expect(canvas.getByText("500m")).toBeInTheDocument();
    await expect(canvas.getByText("512Mi")).toBeInTheDocument();
  },
};

export const Loading: Story = {
  args: { proxy: undefined, isLoading: true },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement);
    await expect(canvas.queryByText("my-proxy")).not.toBeInTheDocument();
  },
};

export const NotReady: Story = {
  args: {
    proxy: makeProxy({ conditions: [{ type: "Ready", status: "False" }] }),
  },
};

// Remove the Failed story, there is no such state any more.

export const UnknownStatus: Story = {
  args: { proxy: makeProxy({ conditions: null }) }, // status not reported -> warning icon
};

export const MissingLimits: Story = {
  args: { proxy: makeProxy({ resources: null }) },
};

export const LongName: Story = {
  args: {
    proxy: makeProxy({
      name: "a-very-long-proxy-name-that-might-overflow-the-status-section",
    }),
  },
};

export const NoProxy: Story = {
  args: { proxy: undefined },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement);
    // Name, status and both limits all show N/A
    await expect(canvas.getAllByText("N/A").length).toBeGreaterThanOrEqual(3);
  },
};
