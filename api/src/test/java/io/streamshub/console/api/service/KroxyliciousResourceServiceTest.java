package io.streamshub.console.api.service;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;

import org.apache.kafka.clients.CommonClientConfigs;
import org.apache.kafka.clients.admin.Admin;
import org.jboss.logging.Logger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import io.streamshub.console.api.support.Holder;
import io.streamshub.console.api.support.KafkaContext;
import io.streamshub.console.api.support.VirtualKafkaClusterMatcher;
import io.streamshub.console.config.ConsoleConfig;
import io.streamshub.console.config.KafkaClusterConfig;

import io.fabric8.kubernetes.api.model.KubernetesResourceList;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.KubernetesClientException;
import io.fabric8.kubernetes.client.WatcherException;
import io.fabric8.kubernetes.client.dsl.MixedOperation;
import io.fabric8.kubernetes.client.dsl.Resource;
import io.fabric8.kubernetes.client.informers.ExceptionHandler;
import io.fabric8.kubernetes.client.informers.SharedIndexInformer;
import io.fabric8.kubernetes.client.informers.cache.Indexer;
import io.kroxylicious.kubernetes.api.v1alpha1.KafkaProxy;
import io.kroxylicious.kubernetes.api.v1alpha1.VirtualKafkaCluster;
import io.kroxylicious.kubernetes.api.v1alpha1.VirtualKafkaClusterBuilder;

import com.fasterxml.jackson.databind.exc.InvalidFormatException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Covers KafkaProxy informer creation: per-namespace failures, non-blocking start, and the
 * retry and logging rules applied when an informer fails or stops.
 */
class KroxyliciousResourceServiceTest {

    KubernetesClient client;
    MixedOperation<KafkaProxy, KubernetesResourceList<KafkaProxy>, Resource<KafkaProxy>> operation;
    SharedIndexInformer<KafkaProxy> informer;
    MixedOperation<VirtualKafkaCluster, KubernetesResourceList<VirtualKafkaCluster>, Resource<VirtualKafkaCluster>> vkcOperation;
    SharedIndexInformer<VirtualKafkaCluster> vkcInformer;
    CompletableFuture<Void> started;
    CompletableFuture<Void> stopped;
    Logger logger;
    KroxyliciousResourceService service;
    ConsoleConfig consoleConfig;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setup() {
        client = mock(KubernetesClient.class);
        operation = mock(MixedOperation.class);
        informer = mock(SharedIndexInformer.class);
        vkcOperation = mock(MixedOperation.class);
        vkcInformer = mock(SharedIndexInformer.class);
        started = new CompletableFuture<>();
        stopped = new CompletableFuture<>();
        logger = mock(Logger.class);

        when(client.resources(KafkaProxy.class)).thenReturn(operation);
        when(operation.inNamespace(anyString())).thenReturn(operation);
        when(operation.inAnyNamespace()).thenReturn(operation);
        when(informer.exceptionHandler(any())).thenReturn(informer);
        when(informer.start()).thenReturn(started);
        when(informer.stopped()).thenReturn(stopped);

        when(client.supports(VirtualKafkaCluster.class)).thenReturn(true);
        when(client.resources(VirtualKafkaCluster.class)).thenReturn(vkcOperation);
        when(vkcOperation.inAnyNamespace()).thenReturn(vkcOperation);
        when(vkcOperation.runnableInformer(0)).thenReturn(vkcInformer);
        when(vkcInformer.exceptionHandler(any())).thenReturn(vkcInformer);
        when(vkcInformer.addIndexers(any())).thenReturn(vkcInformer);
        when(vkcInformer.start()).thenReturn(new CompletableFuture<>());
        when(vkcInformer.stopped()).thenReturn(new CompletableFuture<>());

        consoleConfig = new ConsoleConfig();
        service = new KroxyliciousResourceService();
        service.logger = logger;
        service.k8s = client;
        service.consoleConfig = consoleConfig;
    }

