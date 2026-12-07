import type { Meta, StoryObj } from "@storybook/react";
import { MemoryRouter, Route, Routes } from "react-router";
import { Page } from "@patternfly/react-core";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { expect, within } from "storybook/test";
import { AppLayoutProvider } from "@/components/app/AppLayoutProvider";
import type { KafkaProxy } from "@/api/types";
import { KroxyliciousSidebar } from "./KroxyliciousSidebar";

const makeProxy = (id: string, name: string): KafkaProxy => ({
  id,
  type: "kafkaproxies",
  attributes: { name, namespace: "kroxylicious" },
});

const PROXY_1 = makeProxy("a3JveHlsaWNpb3VzLG15LXByb3h5", "my-proxy");
const PROXY_2 = makeProxy("a3JveHlsaWNpb3VzLGVkZ2UtcHJveHk", "edge-proxy");

function makeQueryClient(proxies: KafkaProxy[]) {
  const client = new QueryClient({
    defaultOptions: { queries: { retry: false, staleTime: Infinity } },
  });
  proxies.forEach((p) =>
    client.setQueryData(["kafka-proxy", p.id], { data: p }),
  );
  return client;
}

const meta = {
  component: KroxyliciousSidebar,
  parameters: {
    layout: "fullscreen",
    route: `/kroxylicious/${PROXY_1.id}/overview`,
  },
  decorators: [
    (Story, context) => (
      <QueryClientProvider client={makeQueryClient([PROXY_1, PROXY_2])}>
        <MemoryRouter initialEntries={[context.parameters.route]}>
          <AppLayoutProvider>
            <Routes>
              <Route
                path="/kroxylicious/:proxyId/*"
                element={
                  <Page sidebar={<Story />} isManagedSidebar={false}>
                    <div style={{ padding: 16 }}>Page content</div>
                  </Page>
                }
              />
            </Routes>
          </AppLayoutProvider>
        </MemoryRouter>
      </QueryClientProvider>
    ),
  ],
} satisfies Meta<typeof KroxyliciousSidebar>;

export default meta;
type Story = StoryObj<typeof meta>;

export const Default: Story = {
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement);

    await expect(await canvas.findByText("my-proxy")).toBeInTheDocument();
    await expect(canvas.getByText("Kroxylicious")).toBeInTheDocument();

    const overview = canvas.getByRole("link", { name: /overview/i });
    await expect(overview).toHaveAttribute(
      "href",
      `/kroxylicious/${PROXY_1.id}/overview`,
    );
  },
};

export const SecondProxy: Story = {
  parameters: { route: `/kroxylicious/${PROXY_2.id}/overview` },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement);
    await expect(await canvas.findByText("edge-proxy")).toBeInTheDocument();
  },
};

export const UnknownProxy: Story = {
  parameters: { route: "/kroxylicious/does-not-exist/overview" },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement);
    await expect(await canvas.findByText("Kroxylicious")).toBeInTheDocument();
    await expect(canvas.queryByText("my-proxy")).not.toBeInTheDocument();
  },
};
