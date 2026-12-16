package io.streamshub.console.api.support;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.fabric8.kubernetes.api.model.GenericKubernetesResource;
import io.fabric8.kubernetes.api.model.GenericKubernetesResourceList;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.KubernetesClientException;
import io.fabric8.kubernetes.client.dsl.MixedOperation;
import io.fabric8.kubernetes.client.dsl.Resource;

import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class KafkaProtocolFilterReaderTest {

    KubernetesClient client;
    MixedOperation<GenericKubernetesResource, GenericKubernetesResourceList, Resource<GenericKubernetesResource>> operation;
    Resource<GenericKubernetesResource> namedResource;
    KafkaProtocolFilterReader reader;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setup() {
        client = mock(KubernetesClient.class);
        operation = mock(MixedOperation.class);
        namedResource = mock(Resource.class);
        reader = new KafkaProtocolFilterReader(client);

        when(client.genericKubernetesResources(KafkaProtocolFilterReader.FILTER_CONTEXT)).thenReturn(operation);
        when(operation.inNamespace("ns")).thenReturn(operation);
        when(operation.withName("f")).thenReturn(namedResource);
    }

    @Test
    void testGetReturnsFoundWithResource() {
        GenericKubernetesResource resource = new GenericKubernetesResource();
        when(namedResource.get()).thenReturn(resource);

        var result = reader.read("ns", "f");

        var found = assertInstanceOf(KafkaProtocolFilterReader.Found.class, result);
        assertSame(resource, found.resource());
        verify(client).genericKubernetesResources(KafkaProtocolFilterReader.FILTER_CONTEXT);
        verify(operation).inNamespace("ns");
        verify(operation).withName("f");
        verify(operation, never()).list();
        verify(operation, never()).watch(any());
    }

    @Test
    void testGetReturningNullYieldsNotFound() {
        when(namedResource.get()).thenReturn(null);

        var result = reader.read("ns", "f");

        assertInstanceOf(KafkaProtocolFilterReader.NotFound.class, result);
    }

    @Test
    void testForbiddenGetYieldsFailedWithCause() {
        KubernetesClientException forbidden = new KubernetesClientException("forbidden", 403, null);
        when(namedResource.get()).thenThrow(forbidden);

        var result = reader.read("ns", "f");

        var failed = assertInstanceOf(KafkaProtocolFilterReader.Failed.class, result);
        assertSame(forbidden, failed.cause());
    }

    @Test
    void testOtherFailureYieldsFailed() {
        when(namedResource.get()).thenThrow(new IllegalStateException("boom"));

        var result = reader.read("ns", "f");

        var failed = assertInstanceOf(KafkaProtocolFilterReader.Failed.class, result);
        assertInstanceOf(IllegalStateException.class, failed.cause());
    }

    @Test
    void testFilterContextMatchesKafkaProtocolFilter() {
        var context = KafkaProtocolFilterReader.FILTER_CONTEXT;

        assertThat(context.getGroup(), is("kroxylicious.io"));
        assertThat(context.getVersion(), is("v1alpha1"));
        assertThat(context.getPlural(), is("kafkaprotocolfilters"));
        assertThat(context.getKind(), is("KafkaProtocolFilter"));
        assertThat(context.isNamespaceScoped(), is(true));
    }
}
