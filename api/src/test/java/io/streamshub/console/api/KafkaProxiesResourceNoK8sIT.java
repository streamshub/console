package io.streamshub.console.api;

import java.util.List;

import jakarta.inject.Inject;
import jakarta.inject.Named;
import jakarta.ws.rs.core.Response.Status;

import org.junit.jupiter.api.Test;

import io.streamshub.console.kafka.systemtest.AutodiscoveryNoK8sProfile;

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
 * Autodiscovery is configured but the console Kubernetes client is disabled, so no informers
 * are created and the proxy list is empty.
 */
@QuarkusTest
@TestHTTPEndpoint(KafkaProxiesResource.class)
@TestProfile(AutodiscoveryNoK8sProfile.class)
class KafkaProxiesResourceNoK8sIT {

    @Inject
    @Named("KafkaProxyInformers")
    List<SharedIndexInformer<KafkaProxy>> proxyInformers;

    @Test
    void testNoInformersCreatedWhenKubernetesClientDisabled() {
        assertTrue(proxyInformers.isEmpty(),
                "no KafkaProxy informers should be created when the Kubernetes client is disabled");

        whenRequesting(req -> req.get())
            .assertThat()
            .statusCode(is(Status.OK.getStatusCode()))
            .body("data.size()", equalTo(0));
    }
}