    @Test
    void testFailedNamespaceIsSkippedAndRemainingNamespacesAreProcessed() {
        consoleConfig.getAutodiscovery().setNamespaces(List.of("good", "bad"));
        when(operation.runnableInformer(0))
                .thenReturn(informer)
                .thenThrow(new KubernetesClientException("forbidden"));

        List<SharedIndexInformer<KafkaProxy>> informers = service.informKafkaProxies();

        assertEquals(List.of(informer), informers);
        verify(operation).inNamespace("good");
        verify(operation).inNamespace("bad");
    }

    @Test
    void testWildcardCreatesAnAnyNamespaceInformer() {
        consoleConfig.getAutodiscovery().setNamespaces(List.of("*"));
        when(operation.runnableInformer(0)).thenReturn(informer);

        List<SharedIndexInformer<KafkaProxy>> informers = service.informKafkaProxies();

        assertEquals(1, informers.size());
        verify(operation).inAnyNamespace();
        verify(operation, never()).inNamespace(anyString());
    }

    @Test
    void testAutodiscoveryDisabledCreatesNoInformers() {
        consoleConfig.getAutodiscovery().setNamespaces(List.of());

        List<SharedIndexInformer<KafkaProxy>> informers = service.informKafkaProxies();

        assertTrue(informers.isEmpty());
        verify(client, never()).resources(KafkaProxy.class);
    }

    @Test
    void testInformerIsStartedWithoutBlockingAndRetriesStartupFailures() {
        consoleConfig.getAutodiscovery().setNamespaces(List.of("ns1"));
        when(operation.runnableInformer(0)).thenReturn(informer);

        List<SharedIndexInformer<KafkaProxy>> informers = service.informKafkaProxies();

        // The informer is returned although the initial list has not completed
        assertEquals(List.of(informer), informers);
        verify(operation, never()).inform();
        verify(informer).start();

        ArgumentCaptor<ExceptionHandler> handler = ArgumentCaptor.forClass(ExceptionHandler.class);
        verify(informer).exceptionHandler(handler.capture());

        // Startup failures such as a missing CRD (404) or missing RBAC (403) are retried
        assertTrue(handler.getValue().retryAfterException(false, new KubernetesClientException("not found")));
        // Post-start failures other than deserialization errors are retried too
        assertTrue(handler.getValue().retryAfterException(true, new KubernetesClientException("forbidden")));
        // fabric8's default handler does not retry WatcherException; ours must, so a watch/RBAC failure recovers
        assertTrue(handler.getValue().retryAfterException(true, new WatcherException("watch failed")));
    }

    @Test
    void testDeserializationErrorsAreNotRetried() {
        var cause = InvalidFormatException.from(null, "unknown enum value", "Unknown", Object.class);

        assertFalse(service.retryAfterException("ns1", false, new AtomicBoolean(), new RuntimeException(cause)));
        // fabric8 surfaces watch parse failures as a WatcherException; the cause must still be treated as terminal
        assertFalse(service.retryAfterException("ns1", false, new AtomicBoolean(),
                new WatcherException("watch failed", cause)));
    }

    @Test
    void testRepeatedFailuresWarnOnlyOnce() {
        AtomicBoolean failureLogged = new AtomicBoolean();

        service.retryAfterException("ns1", false, failureLogged, new KubernetesClientException("forbidden"));
        service.retryAfterException("ns1", false, failureLogged, new KubernetesClientException("forbidden"));
        service.retryAfterException("ns1", false, failureLogged, new KubernetesClientException("forbidden"));

        verify(logger, times(1)).warnf(anyString(), eq("ns1"), eq("forbidden"));
        verify(logger, times(2)).debugf(anyString(), eq("ns1"), eq("forbidden"));
    }

    @Test
    void testPostStartFailuresAreLoggedAtDebugNotWarn() {
        AtomicBoolean failureLogged = new AtomicBoolean();

        service.retryAfterException("ns1", true, failureLogged, new KubernetesClientException("forbidden"));
        service.retryAfterException("ns1", true, failureLogged, new KubernetesClientException("forbidden"));

        verify(logger, never()).warnf(anyString(), any(), any());
        verify(logger, times(2)).debugf(anyString(), eq("ns1"), eq("forbidden"));
    }

