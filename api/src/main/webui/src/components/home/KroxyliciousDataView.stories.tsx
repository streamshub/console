import type { Meta, StoryObj } from "@storybook/react";
import type { UseQueryResult } from "@tanstack/react-query";
import { MemoryRouter } from "react-router";
import { fn } from "storybook/test";
import type { KafkaProxy, ListResponse } from "@/api/types";
import { KroxyliciousDataView } from "./KroxyliciousDataView";

const proxies: KafkaProxy[] = [
  {
    id: "proxy-1",
    type: "kafkaProxies",
    attributes: { name: "my-proxy", namespace: "kroxylicious" },
  },
  {
    id: "proxy-2",
    type: "kafkaProxies",
    attributes: { name: "edge-proxy", namespace: "messaging" },
  },
  {
    id: "proxy-3",
    type: "kafkaProxies",
    attributes: {
      name: "a-very-long-proxy-name-that-should-truncate-in-the-table-cell",
      namespace: "a-very-long-namespace-name",
    },
  },
];

// Helper so each story only states what differs
const makeResult = (overrides: Record<string, unknown> = {}) =>
  ({
    data: { data: proxies },
    isLoading: false,
    isPending: false,
    isError: false,
    isSuccess: true,
    error: null,
    status: "success",
    fetchStatus: "idle",
    ...overrides,
  }) as unknown as UseQueryResult<ListResponse<KafkaProxy>, Error>;

const meta = {
  component: KroxyliciousDataView,
  decorators: [
    (Story) => (
      <MemoryRouter>
        <div
          onClickCapture={(e) => {
            if ((e.target as HTMLElement).closest("a")) e.preventDefault();
          }}
        >
          <Story />
        </div>
      </MemoryRouter>
    ),
  ],
  args: {
    proxyResult: makeResult(),
    onDataViewChange: fn(),
  },
} satisfies Meta<typeof KroxyliciousDataView>;

export default meta;
type Story = StoryObj<typeof meta>;

export const Default: Story = {};

export const Empty: Story = {
  args: { proxyResult: makeResult({ data: { data: [] } }) },
};

export const Loading: Story = {
  args: {
    proxyResult: makeResult({
      data: undefined,
      isLoading: true,
      isPending: true,
      isSuccess: false,
      status: "pending",
    }),
  },
};

export const ErrorState: Story = {
  args: {
    proxyResult: makeResult({
      data: undefined,
      isError: true,
      isSuccess: false,
      status: "error",
      error: new Error("Failed to load proxies"),
    }),
  },
};
