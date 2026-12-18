import type { Meta, StoryObj } from '@storybook/react';
import { IngressMetricsCard } from './IngressMetricsCard';

const meta = {
  component: IngressMetricsCard,
  parameters: {
    layout: 'padded',
  },
} satisfies Meta<typeof IngressMetricsCard>;

export default meta;

type Story = StoryObj<typeof meta>;

export const Default: Story = {};
