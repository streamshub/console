import type { Meta, StoryObj } from "@storybook/react";
import type { UseQueryResult } from "@tanstack/react-query";
import { MemoryRouter } from "react-router";
import { expect, fn, userEvent, within } from "storybook/test";
import type { KafkaProxy, ListResponse } from "@/api/types";
import { KroxyliciousDataView } from "./KroxyliciousDataView";

const makeProxy = (n: number, namespace = "kroxylicious"): KafkaProxy => ({
  id: `cHJveHktJHtufQ${n}`,
  type: "kafkaproxies",
  attributes: { name: `proxy-${n}`, namespace },
});

const proxies = [makeProxy(1), makeProxy(2, "messaging")];

const makeResult = (
  data: KafkaProxy[],
  overrides: Record<string, unknown> = {},
) =>
  ({
    data: { data, meta: { page: { total: data.length } } },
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
        <Story />
      </MemoryRouter>
    ),
  ],
  args: {
    proxyResult: makeResult(proxies),
    onDataViewChange: fn(),
    totalCount: proxies.length,
    platform: "Kubernetes v1.29",
  },
} satisfies Meta<typeof KroxyliciousDataView>;

export default meta;
type Story = StoryObj<typeof meta>;

export const Default: Story = {
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement);
    await expect(await canvas.findByText("proxy-1")).toBeInTheDocument();
    await expect(canvas.getByText("proxy-2")).toBeInTheDocument();
  },
};

export const SingleProxy: Story = {
  args: {
    proxyResult: makeResult([makeProxy(1)]),
    totalCount: 1,
  },
};

export const ManyProxies: Story = {
  args: (() => {
    const many = Array.from({ length: 25 }, (_, i) =>
      makeProxy(i + 1, i % 2 === 0 ? "kroxylicious" : "messaging"),
    );
    return { proxyResult: makeResult(many), totalCount: many.length };
  })(),
};

export const LongNames: Story = {
  args: {
    proxyResult: makeResult([
      {
        ...makeProxy(1),
        attributes: {
          name: "a-very-long-proxy-name-that-should-truncate-in-the-table-cell",
          namespace: "a-very-long-namespace-name",
        },
      },
    ]),
    totalCount: 1,
  },
};

export const NoPlatform: Story = {
  args: { platform: undefined },
};

export const Loading: Story = {
  args: {
    proxyResult: makeResult([], {
      data: undefined,
      isLoading: true,
      isPending: true,
      isSuccess: false,
      status: "pending",
    }),
    totalCount: undefined,
  },
};

export const NoProxies: Story = {
  args: { proxyResult: makeResult([]), totalCount: 0 },
  play: async ({ canvasElement }) => {
    await expect(canvasElement).toBeEmptyDOMElement();
  },
};

export const NoFilterMatches: Story = {
  args: { proxyResult: makeResult([]), totalCount: 2 },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement);
    await expect(await canvas.findByRole("textbox")).toBeInTheDocument();
  },
};

export const ViewConfigurationLink: Story = {
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement);
    const buttons = await canvas.findAllByRole("button", {
      name: /view configuration/i,
    });
    await expect(buttons).toHaveLength(2);
  },
};

export const FilterByName: Story = {
  play: async ({ canvasElement, args }) => {
    const canvas = within(canvasElement);
    await userEvent.type(await canvas.findByRole("textbox"), "proxy-1{enter}");
    await expect(args.onDataViewChange).toHaveBeenCalled();
  },
};