    @Test
    void testSuccessfulStartAfterFailureIsLogged() {
        consoleConfig.getAutodiscovery().setNamespaces(List.of("ns1"));
        when(operation.runnableInformer(0)).thenReturn(informer);
        service.informKafkaProxies();

        ArgumentCaptor<ExceptionHandler> handler = ArgumentCaptor.forClass(ExceptionHandler.class);
        verify(informer).exceptionHandler(handler.capture());
        handler.getValue().retryAfterException(false, new KubernetesClientException("not found"));

        started.complete(null);

        verify(logger).infof(anyString(), eq("ns1"));
    }

    @Test
    void testInformerStoppingWithErrorIsLogged() {
        consoleConfig.getAutodiscovery().setNamespaces(List.of("ns1"));
        when(operation.runnableInformer(0)).thenReturn(informer);
        service.informKafkaProxies();

        RuntimeException failure = new RuntimeException("watch failed");
        stopped.completeExceptionally(failure);

        verify(logger).errorf(eq(failure), anyString(), eq("ns1"));
    }

    @Test
    void testVkcInformerIsSkippedWhenKroxyliciousApiIsNotServed() {
        when(client.supports(VirtualKafkaCluster.class)).thenReturn(false);

        assertTrue(service.informVirtualKafkaClusters().isEmpty());

        verify(client, never()).resources(VirtualKafkaCluster.class);
        verify(logger).infof(anyString());
    }

    @Test
    void testVkcInformerIsStartedWithBootstrapServerIndex() {
        var result = service.informVirtualKafkaClusters();

        assertTrue(result.isPresent());
        verify(vkcOperation).inAnyNamespace();
        // Started without blocking on the initial list
        verify(vkcInformer).start();

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Function<VirtualKafkaCluster, List<String>>>> indexersCaptor =
                ArgumentCaptor.forClass((Class<Map<String, Function<VirtualKafkaCluster, List<String>>>>) (Class<?>) Map.class);

        verify(vkcInformer).addIndexers(indexersCaptor.capture());

        var indexers = indexersCaptor.getValue();
        assertTrue(indexers.containsKey(VirtualKafkaClusterMatcher.BOOTSTRAP_SERVER_INDEX));

        var vkc = new VirtualKafkaClusterBuilder()
                .withNewMetadata().withName("test-vkc").withNamespace("default").endMetadata()
                .withNewStatus()
                    .addNewIngress().withName("ingress").withBootstrapServer("Test.NS.SVC.cluster.local:9092").endIngress()
                .endStatus()
                .build();

        assertEquals(List.of("test.ns.svc:9092"),
                indexers.get(VirtualKafkaClusterMatcher.BOOTSTRAP_SERVER_INDEX).apply(vkc));
    }

    @Test
    void testVkcInformerRetriesFailuresButNotDeserializationErrors() {
        service.informVirtualKafkaClusters();

        ArgumentCaptor<ExceptionHandler> handler = ArgumentCaptor.forClass(ExceptionHandler.class);
        verify(vkcInformer).exceptionHandler(handler.capture());

        assertTrue(handler.getValue().retryAfterException(false, new KubernetesClientException("not found")));
        assertFalse(handler.getValue().retryAfterException(true,
                new RuntimeException(InvalidFormatException.from(null, "unknown enum value", "Unknown", Object.class))));
    }

