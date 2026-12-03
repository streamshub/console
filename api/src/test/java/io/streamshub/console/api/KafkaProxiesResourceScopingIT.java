package io.streamshub.console.api;

import java.util.List;
import java.util.concurrent.TimeUnit;

import jakarta.inject.Inject;
import jakarta.inject.Named;
import jakarta.ws.rs.core.Response.Status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.streamshub.console.kafka.systemtest.AutodiscoveryScopedProfile;
import io.streamshub.console.support.Identifiers;

import io.fabric8.kubernetes.api.model.NamespaceBuilder;
import io.fabric8.kubernetes.api.model.ObjectMetaBuilder;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.informers.SharedIndexInformer;
import io.kroxylicious.kubernetes.api.v1alpha1.KafkaProxy;
import io.quarkus.test.common.http.TestHTTPEndpoint;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;

import static io.streamshub.console.test.TestHelper.whenRequesting;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.is;

/**
 * Proves per-informer namespace scoping: a proxy in the configured namespace is visible, while
 * a proxy in a namespace that is not configured for autodiscovery is not (it is never watched).
 */
@QuarkusTest
@TestHTTPEndpoint(KafkaProxiesResource.class)
@TestProfile(AutodiscoveryScopedProfile.class)
class KafkaProxiesResourceScopingIT {

    static final String LISTED = AutodiscoveryScopedProfile.LISTED_NAMESPACE;
    static final String UNLISTED = AutodiscoveryScopedProfile.UNLISTED_NAMESPACE;

    @Inject
    KubernetesClient client;

    @Inject
    @Named("KafkaProxyInformers")
    List<SharedIndexInformer<KafkaProxy>> proxyInformers;

    @BeforeEach
    void setup() {
        createNamespace(LISTED);
        createNamespace(UNLISTED);

        client.resources(KafkaProxy.class).inAnyNamespace().delete();

        client.resource(proxy(LISTED, "listed-proxy")).serverSideApply();
        client.resource(proxy(UNLISTED, "unlisted-proxy")).serverSideApply();

        // Only the proxy in the listed namespace is watched, so the store holds exactly one.
        await().atMost(15, TimeUnit.SECONDS).until(() ->
                proxyInformers.stream()
                        .flatMap(informer -> informer.getStore().list().stream())
                        .count() == 1);
    }

    @Test
    void testOnlyProxiesInConfiguredNamespaceAreVisible() {
        whenRequesting(req -> req.get())
            .assertThat()
            .statusCode(is(Status.OK.getStatusCode()))
            .body("data.size()", equalTo(1))
            .body("data.attributes.name", contains("listed-proxy"))
            .body("data.attributes.namespace", contains(LISTED));
    }

    @Test
    void testDescribeProxyInConfiguredNamespaceIsVisible() {
        String id = Identifiers.encode("", LISTED, "listed-proxy");

        whenRequesting(req -> req.get("{proxyId}", id))
            .assertThat()
            .statusCode(is(Status.OK.getStatusCode()))
            .body("data.attributes.name", equalTo("listed-proxy"))
            .body("data.attributes.namespace", equalTo(LISTED));
    }

    @Test
    void testDescribeProxyInUnlistedNamespaceReturnsNotFound() {
        // The unlisted namespace is not watched, so the proxy is never present in an informer store.
        String id = Identifiers.encode("", UNLISTED, "unlisted-proxy");

        whenRequesting(req -> req.get("{proxyId}", id))
            .assertThat()
            .statusCode(is(Status.NOT_FOUND.getStatusCode()));
    }

    private void createNamespace(String name) {
        client.resource(new NamespaceBuilder().withNewMetadata().withName(name).endMetadata().build())
                .serverSideApply();
    }

    private KafkaProxy proxy(String namespace, String name) {
        KafkaProxy proxy = new KafkaProxy();
        proxy.setMetadata(new ObjectMetaBuilder()
                .withNamespace(namespace)
                .withName(name)
                .build());
        return proxy;
    }
}
