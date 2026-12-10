package io.streamshub.console.api.service;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import io.streamshub.console.api.model.KafkaCluster;
import io.streamshub.console.api.support.KafkaContext;
import io.streamshub.console.api.support.PrometheusAPI;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit coverage for the metrics guard on clusters with a derived namespace -
 * the integration test profiles do not run Prometheus, so the guard's skip
 * path is not reachable there.
 */
class KafkaClusterServiceTest {

    KafkaClusterService service;

    @BeforeEach
    void setup() {
        service = new KafkaClusterService();
        service.kafkaContext = mock(KafkaContext.class);
        service.metricsService = mock(MetricsService.class);
        when(service.kafkaContext.prometheus()).thenReturn(mock(PrometheusAPI.class));
    }

    @Test
    void addMetricsSkipsClustersWithDerivedNamespace() throws Exception {
        KafkaCluster cluster = KafkaCluster.fromId("derived-ns-cluster");
        cluster.name("derived-ns-cluster");
        cluster.namespace("kroxy-ns");
        cluster.setNamespaceDerived(true);

        KafkaCluster result = service
                .addMetrics(cluster, List.of(KafkaCluster.Fields.METRICS), 5)
                .toCompletableFuture()
                .get();

        assertSame(cluster, result);
        assertNull(result.metrics());
        verifyNoInteractions(service.metricsService);
    }

    @Test
    void addMetricsQueriesClustersWithConfiguredNamespace() throws Exception {
        when(service.metricsService.queryRanges(anyString(), anyInt()))
                .thenReturn(CompletableFuture.completedStage(Map.of()));
        when(service.metricsService.queryValues(anyString()))
                .thenReturn(CompletableFuture.completedStage(Map.of()));

        KafkaCluster cluster = KafkaCluster.fromId("configured-ns-cluster");
        cluster.name("configured-cluster");
        cluster.namespace("configured-ns");

        KafkaCluster result = service
                .addMetrics(cluster, List.of(KafkaCluster.Fields.METRICS), 5)
                .toCompletableFuture()
                .get();

        assertSame(cluster, result);
        assertNotNull(result.metrics());

        ArgumentCaptor<String> rangesQuery = ArgumentCaptor.forClass(String.class);
        verify(service.metricsService).queryRanges(rangesQuery.capture(), eq(5));
        assertTrue(rangesQuery.getValue().contains("configured-ns"));
        assertTrue(rangesQuery.getValue().contains("configured-cluster"));
    }
}
