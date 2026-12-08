import type { Meta, StoryObj } from "@storybook/react";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { expect, userEvent, within } from "storybook/test";
import type { KafkaProxy } from "@/api/types";
import { KroxyliciousOverview } from "./KroxyliciousOverview";

const PROXY_ID = "a3JveHlsaWNpb3VzLG15LXByb3h5";

const MANIFEST = `apiVersion: kroxylicious.io/v1alpha1
kind: KafkaProxy
metadata:
  name: my-proxy
  namespace: kroxylicious
spec:
  infrastructure:
    proxyContainer:
      resources:
        limits:
          cpu: 500m
          memory: 512Mi
`;

const makeProxy = (manifest?: string): KafkaProxy => ({
  id: PROXY_ID,
  type: "kafkaproxies",
  attributes: {
    name: "my-proxy",
    namespace: "kroxylicious",
    manifest,
  },
});

function seededClient(proxy?: KafkaProxy) {
  const client = new QueryClient({
    defaultOptions: {
      queries: {
        retry: false,
        staleTime: Infinity,
      },
    },
  });

  const queryKey = ["kafka-proxy", PROXY_ID, undefined];

  if (proxy) {
    client.setQueryData(queryKey, {
      data: proxy,
    });
  } else {
    client.setQueryDefaults(queryKey, {
      queryFn: () => new Promise(() => {}),
    });
  }

  return client;
}

const withClient = (
  proxy?: KafkaProxy,
): Meta<typeof KroxyliciousOverview>["decorators"] => [
  (Story) => (
    <QueryClientProvider client={seededClient(proxy)}>
      <Story />
    </QueryClientProvider>
  ),
];

const meta = {
  component: KroxyliciousOverview,
  parameters: {
    layout: "fullscreen",
  },
  args: {
    proxyId: PROXY_ID,
  },
} satisfies Meta<typeof KroxyliciousOverview>;

export default meta;

type Story = StoryObj<typeof meta>;

// Overview page with a loaded proxy
export const Default: Story = {
  decorators: withClient(makeProxy(MANIFEST)),
};

// Clicking View configuration opens the drawer and displays YAML
export const ViewConfiguration: Story = {
  decorators: withClient(makeProxy(MANIFEST)),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement);

    await userEvent.click(
      await canvas.findByRole("button", {
        name: /view configuration/i,
      }),
    );

    // Verify the drawer is displayed
    await expect(
      await canvas.findByRole("heading", {
        name: /configuration/i,
      }),
    ).toBeVisible();

    // Verify YAML content
    await expect(await canvas.findByText(/kind: KafkaProxy/)).toBeVisible();

    // Verify the button is disabled while the drawer is open
    await expect(
      canvas.getByRole("button", {
        name: /view configuration/i,
      }),
    ).toBeDisabled();
  },
};

// Drawer displays loading skeletons
export const ConfigurationLoading: Story = {
  decorators: withClient(undefined),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement);

    await userEvent.click(
      await canvas.findByRole("button", {
        name: /view configuration/i,
      }),
    );

    await expect(
      await canvas.findByRole("heading", {
        name: /configuration/i,
      }),
    ).toBeVisible();

    // Manifest should not be displayed while loading
    await expect(
      canvas.queryByText(/kind: KafkaProxy/),
    ).not.toBeInTheDocument();
  },
};

// Proxy is loaded but manifest is unavailable
export const ConfigurationUnavailable: Story = {
  decorators: withClient(makeProxy(undefined)),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement);

    await userEvent.click(
      await canvas.findByRole("button", {
        name: /view configuration/i,
      }),
    );

    await expect(
      await canvas.findByRole("heading", {
        name: /configuration/i,
      }),
    ).toBeVisible();

    await expect(
      await canvas.findByRole("heading", {
        name: /error/i,
      }),
    ).toBeVisible();
  },
};

// Closing the drawer returns to the overview
export const CloseConfiguration: Story = {
  decorators: withClient(makeProxy(MANIFEST)),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement);

    await userEvent.click(
      await canvas.findByRole("button", {
        name: /view configuration/i,
      }),
    );

    await expect(await canvas.findByText(/kind: KafkaProxy/)).toBeVisible();

    // Close the drawer
    await userEvent.click(
      canvas.getByRole("button", {
        name: /close/i,
      }),
    );

    // Verify the View configuration button is enabled again
    await expect(
      canvas.getByRole("button", {
        name: /view configuration/i,
      }),
    ).toBeEnabled();
  },
};
