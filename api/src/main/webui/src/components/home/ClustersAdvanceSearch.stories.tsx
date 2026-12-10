import { useState } from "react";
import type { Meta, StoryObj } from "@storybook/react-vite";
import { expect, fn, userEvent, waitFor, within } from "storybook/test";
import { ClusterSearchParams } from "@/api/types";
import { ClustersAdvancedSearch } from "./ClustersAdvanceSearch";

const namespaces = ["kafka-prod", "kafka-dev", "payments"];
const proxies = [
  { id: "proxy-1", name: "my-proxy" },
  { id: "proxy-2", name: "edge-proxy" },
];

const meta = {
  component: ClustersAdvancedSearch,
  args: {
    filters: {},
    onSearch: fn(),
    namespaces,
    hasVirtualClusters: true,
    proxies,
  },
  render: (args) => {
    // eslint-disable-next-line react-hooks/rules-of-hooks
    const [filters, setFilters] = useState<ClusterSearchParams>(args.filters);
    return (
      <ClustersAdvancedSearch
        {...args}
        filters={filters}
        onSearch={(p) => {
          setFilters(p);
          args.onSearch(p);
        }}
      />
    );
  },
  parameters: { layout: "padded" },
} satisfies Meta<typeof ClustersAdvancedSearch>;

export default meta;
type Story = StoryObj<typeof meta>;

const body = () => within(document.body);

// Everything inside the advanced panel (role="dialog"), so the search input's
// own "Reset" (clear) button is never confused with the panel's Reset button
const panel = async () => within(await body().findByRole("dialog"));

async function openPanel(canvasElement: HTMLElement) {
  const canvas = within(canvasElement);
  // Check the toggle's accessible name in your PatternFly version if this fails
  await userEvent.click(
    await canvas.findByRole("button", { name: /advanced/i }),
  );
  return panel();
}

async function selectOption(
  p: ReturnType<typeof within>,
  toggleName: RegExp,
  optionName: string | RegExp,
) {
  await userEvent.click(await p.findByRole("button", { name: toggleName }));
  await userEvent.click(await p.findByRole("option", { name: optionName }));
}

export const Default: Story = {};

export const WithoutVirtualClusters: Story = {
  args: { hasVirtualClusters: false, proxies: [] },
};

export const VirtualClustersWithoutDeployments: Story = {
  args: { hasVirtualClusters: true, proxies: [] },
};

export const WithAppliedFilters: Story = {
  args: {
    filters: {
      type: "virtual",
      namespace: "payments",
      proxy: "proxy-1",
      name: "orders",
    },
  },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement);
    await expect(await canvas.findByRole("textbox")).toHaveValue(
      "type=virtual namespace=payments proxy=my-proxy orders",
    );
  },
};

export const PanelShowsAllThreeFilters: Story = {
  play: async ({ canvasElement }) => {
    const p = await openPanel(canvasElement);
    await expect(
      await p.findByRole("button", { name: /type/i }),
    ).toBeInTheDocument();
    await expect(
      p.getByRole("button", { name: /namespace/i }),
    ).toBeInTheDocument();
    await expect(
      p.getByRole("button", { name: /kroxylicious/i }),
    ).toBeInTheDocument();
    await expect(
      p.getByRole("button", { name: /submit/i }),
    ).toBeInTheDocument();
    await expect(p.getByRole("button", { name: /reset/i })).toBeInTheDocument();
  },
};

export const DeploymentFilterHiddenWithoutDeployments: Story = {
  args: { proxies: [] },
  play: async ({ canvasElement }) => {
    const p = await openPanel(canvasElement);
    await expect(
      await p.findByRole("button", { name: /type/i }),
    ).toBeInTheDocument();
    await expect(
      p.queryByRole("button", { name: /kroxylicious/i }),
    ).not.toBeInTheDocument();
  },
};

export const VirtualTypeOptionHiddenWithoutVirtualClusters: Story = {
  args: { hasVirtualClusters: false, proxies: [] },
  play: async ({ canvasElement }) => {
    const p = await openPanel(canvasElement);
    await userEvent.click(await p.findByRole("button", { name: /type/i }));
    await expect(await p.findAllByRole("option")).toHaveLength(2); // All + Kafka cluster
  },
};

// Selecting rewrites the search input but does NOT apply the filter yet
export const SelectingTypeUpdatesSearchInput: Story = {
  play: async ({ canvasElement, args }) => {
    const canvas = within(canvasElement);
    const p = await openPanel(canvasElement);
    await selectOption(p, /type/i, /virtual/i);

    await expect(canvas.getByRole("textbox")).toHaveValue("type=virtual");
    await expect(args.onSearch).not.toHaveBeenCalled();
  },
};

