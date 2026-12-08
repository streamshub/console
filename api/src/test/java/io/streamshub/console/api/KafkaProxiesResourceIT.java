package io.streamshub.console.api;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.TimeUnit;

import jakarta.inject.Inject;
import jakarta.inject.Named;
import jakarta.ws.rs.core.Response.Status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.streamshub.console.api.model.kafkaproxy.Proxy;
import io.streamshub.console.kafka.systemtest.AutodiscoveryAllNamespacesProfile;

import io.fabric8.kubernetes.api.model.ObjectMetaBuilder;
import io.fabric8.kubernetes.api.model.Quantity;
import io.fabric8.kubernetes.api.model.ResourceRequirementsBuilder;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.informers.SharedIndexInformer;
import io.kroxylicious.kubernetes.api.common.Condition;
import io.kroxylicious.kubernetes.api.v1alpha1.KafkaProxy;
import io.kroxylicious.kubernetes.api.v1alpha1.KafkaProxySpec;
import io.kroxylicious.kubernetes.api.v1alpha1.KafkaProxyStatus;
import io.kroxylicious.kubernetes.api.v1alpha1.kafkaproxyspec.Infrastructure;
import io.kroxylicious.kubernetes.api.v1alpha1.kafkaproxyspec.infrastructure.ProxyContainer;
import io.kroxylicious.kubernetes.api.v1alpha1.kafkaproxystatus.Clusters;
import io.quarkus.test.common.http.TestHTTPEndpoint;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;

import static io.streamshub.console.test.TestHelper.whenRequesting;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;

@QuarkusTest
@TestHTTPEndpoint(KafkaProxiesResource.class)
@TestProfile(AutodiscoveryAllNamespacesProfile.class)
class KafkaProxiesResourceIT {

    static final String NS = "default";

    @Inject
    KubernetesClient client;

    @Inject
    @Named("KafkaProxyInformers")
    List<SharedIndexInformer<KafkaProxy>> proxyInformers;

    @BeforeEach
    void setup() {
        client.resources(KafkaProxy.class).inAnyNamespace().delete();
        awaitProxyCount(0);

        applyProxy(buildProxy(NS, "proxy-a", 3, "proxy-sa",
                "500m", "512Mi", "250m", "256Mi",
                true, List.of("vcluster-ready", "vcluster-notready")));
        applyProxy(buildProxy(NS, "proxy-b", 1, null,
                null, null, null, null,
                false, List.of()));

        awaitProxyCount(2);
    }

    @Test
    void testListProxies() {
        whenRequesting(req -> req.get())
            .assertThat()
            .statusCode(is(Status.OK.getStatusCode()))
            .body("data.size()", equalTo(2))
            .body("data.attributes.name", containsInAnyOrder("proxy-a", "proxy-b"))
            .body("data.find { it.attributes.name == 'proxy-a' }.attributes.namespace", is(NS))
            .body("data.find { it.attributes.name == 'proxy-a' }.attributes.replicas", is(3))
            .body("data.find { it.attributes.name == 'proxy-a' }.attributes.serviceAccountName", is("proxy-sa"))
            // manifest is excluded from the list default fields
            .body("data.find { it.attributes.name == 'proxy-a' }.attributes.manifest", is(nullValue()));
    }

    @Test
    void testListProxyConditionsAndVirtualClusters() {
        whenRequesting(req -> req.get())
            .assertThat()
            .statusCode(is(Status.OK.getStatusCode()))
            .body("data.find { it.attributes.name == 'proxy-a' }.attributes.conditions[0].type", is("Ready"))
            .body("data.find { it.attributes.name == 'proxy-a' }.attributes.conditions[0].status", is("True"))
            .body("data.find { it.attributes.name == 'proxy-a' }.attributes.virtualClusters.name",
                    containsInAnyOrder("vcluster-ready", "vcluster-notready"))
            .body("data.find { it.attributes.name == 'proxy-a' }.attributes.virtualClusters.find { it.name == 'vcluster-ready' }.ready",
                    is(true))
            .body("data.find { it.attributes.name == 'proxy-a' }.attributes.virtualClusters.find { it.name == 'vcluster-notready' }.ready",
                    is(false));
    }

    @Test
    void testListProxyResources() {
        whenRequesting(req -> req.get())
            .assertThat()
            .statusCode(is(Status.OK.getStatusCode()))
            .body("data.find { it.attributes.name == 'proxy-a' }.attributes.resources.limits.cpu", is("500m"))
            .body("data.find { it.attributes.name == 'proxy-a' }.attributes.resources.limits.memory", is("512Mi"))
            .body("data.find { it.attributes.name == 'proxy-a' }.attributes.resources.requests.cpu", is("250m"))
            .body("data.find { it.attributes.name == 'proxy-a' }.attributes.resources.requests.memory", is("256Mi"))
            // proxy-b has no infrastructure -> no resources / serviceAccountName
            .body("data.find { it.attributes.name == 'proxy-b' }.attributes.resources", is(nullValue()))
            .body("data.find { it.attributes.name == 'proxy-b' }.attributes.serviceAccountName", is(nullValue()));
    }

