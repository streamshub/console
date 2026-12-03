package io.streamshub.console.api;

import java.util.List;

import jakarta.inject.Inject;
import jakarta.inject.Named;
import jakarta.ws.rs.core.Response.Status;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import io.streamshub.console.kafka.systemtest.AutodiscoveryDisabledProfile;

import io.fabric8.kubernetes.api.model.ObjectMetaBuilder;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.informers.SharedIndexInformer;
import io.kroxylicious.kubernetes.api.v1alpha1.KafkaProxy;
import io.quarkus.test.common.http.TestHTTPEndpoint;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;

import static io.streamshub.console.test.TestHelper.whenRequesting;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.is;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Proves the opt-in gate: with no {@code autodiscovery} configuration, no informers are created
 * and a KafkaProxy that exists in the cluster is not exposed through the API.
 */
@QuarkusTest
@TestHTTPEndpoint(KafkaProxiesResource.class)
@TestProfile(AutodiscoveryDisabledProfile.class)
class KafkaProxiesResourceDisabledIT {

    static final String NS = "default";

    @Inject
    KubernetesClient client;

    @Inject
    @Named("KafkaProxyInformers")
    List<SharedIndexInformer<KafkaProxy>> proxyInformers;

    @Test
    void testNoInformersCreatedWhenDisabled() {
        assertTrue(proxyInformers.isEmpty(), "no KafkaProxy informers should be created when autodiscovery is off");
    }

    @AfterEach
    void cleanup() {
        client.resources(KafkaProxy.class).inNamespace(NS).withName("hidden-proxy").delete();
    }

    @Test
    void testExistingProxyNotExposedWhenDisabled() {
        KafkaProxy proxy = new KafkaProxy();
        proxy.setMetadata(new ObjectMetaBuilder()
                .withNamespace(NS)
                .withName("hidden-proxy")
                .build());
        client.resource(proxy).serverSideApply();

        whenRequesting(req -> req.get())
            .assertThat()
            .statusCode(is(Status.OK.getStatusCode()))
            .body("data.size()", equalTo(0));
    }
}
