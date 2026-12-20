import { useState } from "react";
import type { Meta, StoryObj } from "@storybook/react-vite";
import { expect, within } from "storybook/test";
import { FiltersPageView } from "./FiltersPage";
import type { FilterDirection } from "./FiltersPage";
import {
  MOCK_FILTERS,
  MOCK_FILTER_DESCRIPTIONS,
  missingFilter,
  restrictedFilter,
  unreadableFilter,
} from "@/api/mocks/kroxylicious";

const meta = {
  component: FiltersPageView,
  parameters: { layout: "fullscreen" },
  args: {
    chain: MOCK_FILTERS,
    direction: "inbound",
    onDirectionChange: () => {},
    onSelectFilter: () => {},
    onClearSelection: () => {},
    isLoading: false,
    isError: false,
    showLearning: true,
  },
} satisfies Meta<typeof FiltersPageView>;

export default meta;
type Story = StoryObj<typeof meta>;

export const Default: Story = {
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement);
    await expect(
      await canvas.findByRole("heading", { level: 1, name: /filters/i }),
    ).toBeInTheDocument();
    // Inbound tab is shown with all filters in chain order
    await expect(
      await canvas.findByRole("tab", { name: /inbound filter chain/i }),
    ).toBeInTheDocument();
    const rows = canvas.getAllByRole("row");
    // Header row + one row per filter
    await expect(rows).toHaveLength(MOCK_FILTERS.length + 1);
    await expect(
      await canvas.findByText("validate-records"),
    ).toBeInTheDocument();
  },
};

export const Outbound: Story = {
  args: { direction: "outbound" },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement);
    // The same filters, in reverse order
    const rows = canvas.getAllByRole("row");
    await expect(rows).toHaveLength(MOCK_FILTERS.length + 1);
    const names = rows
      .slice(1)
      .map((row) => row.textContent ?? "")
      .map((text) =>
        MOCK_FILTERS.findIndex((f) => text.includes(f.attributes.name!)),
      );
    await expect(names).toEqual([2, 1, 0]);
  },
};

export const Interactive: Story = {
  render: (args) => {
    // eslint-disable-next-line react-hooks/rules-of-hooks
    const [direction, setDirection] = useState<FilterDirection>(args.direction);
    // eslint-disable-next-line react-hooks/rules-of-hooks
    const [selected, setSelected] = useState<string | undefined>(undefined);
    return (
      <FiltersPageView
        {...args}
        direction={direction}
        onDirectionChange={setDirection}
        selectedFilterId={selected}
        onSelectFilter={(filter) => setSelected(filter.id)}
        onClearSelection={() => setSelected(undefined)}
        described={selected ? MOCK_FILTER_DESCRIPTIONS[selected] : undefined}
      />
    );
  },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement);
    await canvas.findByText("validate-records");
    await canvas.getByRole("row", { name: /validate-records/i }).click();
    // The drawer opens with the filter's YAML
    await expect(
      await canvas.findByText(/kind: KafkaProtocolFilter/i),
    ).toBeInTheDocument();
  },
};

export const WithRestrictedFeedback: Story = {
  args: {
    chain: [MOCK_FILTERS[0], restrictedFilter(1), MOCK_FILTERS[2]],
  },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement);
    await expect(
      await canvas.findByText(
        "This is a filter that you do not have permission to view",
      ),
    ).toBeInTheDocument();
  },
};

export const UnreadableAndMissing: Story = {
  args: {
    chain: [
      MOCK_FILTERS[0],
      unreadableFilter("broken-filter"),
      missingFilter("deleted-filter"),
    ],
  },
};

export const NoFilters: Story = {
  args: { chain: [] },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement);
    await expect(
      await canvas.findByText(/no filters running/i),
    ).toBeInTheDocument();
    await expect(
      await canvas.findByRole('heading', { name: /no filters/i }),
    ).toBeInTheDocument();
    await expect(
      await canvas.findByRole('link', { name: /learn more about filters/i }),
    ).toBeInTheDocument();
  },
};

/** The learn more link is hidden when learning links are disabled. */
export const NoFiltersWithoutLearning: Story = {
  args: { chain: [], showLearning: false },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement);
    await expect(
      await canvas.findByText(/no filters running/i),
    ).toBeInTheDocument();
    await expect(
      canvas.queryByRole('link', { name: /learn more about filters/i }),
    ).not.toBeInTheDocument();
  },
};

export const Loading: Story = {
  args: { chain: [], isLoading: true },
};

export const LoadError: Story = {
  args: { chain: [], isError: true },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement);
    await expect(
      await canvas.findByText(/unable to load filters/i),
    ).toBeInTheDocument();
    await expect(
      canvas.queryByText(/no filters running/i),
    ).not.toBeInTheDocument();
  },
};