    @Test
    void testAmbiguousMatchWarnsOnceUntilTheCandidateSetChanges() {
        var vkcA = new VirtualKafkaClusterBuilder()
                .withNewMetadata().withName("vkc-a").withNamespace("default").endMetadata()
                .build();
        var vkcB = new VirtualKafkaClusterBuilder()
                .withNewMetadata().withName("vkc-b").withNamespace("default").endMetadata()
                .build();

        @SuppressWarnings("unchecked")
        Indexer<VirtualKafkaCluster> indexer = mock(Indexer.class);
        when(indexer.byIndex(eq(VirtualKafkaClusterMatcher.BOOTSTRAP_SERVER_INDEX), anyString()))
                .thenReturn(List.of(vkcA, vkcB));

        @SuppressWarnings("unchecked")
        SharedIndexInformer<VirtualKafkaCluster> informer = mock(SharedIndexInformer.class);
        when(informer.getIndexer()).thenReturn(indexer);

        service.virtualKafkaClusterInformer = Holder.of(informer);

        var config = new KafkaClusterConfig();
        config.setName("ambiguous-cluster");
        config.setNamespace("default");

        // A non-null Admin skips the form authentication setup, which needs a booted Quarkus
        var context = new KafkaContext(config, null,
                Map.of(Admin.class, Map.of(CommonClientConfigs.BOOTSTRAP_SERVERS_CONFIG, "shared.ns.svc:9092")),
                mock(Admin.class));

        // Repeated resolutions with the same ambiguous set warn only once
        for (int i = 0; i < 3; i++) {
            var resolved = service.resolveVirtualKafkaCluster(context);

            assertTrue(resolved.isPresent());
            assertEquals("vkc-a", resolved.get().getMetadata().getName());
        }

        verify(logger, times(1)).warnf(anyString(), eq("default/ambiguous-cluster"),
                eq("default/vkc-a, default/vkc-b"), eq("default/vkc-a"));

        // A changed candidate set warns again...
        var vkcC = new VirtualKafkaClusterBuilder()
                .withNewMetadata().withName("vkc-c").withNamespace("default").endMetadata()
                .build();
        when(indexer.byIndex(eq(VirtualKafkaClusterMatcher.BOOTSTRAP_SERVER_INDEX), anyString()))
                .thenReturn(List.of(vkcA, vkcB, vkcC));

        service.resolveVirtualKafkaCluster(context);

        verify(logger, times(1)).warnf(anyString(), eq("default/ambiguous-cluster"),
                eq("default/vkc-a, default/vkc-b, default/vkc-c"), eq("default/vkc-a"));

        // ...and the new set is stable across further calls
        service.resolveVirtualKafkaCluster(context);

        verify(logger, times(2)).warnf(anyString(), any(), any(), any());

        // A resolved ambiguity clears the state, so the same set warns again when it reappears
        when(indexer.byIndex(eq(VirtualKafkaClusterMatcher.BOOTSTRAP_SERVER_INDEX), anyString()))
                .thenReturn(List.of(vkcA));

        assertTrue(service.resolveVirtualKafkaCluster(context).isPresent());

        when(indexer.byIndex(eq(VirtualKafkaClusterMatcher.BOOTSTRAP_SERVER_INDEX), anyString()))
                .thenReturn(List.of(vkcA, vkcB));

        service.resolveVirtualKafkaCluster(context);

        verify(logger, times(3)).warnf(anyString(), any(), any(), any());
        verify(logger, times(2)).warnf(anyString(), eq("default/ambiguous-cluster"),
                eq("default/vkc-a, default/vkc-b"), eq("default/vkc-a"));
    }