    @Test
    void testDescribeProxyIncludesManifestWithNoiseStripped() {
        String id = fetchProxyId("proxy-a");

        whenRequesting(req -> req.get("{proxyId}", id))
            .assertThat()
            .statusCode(is(Status.OK.getStatusCode()))
            .body("data.attributes.name", is("proxy-a"))
            // manifest present on describe (DESCRIBE_DEFAULT)
            .body("data.attributes.manifest.kind", is("KafkaProxy"))
            .body("data.attributes.manifest.metadata.name", is("proxy-a"))
            .body("data.attributes.manifest.spec.replicas", is(3))
            // server-managed noise stripped
            .body("data.attributes.manifest.metadata.resourceVersion", is(nullValue()))
            .body("data.attributes.manifest.metadata.uid", is(nullValue()))
            .body("data.attributes.manifest.metadata.managedFields", is(nullValue()))
            .body("data.attributes.manifest.metadata.creationTimestamp", is(nullValue()))
            // status subresource stripped
            .body("data.attributes.manifest.status", is(nullValue()));
    }

    @Test
    void testDescribeUnknownProxyReturnsNotFound() {
        // Valid id format (namespace/name encoded) but no such resource
        String id = io.streamshub.console.support.Identifiers.encode("", NS, "does-not-exist");

        whenRequesting(req -> req.get("{proxyId}", id))
            .assertThat()
            .statusCode(is(Status.NOT_FOUND.getStatusCode()));
    }

    @Test
    void testDescribeIdWithWrongPartCountReturnsNotFound() {
        // Invalid base64url input (for example "a" or "!!!") is pre-existing 500 behaviour
        // across all console resources; this covers the wrong-part-count path only.
        whenRequesting(req -> req.get("{proxyId}", "not-a-valid-id"))
            .assertThat()
            .statusCode(is(Status.NOT_FOUND.getStatusCode()));
    }

    @Test
    void testFilterByName() {
        whenRequesting(req -> req.queryParam("filter[name]", "eq,proxy-a").get())
            .assertThat()
            .statusCode(is(Status.OK.getStatusCode()))
            .body("data.size()", equalTo(1))
            .body("data.attributes.name", contains("proxy-a"));
    }

    @Test
    void testFilterByNamespace() {
        whenRequesting(req -> req.queryParam("filter[namespace]", "eq," + NS).get())
            .assertThat()
            .statusCode(is(Status.OK.getStatusCode()))
            .body("data.size()", equalTo(2))
            .body("data.attributes.namespace", contains(NS, NS));
    }

    @Test
    void testLiveAddAndDeleteReflected() {
        // Add a new proxy and confirm it appears without restart
        applyProxy(buildProxy(NS, "proxy-c", 2, null, null, null, null, null, false, List.of()));
        awaitProxyCount(3);

        whenRequesting(req -> req.get())
            .assertThat()
            .statusCode(is(Status.OK.getStatusCode()))
            .body("data.attributes.name", containsInAnyOrder("proxy-a", "proxy-b", "proxy-c"));

        // Delete it and confirm it disappears
        client.resources(KafkaProxy.class).inNamespace(NS).withName("proxy-c").delete();
        awaitProxyCount(2);

        whenRequesting(req -> req.get())
            .assertThat()
            .statusCode(is(Status.OK.getStatusCode()))
            .body("data.attributes.name", containsInAnyOrder("proxy-a", "proxy-b"));
    }

    @Test
    void testListProxiesSortedAndPaged() {
        applyProxy(buildProxy(NS, "proxy-c", 1, null, null, null, null, null, false, List.of()));
        awaitProxyCount(3);

        String firstPageCursor = whenRequesting(req -> req
                .queryParam("sort", "name")
                .queryParam("page[size]", 1)
                .get())
            .assertThat()
            .statusCode(is(Status.OK.getStatusCode()))
            .body("data.size()", equalTo(1))
            .body("data[0].attributes.name", is("proxy-a"))
            .body("meta.page.total", is(3))
            .extract()
            .jsonPath()
            .getString("data[0].meta.page.cursor");

        whenRequesting(req -> req
                .queryParam("sort", "name")
                .queryParam("page[size]", 1)
                .queryParam("page[after]", firstPageCursor)
                .get())
            .assertThat()
            .statusCode(is(Status.OK.getStatusCode()))
            .body("data.size()", equalTo(1))
            .body("data[0].attributes.name", is("proxy-b"))
            .body("meta.page.total", is(3));

        client.resources(KafkaProxy.class).inNamespace(NS).withName("proxy-c").delete();
        awaitProxyCount(2);
    }