export const SelectingTypeAndNamespaceThenSubmit: Story = {
  play: async ({ canvasElement, args }) => {
    const canvas = within(canvasElement);
    const p = await openPanel(canvasElement);
    await selectOption(p, /type/i, /kafka/i);
    await selectOption(p, /namespace/i, "payments");

    await expect(canvas.getByRole("textbox")).toHaveValue(
      "type=kafka namespace=payments",
    );

    await userEvent.click(p.getByRole("button", { name: /submit/i }));

    await expect(args.onSearch).toHaveBeenLastCalledWith(
      expect.objectContaining({ type: "physical", namespace: "payments" }),
    );
    // Submit closes the panel
    await waitFor(() =>
      expect(body().queryByRole("dialog")).not.toBeInTheDocument(),
    );
  },
};

export const SelectingNamespaceKeepsOtherFilters: Story = {
  args: { filters: { type: "physical" } },
  play: async ({ canvasElement, args }) => {
    const p = await openPanel(canvasElement);
    await selectOption(p, /namespace/i, "payments");
    await userEvent.click(p.getByRole("button", { name: /submit/i }));

    await expect(args.onSearch).toHaveBeenLastCalledWith(
      expect.objectContaining({ type: "physical", namespace: "payments" }),
    );
  },
};

// Choosing "All" removes that token from the input
export const ChoosingAllRemovesToken: Story = {
  args: { filters: { type: "physical", namespace: "payments" } },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement);
    const p = await openPanel(canvasElement);
    await selectOption(p, /namespace/i, /all/i);

    await expect(canvas.getByRole("textbox")).toHaveValue("type=kafka");
  },
};

// Panel Reset clears the form but applies nothing until Submit
export const PanelResetClearsFormWithoutApplying: Story = {
  args: { filters: { type: "physical", namespace: "payments" } },
  play: async ({ canvasElement, args }) => {
    const canvas = within(canvasElement);
    const p = await openPanel(canvasElement);
    await userEvent.click(p.getByRole("button", { name: /reset/i }));

    await expect(canvas.getByRole("textbox")).toHaveValue("");
    await expect(args.onSearch).not.toHaveBeenCalled();

    await userEvent.click(p.getByRole("button", { name: /submit/i }));
    await expect(args.onSearch).toHaveBeenLastCalledWith(
      expect.objectContaining({
        type: undefined,
        namespace: undefined,
        name: undefined,
        proxy: undefined,
      }),
    );
  },
};

// The search input's own clear (x) button clears every filter and applies at once
export const ClearButtonClearsAllFilters: Story = {
  args: {
    filters: { type: "physical", namespace: "payments", name: "orders" },
  },
  play: async ({ canvasElement, args }) => {
    const canvas = within(canvasElement);
    await userEvent.click(
      await canvas.findByRole("button", { name: /reset/i }),
    );

    await expect(canvas.getByRole("textbox")).toHaveValue("");
    await expect(args.onSearch).toHaveBeenLastCalledWith(
      expect.objectContaining({
        type: undefined,
        namespace: undefined,
        name: undefined,
      }),
    );
  },
};

// The panel selects reflect text typed by hand
export const TypedTokensAreReflectedInPanel: Story = {
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement);
    await userEvent.type(
      await canvas.findByRole("textbox"),
      "type=virtual namespace=payments",
    );
    const p = await openPanel(canvasElement);

    await expect(p.getByRole("button", { name: /type/i })).toHaveTextContent(
      /virtual/i,
    );
    await expect(
      p.getByRole("button", { name: /namespace/i }),
    ).toHaveTextContent("payments");
  },
};

export const SearchByTokensOnEnter: Story = {
  play: async ({ canvasElement, args }) => {
    const canvas = within(canvasElement);
    await userEvent.type(
      await canvas.findByRole("textbox"),
      "type=virtual namespace=payments proxy=my-proxy orders{Enter}",
    );

    await expect(args.onSearch).toHaveBeenLastCalledWith(
      expect.objectContaining({
        type: "virtual",
        namespace: "payments",
        proxy: "proxy-1", // name is resolved to the proxy id
        name: "orders",
      }),
    );
  },
};

export const SearchByNameOnEnter: Story = {
  play: async ({ canvasElement, args }) => {
    const canvas = within(canvasElement);
    await userEvent.type(await canvas.findByRole("textbox"), "orders{Enter}");

    await expect(args.onSearch).toHaveBeenLastCalledWith(
      expect.objectContaining({ name: "orders" }),
    );
  },
};

// An unknown type value is treated as plain text, not as a type filter
export const UnknownTypeValueBecomesName: Story = {
  play: async ({ canvasElement, args }) => {
    const canvas = within(canvasElement);
    await userEvent.type(await canvas.findByRole("textbox"), "type=foo{Enter}");

    await expect(args.onSearch).toHaveBeenLastCalledWith(
      expect.objectContaining({ type: undefined, name: "type=foo" }),
    );
  },
};

export const EscapeClosesPanel: Story = {
  play: async ({ canvasElement }) => {
    const p = await openPanel(canvasElement);
    const dialog = await body().findByRole("dialog");
    // Focus moves into the panel after a tick
    await waitFor(() =>
      expect(dialog).toContainElement(document.activeElement as HTMLElement),
    );
    await userEvent.keyboard("{Escape}");

    await waitFor(() =>
      expect(p.queryByRole("dialog")).not.toBeInTheDocument(),
    );
  },
};
