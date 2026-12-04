import { useState } from 'react';
import type { Meta, StoryObj } from '@storybook/react-vite';
import { expect, fn, userEvent, within } from 'storybook/test';
import { ClusterSearchParams } from '@/api/types';
import { ClustersAdvancedSearch } from './ClustersAdvanceSearch';

const projects = ['kafka-prod', 'kafka-dev', 'payments'];
const proxies = [
  { id: 'proxy-1', name: 'my-proxy' },
  { id: 'proxy-2', name: 'edge-proxy' },
];

const meta = {
  component: ClustersAdvancedSearch,
  args: {
    filters: {},
    onSearch: fn(),
    projects,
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
  parameters: { layout: 'padded' },
} satisfies Meta<typeof ClustersAdvancedSearch>;

export default meta;
type Story = StoryObj<typeof meta>;

// The panel is rendered in a portal on document.body, outside the canvas
const body = () => within(document.body);

async function openPanel(canvasElement: HTMLElement) {
  const canvas = within(canvasElement);
  // Check the toggle's accessible name in your PatternFly version if this fails
  await userEvent.click(await canvas.findByRole('button', { name: /advanced/i }));
}

export const Default: Story = {};

export const WithoutVirtualClusters: Story = {
  args: { hasVirtualClusters: false, proxies: [] },
};

export const VirtualClustersWithoutDeployments: Story = {
  args: { hasVirtualClusters: true, proxies: [] },
};

export const WithAppliedFilters: Story = {
  args: { filters: { type: 'virtual', project: 'payments', proxy: 'proxy-1' } },
};

export const PanelShowsAllThreeFilters: Story = {
  play: async ({ canvasElement }) => {
    await openPanel(canvasElement);
    await expect(await body().findByRole('button', { name: /type/i })).toBeInTheDocument();
    await expect(body().getByRole('button', { name: /project/i })).toBeInTheDocument();
    await expect(body().getByRole('button', { name: /kroxylicious/i })).toBeInTheDocument();
  },
};

export const DeploymentFilterHiddenWithoutDeployments: Story = {
  args: { proxies: [] },
  play: async ({ canvasElement }) => {
    await openPanel(canvasElement);
    await expect(await body().findByRole('button', { name: /type/i })).toBeInTheDocument();
    await expect(body().queryByRole('button', { name: /kroxylicious/i })).not.toBeInTheDocument();
  },
};

export const VirtualTypeOptionHiddenWithoutVirtualClusters: Story = {
  args: { hasVirtualClusters: false, proxies: [] },
  play: async ({ canvasElement }) => {
    await openPanel(canvasElement);
    await userEvent.click(await body().findByRole('button', { name: /type/i }));
    await expect(await body().findAllByRole('option')).toHaveLength(2); // All + Kafka cluster
  },
};

export const SelectingTypeAppliesImmediately: Story = {
  play: async ({ canvasElement, args }) => {
    await openPanel(canvasElement);
    await userEvent.click(await body().findByRole('button', { name: /type/i }));
    await userEvent.click(await body().findByRole('option', { name: /virtual/i }));

    await expect(args.onSearch).toHaveBeenLastCalledWith(
      expect.objectContaining({ type: 'virtual' })
    );
  },
};

export const SelectingProjectKeepsOtherFilters: Story = {
  args: { filters: { type: 'kafka' } },
  play: async ({ canvasElement, args }) => {
    await openPanel(canvasElement);
    await userEvent.click(await body().findByRole('button', { name: /project/i }));
    await userEvent.click(await body().findByRole('option', { name: 'payments' }));

    await expect(args.onSearch).toHaveBeenLastCalledWith(
      expect.objectContaining({ type: 'kafka', project: 'payments' })
    );
  },
};

export const SearchByNameOnEnter: Story = {
  play: async ({ canvasElement, args }) => {
    const canvas = within(canvasElement);
    await userEvent.type(await canvas.findByRole('textbox'), 'orders{enter}');

    await expect(args.onSearch).toHaveBeenLastCalledWith(
      expect.objectContaining({ name: 'orders' })
    );
  },
};