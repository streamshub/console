import type { Meta, StoryObj } from "@storybook/react";
import { expect, userEvent, within } from "storybook/test";
import type { ProxyFilter } from "@/api/types";
import { FilterOverview } from "./FilterOverview";

const filters: ProxyFilter[] = [
  {
    name: "validate-records",
    type: "RecordValidation",
    manifest:
      "apiVersion: kroxylicious.io/v1alpha1\nkind: KafkaProtocolFilter\nmetadata:\n  name: validate-records\n",
  },
  { name: "encrypt-records", type: "RecordEncryption" }, // no manifest
];

const meta = {
  component: FilterOverview,
  parameters: { layout: "fullscreen" },
  args: { filters },
} satisfies Meta<typeof FilterOverview>;

export default meta;
type Story = StoryObj<typeof meta>;

const firstDataRowName = (canvas: ReturnType<typeof within>) =>
  within(canvas.getAllByRole("row")[1]).getAllByRole("cell")[0].textContent;

// Inbound is the default tab
export const Default: Story = {
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement);
    const inbound = await canvas.findByRole("tab", { name: /inbound/i });
    await expect(inbound).toHaveAttribute("aria-selected", "true");
    await expect(firstDataRowName(canvas)).toBe("validate-records");
  },
};

export const SwitchToOutbound: Story = {
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement);
    await userEvent.click(
      await canvas.findByRole("tab", { name: /outbound/i }),
    );

    await expect(
      canvas.getByRole("tab", { name: /outbound/i }),
    ).toHaveAttribute("aria-selected", "true");
    // Outbound is the chain in reverse
    await expect(firstDataRowName(canvas)).toBe("encrypt-records");
  },
};

export const SwitchBackToInbound: Story = {
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement);
    await userEvent.click(
      await canvas.findByRole("tab", { name: /outbound/i }),
    );
    await userEvent.click(canvas.getByRole("tab", { name: /inbound/i }));
    await expect(firstDataRowName(canvas)).toBe("validate-records");
  },
};

export const NoFilters: Story = {
  args: { filters: [] },
};

export const OpenFilterDefinition: Story = {
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement);
    await userEvent.click(await canvas.findByText("validate-records"));
    await expect(
      await canvas.findByText(/kind: KafkaProtocolFilter/),
    ).toBeInTheDocument();
  },
};

export const CloseFilterDefinition: Story = {
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement);
    await userEvent.click(await canvas.findByText("validate-records"));
    await userEvent.click(
      await canvas.findByRole("button", { name: /close/i }),
    );
    await expect(
      canvas.queryByText(/kind: KafkaProtocolFilter/),
    ).not.toBeInTheDocument();
  },
};

export const FilterDefinitionUnavailable: Story = {
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement);
    await userEvent.click(await canvas.findByText("encrypt-records"));
    await expect(await canvas.findByText(/could not be loaded/i)).toBeVisible();
  },
};