    @Test
    void testAmbiguousPickIsOrderedByNamespaceThenName() {
        var vkcA = new VirtualKafkaClusterBuilder()
                .withNewMetadata().withName("vkc-a").withNamespace("default").endMetadata()
                .build();
        var vkcB = new VirtualKafkaClusterBuilder()
                .withNewMetadata().withName("vkc-b").withNamespace("default").endMetadata()
                .build();

        @SuppressWarnings("unchecked")
        Indexer<VirtualKafkaCluster> indexer = mock(Indexer.class);
        // The index returns the candidates in reverse name order
        when(indexer.byIndex(eq(VirtualKafkaClusterMatcher.BOOTSTRAP_SERVER_INDEX), anyString()))
                .thenReturn(List.of(vkcB, vkcA));

        @SuppressWarnings("unchecked")
        SharedIndexInformer<VirtualKafkaCluster> informer = mock(SharedIndexInformer.class);
        when(informer.getIndexer()).thenReturn(indexer);

        service.virtualKafkaClusterInformer = Holder.of(informer);

        var config = new KafkaClusterConfig();
        config.setName("ambiguous-cluster");
        config.setNamespace("default");

        var context = new KafkaContext(config, null,
                Map.of(Admin.class, Map.of(CommonClientConfigs.BOOTSTRAP_SERVERS_CONFIG, "shared.ns.svc:9092")),
                mock(Admin.class));

        // Same namespace: the pick is the lower name, not the first returned
        var resolved = service.resolveVirtualKafkaCluster(context);
        assertTrue(resolved.isPresent());
        assertEquals("vkc-a", resolved.get().getMetadata().getName());

        // Namespace sorts before name: a-ns/zeta wins over b-ns/alpha
        var zetaInANs = new VirtualKafkaClusterBuilder()
                .withNewMetadata().withName("zeta").withNamespace("a-ns").endMetadata()
                .build();
        var alphaInBNs = new VirtualKafkaClusterBuilder()
                .withNewMetadata().withName("alpha").withNamespace("b-ns").endMetadata()
                .build();

        when(indexer.byIndex(eq(VirtualKafkaClusterMatcher.BOOTSTRAP_SERVER_INDEX), anyString()))
                .thenReturn(List.of(alphaInBNs, zetaInANs));

        resolved = service.resolveVirtualKafkaCluster(context);
        assertTrue(resolved.isPresent());
        assertEquals("a-ns", resolved.get().getMetadata().getNamespace());
        assertEquals("zeta", resolved.get().getMetadata().getName());
    }

    @Test
    void testInformerStoppingNormallyIsNotLoggedAsError() {
        consoleConfig.getAutodiscovery().setNamespaces(List.of("ns1"));
        when(operation.runnableInformer(0)).thenReturn(informer);
        service.informKafkaProxies();

        stopped.complete(null);

        verify(logger, never()).errorf(any(Throwable.class), anyString(), any());
    }

    @Test
    void testVirtualKafkaClusterProblemUnavailableWithoutInformer() {
        service.virtualKafkaClusterInformer = Holder.empty();

        assertEquals(KroxyliciousResourceService.VirtualKafkaClusterProblem.UNAVAILABLE,
                service.virtualKafkaClusterProblem());
    }

    @Test
    void testVirtualKafkaClusterProblemNotReadableWhenInformerNeverSynced() {
        service.virtualKafkaClusterInformer = Holder.of(vkcInformer);
        when(vkcInformer.hasSynced()).thenReturn(false);
        when(vkcInformer.isRunning()).thenReturn(true);

        assertEquals(KroxyliciousResourceService.VirtualKafkaClusterProblem.NOT_READABLE,
                service.virtualKafkaClusterProblem());
    }

    @Test
    void testVirtualKafkaClusterProblemNotReadableWhenInformerStopped() {
        service.virtualKafkaClusterInformer = Holder.of(vkcInformer);
        when(vkcInformer.hasSynced()).thenReturn(true);
        when(vkcInformer.isRunning()).thenReturn(false);

        assertEquals(KroxyliciousResourceService.VirtualKafkaClusterProblem.NOT_READABLE,
                service.virtualKafkaClusterProblem());
    }

    @Test
    void testVirtualKafkaClusterProblemNotFoundWhenSyncedAndRunning() {
        service.virtualKafkaClusterInformer = Holder.of(vkcInformer);
        when(vkcInformer.hasSynced()).thenReturn(true);
        when(vkcInformer.isRunning()).thenReturn(true);

        assertEquals(KroxyliciousResourceService.VirtualKafkaClusterProblem.NOT_FOUND,
                service.virtualKafkaClusterProblem());
    }
}
