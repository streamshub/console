package io.streamshub.console.api.service;

import java.util.List;

import org.jboss.logging.Logger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.streamshub.console.config.ConsoleConfig;

import io.fabric8.kubernetes.api.model.KubernetesResourceList;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.KubernetesClientException;
import io.fabric8.kubernetes.client.dsl.MixedOperation;
import io.fabric8.kubernetes.client.dsl.Resource;
import io.fabric8.kubernetes.client.informers.SharedIndexInformer;
import io.kroxylicious.kubernetes.api.v1alpha1.KafkaProxy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Covers the per-namespace informer creation failure path: a failure for one namespace is
 * logged and the remaining namespaces are still processed.
 */
class KroxyliciousResourceServiceTest {

    KubernetesClient client;
    MixedOperation<KafkaProxy, KubernetesResourceList<KafkaProxy>, Resource<KafkaProxy>> operation;
    SharedIndexInformer<KafkaProxy> informer;
    KroxyliciousResourceService service;
    ConsoleConfig consoleConfig;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setup() {
        client = mock(KubernetesClient.class);
        operation = mock(MixedOperation.class);
        informer = mock(SharedIndexInformer.class);

        when(client.resources(KafkaProxy.class)).thenReturn(operation);
        when(operation.inNamespace(anyString())).thenReturn(operation);
        when(operation.inAnyNamespace()).thenReturn(operation);

        consoleConfig = new ConsoleConfig();
        service = new KroxyliciousResourceService();
        service.logger = Logger.getLogger(KroxyliciousResourceServiceTest.class);
        service.k8s = client;
        service.consoleConfig = consoleConfig;
    }

    @Test
    void testFailedNamespaceIsSkippedAndRemainingNamespacesAreProcessed() {
        consoleConfig.getAutodiscovery().setNamespaces(List.of("good", "bad"));
        when(operation.inform())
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
        when(operation.inform()).thenReturn(informer);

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
}
