package io.streamshub.console.api.service;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;

import org.jboss.logging.Logger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import io.streamshub.console.config.ConsoleConfig;

import io.fabric8.kubernetes.api.model.KubernetesResourceList;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.KubernetesClientException;
import io.fabric8.kubernetes.client.WatcherException;
import io.fabric8.kubernetes.client.dsl.MixedOperation;
import io.fabric8.kubernetes.client.dsl.Resource;
import io.fabric8.kubernetes.client.informers.ExceptionHandler;
import io.fabric8.kubernetes.client.informers.SharedIndexInformer;
import io.kroxylicious.kubernetes.api.v1alpha1.KafkaProxy;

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
        started = new CompletableFuture<>();
        stopped = new CompletableFuture<>();
        logger = mock(Logger.class);

        when(client.resources(KafkaProxy.class)).thenReturn(operation);
        when(operation.inNamespace(anyString())).thenReturn(operation);
        when(operation.inAnyNamespace()).thenReturn(operation);
        when(informer.exceptionHandler(any())).thenReturn(informer);
        when(informer.start()).thenReturn(started);
        when(informer.stopped()).thenReturn(stopped);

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
    void testInformerStoppingNormallyIsNotLoggedAsError() {
        consoleConfig.getAutodiscovery().setNamespaces(List.of("ns1"));
        when(operation.runnableInformer(0)).thenReturn(informer);
        service.informKafkaProxies();

        stopped.complete(null);

        verify(logger, never()).errorf(any(Throwable.class), anyString(), any());
    }
}
