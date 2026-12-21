import type { Meta, StoryObj } from '@storybook/react-vite';
import { expect, within } from 'storybook/test';
import { DurationOptions } from '@/components/kafka/overview/utils/types';
import { ProxyDeploymentMetricsCardView } from './ProxyDeploymentMetricsCard';
import { ProxyNetworkMetricsCardView } from './ProxyNetworkMetricsCard';

/** Five minutes of per-pod samples ending now. */
function podSeries(
  pod: string,
  scale: number,
): Record<string, Record<string, number>> {
  const now = Date.now();
  const series: Record<string, number> = {};
  for (let i = 10; i >= 0; i--) {
    const t = new Date(now - i * 30_000).toISOString();
    series[t] = scale * (1 + 0.1 * Math.sin(i));
  }
  return { [pod]: series };
}

const cpuUsage = {
  ...podSeries('0', 0.02),
  ...podSeries('1', 0.015),
};

const memoryUsage = {
  ...podSeries('0', 5.2e8),
  ...podSeries('1', 4.1e8),
};

const incoming = podSeries('0', 1.2e6);
const outgoing = podSeries('0', 8.4e5);

const meta = {
  title: 'Kafka/Proxy/MetricsCards',
  component: ProxyDeploymentMetricsCardView,
  parameters: { layout: 'padded' },
  args: {
    cpuUsage,
    memoryUsage,
    duration: DurationOptions.Last5minutes,
  },
} satisfies Meta<typeof ProxyDeploymentMetricsCardView>;

export default meta;
type Story = StoryObj<typeof meta>;

export const DeploymentMetrics: Story = {
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement);
    await expect(
      await canvas.findByText('Deployment metrics'),
    ).toBeInTheDocument();
    await expect(
      (await canvas.findAllByText('CPU usage')).length,
    ).toBeGreaterThan(0);
    await expect(
      (await canvas.findAllByText('Memory usage')).length,
    ).toBeGreaterThan(0);
    // Charts are per pod
    await expect(
      (await canvas.findAllByText('Pod 0')).length,
    ).toBeGreaterThan(0);
  },
};

export const DeploymentMetricsLoading: Story = {
  args: { isLoading: true },
};

export const DeploymentMetricsUnavailable: Story = {
  args: { metricsAvailable: false },
};

export const NetworkMetrics: Story = {
  render: (args) => (
    <ProxyNetworkMetricsCardView
      incoming={incoming}
      outgoing={outgoing}
      duration={args.duration}
    />
  ),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement);
    await expect(
      await canvas.findByText('Network metrics'),
    ).toBeInTheDocument();
    await expect(
      (await canvas.findAllByText('Network throughput')).length,
    ).toBeGreaterThan(0);
    await expect(
      await canvas.findByText('Incoming bytes'),
    ).toBeInTheDocument();
    await expect(
      await canvas.findByText('Outgoing bytes'),
    ).toBeInTheDocument();
  },
};
