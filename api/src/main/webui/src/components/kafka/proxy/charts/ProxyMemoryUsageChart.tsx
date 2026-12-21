/**
 * Proxy Memory Usage Chart
 *
 * Displays memory usage over time for the Kroxylicious proxy's pods.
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

export interface ProxyMemoryUsageChartProps {
  /** Memory usage series keyed by pod (e.g. `{ '0': { '2026-…': 5.2e8 } }`). */
  usages: Record<string, TimeSeriesMetrics>;
  duration: DurationOptions;
}

export function ProxyMemoryUsageChart({
  usages,
  duration,
}: ProxyMemoryUsageChartProps) {
  const { t } = useTranslation();
  const [containerRef, width] = useChartWidth();

  const showDate = duration >= DurationOptions.Last24hours;
  const axisFormat = showDate ? 'HH:mm\'\n\'MMM dd' : 'HH:mm';
  const tooltipFormat = showDate ? 'MMM dd, HH:mm' : 'HH:mm';

  const itemsPerRow = width > 650 ? 6 : width > 300 ? 3 : 1;

  const hasMetrics = Object.keys(usages).length > 0;
  if (!hasMetrics) {
    return (
      <Alert
        variant='warning'
        isInline
        isPlain
        title={t('ChartMemoryUsage.data_unavailable')}
      />
    );
  }

  const legendData = Object.keys(usages).map((pod) => ({
    name: `Pod ${pod}`,
    childName: `pod ${pod}`,
  }));
  const padding = getPadding(legendData.length / itemsPerRow);

  return (
    <div ref={containerRef} data-ouia-component-id='proxy-memory-usage-chart'>
      <Chart
        ariaTitle={t('ClusterChartsCard.memory_usage')}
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
          {Object.entries(usages).map(([pod, series]) => (
            <ChartArea
              key={`proxy-memory-usage-${pod}`}
              data={Object.entries(series).map(([k, v]) => ({
                name: `Pod ${pod}`,
                x: Date.parse(k),
                y: v,
              }))}
              name={`pod ${pod}`}
            />
          ))}
        </ChartStack>
      </Chart>
    </div>
  );
}
