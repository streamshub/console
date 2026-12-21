/**
 * Proxy Network Throughput Chart
 *
 * Displays bytes incoming and outgoing over time for the Kroxylicious proxy.
 */
import { useTranslation } from 'react-i18next';
import {
  Chart,
  ChartArea,
  ChartAxis,
  ChartLegend,
  ChartLegendTooltip,
  ChartStack,
  ChartThemeColor,
  createContainer,
} from '@patternfly/react-charts/victory';
import { Alert } from '@patternfly/react-core';
import { formatBytes } from '@/utils/format';
import { formatDateTime } from '@/utils/dateTime';
import { useChartWidth } from '@/components/kafka/overview/utils/useChartWidth';
import {
  getHeight,
  getPadding,
} from '@/components/kafka/overview/utils/chartConsts';
import {
  DurationOptions,
  TimeSeriesMetrics,
  ChartDatum,
} from '@/components/kafka/overview/utils/types';

const CursorVoronoiContainer = createContainer('voronoi', 'cursor');

interface ChartLegendTitleDatum {
  x?: number;
}

export interface ProxyNetworkThroughputChartProps {
  /** Bytes incoming series, keyed by pod. */
  incoming: Record<string, TimeSeriesMetrics>;
  /** Bytes outgoing series, keyed by pod. */
  outgoing: Record<string, TimeSeriesMetrics>;
  duration: DurationOptions;
}

export function ProxyNetworkThroughputChart({
  incoming,
  outgoing,
  duration,
}: ProxyNetworkThroughputChartProps) {
  const { t } = useTranslation();
  const [containerRef, width] = useChartWidth();

  const showDate = duration >= DurationOptions.Last24hours;
  const axisFormat = showDate ? 'HH:mm\'\n\'MMM dd' : 'HH:mm';
  const tooltipFormat = showDate ? 'MMM dd, HH:mm' : 'HH:mm';

  const itemsPerRow = width > 650 ? 6 : width > 300 ? 3 : 1;

  const series: Array<{ key: string; name: string; data: TimeSeriesMetrics }> =
    [
      ...Object.entries(incoming).map(([pod, data]) => ({
        key: `incoming-${pod}`,
        name: t('kroxyliciousProxy.incomingBytes'),
        data,
      })),
      ...Object.entries(outgoing).map(([pod, data]) => ({
        key: `outgoing-${pod}`,
        name: t('kroxyliciousProxy.outgoingBytes'),
        data,
      })),
    ];

  if (series.length === 0) {
    return (
      <Alert
        variant='warning'
        isInline
        isPlain
        title={t('ChartIncomingOutgoing.data_unavailable')}
      />
    );
  }

  const legendData = series.map((s) => ({
    name: s.name,
    childName: s.key,
  }));
  const padding = getPadding(legendData.length / itemsPerRow);

  return (
    <div
      ref={containerRef}
      data-ouia-component-id='proxy-network-throughput-chart'
    >
      <Chart
        ariaTitle={t('kroxyliciousProxy.networkThroughput')}
        containerComponent={
          <CursorVoronoiContainer
            cursorDimension='x'
            voronoiDimension='x'
            mouseFollowTooltips
            labelComponent={
              <ChartLegendTooltip
                legendData={legendData}
                flyoutWidth={250}
                title={(args?: ChartLegendTitleDatum) =>
                  formatDateTime({
                    value: args?.x ?? 0,
                    format: tooltipFormat,
                  })
                }
              />
            }
            labels={({ datum }: { datum: ChartDatum }) =>
              datum.y !== null ? formatBytes(datum.y) : 'no data'
            }
            constrainToVisibleArea
          />
        }
        legendPosition='bottom-left'
        legendComponent={
          <ChartLegend
            orientation='horizontal'
            data={legendData}
            itemsPerRow={itemsPerRow}
          />
        }
        height={getHeight(legendData.length / itemsPerRow)}
        padding={padding}
        themeColor={ChartThemeColor.multiUnordered}
        width={width}
        legendAllowWrap={true}
      >
        <ChartAxis
          scale='time'
          tickFormat={(d: number) =>
            formatDateTime({ value: d, format: axisFormat })
          }
          tickCount={5}
          style={{ tickLabels: { padding: showDate ? 0 : 10 } }}
        />
        <ChartAxis
          dependentAxis
          showGrid={true}
          tickFormat={(d: number) => formatBytes(d)}
        />
        <ChartStack>
          {series.map((s) => (
            <ChartArea
              key={s.key}
              data={Object.entries(s.data).map(([k, v]) => ({
                name: s.name,
                x: Date.parse(k),
                y: v,
              }))}
              name={s.key}
            />
          ))}
        </ChartStack>
      </Chart>
    </div>
  );
}
