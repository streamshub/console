import type { Meta, StoryObj } from '@storybook/react';
import { expect, within } from 'storybook/test';
import { MemoryRouter } from 'react-router';
import { FilterCard } from './FilterCard';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import {
  MOCK_FILTERS,
  missingFilter,
  restrictedFilter,
  unreadableFilter,
} from '@/api/mocks/kroxylicious';

const meta = {
  component: FilterCard,
  decorators: [
    (Story) => (
      <QueryClientProvider
        client={
          new QueryClient({ defaultOptions: { queries: { retry: false } } })
        }
      >
        <MemoryRouter>
          <div>
            <Story />
          </div>
        </MemoryRouter>
      </QueryClientProvider>
    ),
  ],
  parameters: {
    layout: 'padded',
  },
  args: {
    filters: MOCK_FILTERS,
    isLoading: false,
  },
} satisfies Meta<typeof FilterCard>;

export default meta;

type Story = StoryObj<typeof meta>;

export const Default: Story = {};

export const Loading: Story = {
  args: {
    filters: [],
    isLoading: true,
  },
};

export const NoFilters: Story = {
  args: {
    filters: [],
    isLoading: false,
  },
};

export const SingleFilter: Story = {
  args: {
    filters: [MOCK_FILTERS[0]],
  },
};

export const LoadError: Story = {
  args: {
    filters: [],
    isError: true,
  },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement);
    await expect(
      canvas.queryByText(/no filters running/i),
    ).not.toBeInTheDocument();
  },
};

export const WithRestrictedFilter: Story = {
  args: {
    filters: [MOCK_FILTERS[0], restrictedFilter(1), MOCK_FILTERS[2]],
  },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement);
    await expect(
      await canvas.findByText(
        'This is a filter that you do not have permission to view',
      ),
    ).toBeInTheDocument();
    // Restricted entries are not links
    await expect(canvas.getAllByRole('link')).toHaveLength(2);
  },
};

export const UnreadableFilterType: Story = {
  args: {
    filters: [MOCK_FILTERS[0], unreadableFilter('broken-filter')],
  },
};

export const MissingFilter: Story = {
  args: {
    filters: [MOCK_FILTERS[0], missingFilter('deleted-filter'), MOCK_FILTERS[2]],
  },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement);
    await expect(await canvas.findByText('deleted-filter')).toBeInTheDocument();
    await expect(canvas.getByText('Type unavailable')).toBeInTheDocument();
  },
};

export const ClassNameAndUnknownTypes: Story = {
  args: {
    filters: [
      {
        ...MOCK_FILTERS[2],
        attributes: {
          name: 'encrypt-by-class',
          filterType: 'io.kroxylicious.filter.encryption.RecordEncryption',
        },
      },
      {
        ...MOCK_FILTERS[0],
        id: 'a3JveHlsaWNpb3VzLGF1dGh6',
        attributes: { name: 'acl-rules', filterType: 'Authorization' },
      },
    ],
  },
};

export const RepeatedFilter: Story = {
  args: {
    filters: [MOCK_FILTERS[0], MOCK_FILTERS[1], MOCK_FILTERS[0]],
  },
};
