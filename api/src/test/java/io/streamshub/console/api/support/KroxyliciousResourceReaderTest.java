package io.streamshub.console.api.support;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.fabric8.kubernetes.api.model.KubernetesResourceList;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.KubernetesClientException;
import io.fabric8.kubernetes.client.dsl.MixedOperation;
import io.fabric8.kubernetes.client.dsl.Resource;
import io.kroxylicious.kubernetes.api.v1alpha1.KafkaProxy;
import io.kroxylicious.kubernetes.api.v1alpha1.KafkaService;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class KroxyliciousResourceReaderTest {

    KubernetesClient client;
    MixedOperation<KafkaProxy, KubernetesResourceList<KafkaProxy>, Resource<KafkaProxy>> proxyOperation;
    Resource<KafkaProxy> namedProxy;
    MixedOperation<KafkaService, KubernetesResourceList<KafkaService>, Resource<KafkaService>> serviceOperation;
    Resource<KafkaService> namedService;
    KroxyliciousResourceReader reader;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setup() {
        client = mock(KubernetesClient.class);
        proxyOperation = mock(MixedOperation.class);
        namedProxy = mock(Resource.class);
        serviceOperation = mock(MixedOperation.class);
        namedService = mock(Resource.class);
        reader = new KroxyliciousResourceReader(client);

        when(client.resources(KafkaProxy.class)).thenReturn(proxyOperation);
        when(proxyOperation.inNamespace("ns")).thenReturn(proxyOperation);
        when(proxyOperation.withName("p")).thenReturn(namedProxy);

        when(client.resources(KafkaService.class)).thenReturn(serviceOperation);
        when(serviceOperation.inNamespace("ns")).thenReturn(serviceOperation);
        when(serviceOperation.withName("svc")).thenReturn(namedService);
    }

    @Test
    void testKafkaProxyGetReturnsFoundWithResource() {
        KafkaProxy proxy = new KafkaProxy();
        when(namedProxy.get()).thenReturn(proxy);

        var result = reader.kafkaProxy("ns", "p");

        var found = assertInstanceOf(KroxyliciousResourceReader.Found.class, result);
        assertSame(proxy, found.resource());
        verify(client).resources(KafkaProxy.class);
        verify(proxyOperation).inNamespace("ns");
        verify(proxyOperation).withName("p");
        verify(proxyOperation, never()).list();
        verify(proxyOperation, never()).watch(any());
    }

    @Test
    void testKafkaServiceGetReturningNullYieldsNotFound() {
        when(namedService.get()).thenReturn(null);

        var result = reader.kafkaService("ns", "svc");

        assertInstanceOf(KroxyliciousResourceReader.NotFound.class, result);
        verify(client).resources(KafkaService.class);
        verify(serviceOperation).inNamespace("ns");
        verify(serviceOperation).withName("svc");
    }

    @Test
    void testForbiddenGetYieldsFailedWithCause() {
        KubernetesClientException forbidden = new KubernetesClientException("forbidden", 403, null);
        when(namedService.get()).thenThrow(forbidden);

        var result = reader.kafkaService("ns", "svc");

        var failed = assertInstanceOf(KroxyliciousResourceReader.Failed.class, result);
        assertSame(forbidden, failed.cause());
    }

    @Test
    void testOtherFailureYieldsFailed() {
        when(namedProxy.get()).thenThrow(new IllegalStateException("boom"));

        var result = reader.kafkaProxy("ns", "p");

        var failed = assertInstanceOf(KroxyliciousResourceReader.Failed.class, result);
        assertInstanceOf(IllegalStateException.class, failed.cause());
    }
}
