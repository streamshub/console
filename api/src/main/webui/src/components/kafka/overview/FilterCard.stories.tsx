import type { Meta, StoryObj } from "@storybook/react";
import { MemoryRouter } from "react-router";
import type { ProxyFilter } from "@/api/types";
import { FilterCard } from "./FilterCard";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";

const filters: ProxyFilter[] = [
  {
    name: "record-validation-filter",
    type: "RecordValidation",
  },
  {
    name: "oauth-bearer-validation-filter",
    type: "OauthBearerValidation",
  },
  {
    name: "record-encryption-filter",
    type: "RecordEncryption",
  },
];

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
    layout: "padded",
  },
  args: {
    filters,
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
    filters: [filters[0]],
  },
};
