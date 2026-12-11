import type { Meta, StoryObj } from "@storybook/react";
import { expect, fn, userEvent, within } from "storybook/test";
import type { ProxyFilter } from "@/api/types";
import { FilterChainTable } from "./FilterChainTable";

const filters: ProxyFilter[] = [
  { name: "validate-records", type: "RecordValidation" },
  { name: "check-token", type: "OauthBearerValidation" },
  { name: "encrypt-records", type: "RecordEncryption" },
];

// Row 0 is the header, so data rows start at index 1
const dataRows = (root: HTMLElement): HTMLElement[] =>
  within(root).getAllByRole("row").slice(1);

const rowNames = (root: HTMLElement): (string | null)[] =>
  dataRows(root).map((row) => within(row).getAllByRole("cell")[0].textContent);

const meta = {
  component: FilterChainTable,
  args: {
    filters,
    direction: "inbound",
    onSelectFilter: fn(),
  },
} satisfies Meta<typeof FilterChainTable>;

export default meta;
type Story = StoryObj<typeof meta>;

export const Inbound: Story = {
  play: async ({ canvasElement }) => {
    await within(canvasElement).findByText("validate-records");
    await expect(rowNames(canvasElement)).toEqual([
      "validate-records",
      "check-token",
      "encrypt-records",
    ]);
  },
};

// Outbound shows the same chain in reverse order
export const Outbound: Story = {
  args: { direction: "outbound" },
  play: async ({ canvasElement }) => {
    await within(canvasElement).findByText("validate-records");
    await expect(rowNames(canvasElement)).toEqual([
      "encrypt-records",
      "check-token",
      "validate-records",
    ]);
  },
};

export const TypeLabels: Story = {
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement);

    await expect(
      await canvas.findByText("Record Validation", {
        selector: ".pf-v6-c-label__text",
      }),
    ).toBeInTheDocument();

    await expect(
      canvas.getByText("Oauth Bearer validation", {
        selector: ".pf-v6-c-label__text",
      }),
    ).toBeInTheDocument();

    await expect(
      canvas.getByText("Record Encryption", {
        selector: ".pf-v6-c-label__text",
      }),
    ).toBeInTheDocument();
  },
};
export const SelectRow: Story = {
  play: async ({ canvasElement, args }) => {
    const canvas = within(canvasElement);
    await userEvent.click(await canvas.findByText("check-token"));
    await expect(args.onSelectFilter).toHaveBeenCalledWith(filters[1]);
  },
};

// Hover styling is visual: open this story and move the mouse over a row
export const HoverRow: Story = {
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement);
    await userEvent.hover(await canvas.findByText("check-token"));
  },
};

export const SingleFilter: Story = {
  args: { filters: [filters[0]] },
};

// A type that is not in TYPE_KEYS falls back to the raw value
export const UnknownType: Story = {
  args: { filters: [{ name: "custom-filter", type: "SomethingNew" }] },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement);
    await expect(await canvas.findByText("SomethingNew")).toBeInTheDocument();
  },
};

export const LongNames: Story = {
  args: {
    filters: [
      {
        name: "a-very-long-filter-name-that-should-not-break-the-table-layout",
        type: "RecordEncryption",
      },
    ],
  },
};

export const ManyFilters: Story = {
  args: {
    filters: Array.from({ length: 12 }, (_, i) => ({
      name: `filter-${i + 1}`,
      type: "RecordValidation",
    })),
  },
};

export const NoFilters: Story = {
  args: { filters: [] },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement);
    const link = await canvas.findByRole("link", { name: /learn more/i });
    await expect(link).toHaveAttribute(
      "href",
      expect.stringContaining("assembly-built-in-filters-proxy"),
    );
    await expect(link).toHaveAttribute("target", "_blank");
    await expect(canvas.queryByRole("table")).not.toBeInTheDocument();
  },
};