    @Test
    void testListFieldsCanIncludeManifest() {
        whenRequesting(req -> req.queryParam(Proxy.FIELDS_PARAM, "name,manifest").get())
            .assertThat()
            .statusCode(is(Status.OK.getStatusCode()))
            .body("data.size()", equalTo(2))
            .body("data.find { it.attributes.name == 'proxy-a' }.attributes.manifest.kind", is("KafkaProxy"))
            // Fields that were not requested are not returned.
            .body("data.find { it.attributes.name == 'proxy-a' }.attributes.namespace", is(nullValue()));
    }

    @Test
    void testDescribeFieldsCanExcludeManifest() {
        String id = fetchProxyId("proxy-a");

        whenRequesting(req -> req
                .queryParam(Proxy.FIELDS_PARAM, "name")
                .get("{proxyId}", id))
            .assertThat()
            .statusCode(is(Status.OK.getStatusCode()))
            .body("data.attributes.name", is("proxy-a"))
            .body("data.attributes.manifest", is(nullValue()));
    }

    @Test
    void testInvalidFieldReturnsBadRequest() {
        whenRequesting(req -> req.queryParam(Proxy.FIELDS_PARAM, "notAField").get())
            .assertThat()
            .statusCode(is(Status.BAD_REQUEST.getStatusCode()));
    }

    // ---- helpers ----

    private String fetchProxyId(String name) {
        return whenRequesting(req -> req.get())
            .extract()
            .jsonPath()
            .getString("data.find { it.attributes.name == '" + name + "' }.id");
    }

    private void awaitProxyCount(long expected) {
        await().atMost(15, TimeUnit.SECONDS).until(() ->
                proxyInformers.stream()
                        .flatMap(informer -> informer.getStore().list().stream())
                        .count() == expected);
    }

    private void applyProxy(KafkaProxy proxy) {
        client.resource(proxy).serverSideApply();
        client.resource(proxy).patchStatus();
    }

    private KafkaProxy buildProxy(String namespace, String name, Integer replicas, String serviceAccountName,
            String limitCpu, String limitMemory, String requestCpu, String requestMemory,
            Boolean ready, List<String> virtualClusterNames) {

        KafkaProxy proxy = new KafkaProxy();
        proxy.setMetadata(new ObjectMetaBuilder()
                .withNamespace(namespace)
                .withName(name)
                .addToLabels("app", "kroxylicious")
                .build());

        KafkaProxySpec spec = new KafkaProxySpec();
        spec.setReplicas(replicas);

        if (serviceAccountName != null || limitCpu != null || requestCpu != null) {
            Infrastructure infrastructure = new Infrastructure();
            infrastructure.setServiceAccountName(serviceAccountName);

            if (limitCpu != null || limitMemory != null || requestCpu != null || requestMemory != null) {
                ProxyContainer container = new ProxyContainer();
                var requirements = new ResourceRequirementsBuilder();
                if (limitCpu != null) {
                    requirements.addToLimits("cpu", new Quantity(limitCpu));
                }
                if (limitMemory != null) {
                    requirements.addToLimits("memory", new Quantity(limitMemory));
                }
                if (requestCpu != null) {
                    requirements.addToRequests("cpu", new Quantity(requestCpu));
                }
                if (requestMemory != null) {
                    requirements.addToRequests("memory", new Quantity(requestMemory));
                }
                container.setResources(requirements.build());
                infrastructure.setProxyContainer(container);
            }

            spec.setInfrastructure(infrastructure);
        }

        proxy.setSpec(spec);

        KafkaProxyStatus status = new KafkaProxyStatus();
        status.setReplicas(replicas);
        status.setConditions(List.of(readyCondition(ready)));
        status.setClusters(virtualClusterNames.stream()
                .map(vcName -> cluster(vcName, vcName.endsWith("ready") && !vcName.endsWith("notready")))
                .toList());
        proxy.setStatus(status);

        return proxy;
    }

    private Condition readyCondition(Boolean ready) {
        Condition condition = new Condition();
        condition.setType(Condition.Type.Ready);
        condition.setStatus(Boolean.TRUE.equals(ready) ? Condition.Status.TRUE : Condition.Status.FALSE);
        condition.setLastTransitionTime(Instant.parse("2026-12-02T00:00:00Z"));
        condition.setObservedGeneration(1L);
        return condition;
    }

    private Clusters cluster(String name, boolean ready) {
        Clusters cluster = new Clusters();
        cluster.setName(name);
        cluster.setConditions(List.of(readyCondition(ready)));
        return cluster;
    }
}
