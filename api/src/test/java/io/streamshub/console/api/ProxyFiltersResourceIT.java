package io.streamshub.console.api;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import jakarta.inject.Inject;
import jakarta.inject.Named;
import jakarta.ws.rs.core.Response.Status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.fabric8.kubernetes.api.model.NamespaceBuilder;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.informers.SharedIndexInformer;
import io.kroxylicious.kubernetes.api.v1alpha1.KafkaProtocolFilter;
import io.kroxylicious.kubernetes.api.v1alpha1.KafkaProtocolFilterBuilder;
import io.kroxylicious.kubernetes.api.v1alpha1.VirtualKafkaCluster;
import io.kroxylicious.kubernetes.api.v1alpha1.VirtualKafkaClusterBuilder;
import io.quarkus.test.common.http.TestHTTPEndpoint;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.streamshub.console.api.model.kafkaproxy.ProxyFilter;
import io.streamshub.console.api.support.Holder;
import io.streamshub.console.kafka.systemtest.KroxyliciousFiltersTestProfile;

import static io.streamshub.console.test.TestHelper.whenRequesting;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;

@QuarkusTest
@TestHTTPEndpoint(ProxyFiltersResource.class)
@TestProfile(KroxyliciousFiltersTestProfile.class)
class ProxyFiltersResourceIT {

    static final String NAMESPACE = "filters-ns";
    static final String VKC_NAME = "filters-vkc";
    static final String CLUSTER_ID = "filters-virtual-id";
    static final String PLAIN_CLUSTER_ID = "filters-plain-id";
    static final String FILTER_A = "a";
    static final String FILTER_B = "b";
    static final String FILTER_C = "c";
    static final String TYPE_A = "Authorization";
    static final String TYPE_B = "io.example.CustomFilter";
    static final String TYPE_C = "SaslInspection";
    static final Map<String, List<String>> CONFIG_TEMPLATE = Map.of("rules", List.of("allow"));

    @Inject
    KubernetesClient client;

    @Inject
    @Named("VirtualKafkaClusterInformer")
    Holder<SharedIndexInformer<VirtualKafkaCluster>> vkcInformer;

    @BeforeEach
    void setup() {
        if (client.namespaces().withName(NAMESPACE).get() == null) {
            client.resource(new NamespaceBuilder()
                    .withNewMetadata()
                        .withName(NAMESPACE)
                    .endMetadata()
                    .build()).create();
        }

        client.resources(VirtualKafkaCluster.class).inNamespace(NAMESPACE).delete();
        client.resources(KafkaProtocolFilter.class).inNamespace(NAMESPACE).delete();

        await().atMost(Duration.ofSeconds(10)).until(() -> vkcInformer.get().getStore().list().stream()
                .noneMatch(v -> NAMESPACE.equals(v.getMetadata().getNamespace())));
    }

    @Test
    void testChain() {
        createFilter(FILTER_A, TYPE_A);
        createFilter(FILTER_B, TYPE_B);
        createFilter(FILTER_C, TYPE_C);
        createVkc(FILTER_A, FILTER_B, FILTER_C);

        whenRequesting(req -> req.get("", CLUSTER_ID))
            .assertThat()
            .statusCode(is(Status.OK.getStatusCode()))
            .body("data.attributes.name", contains(FILTER_A, FILTER_B, FILTER_C))
            .body("data.attributes.filterType", contains(TYPE_A, TYPE_B, TYPE_C))
            .body("data.id", contains(
                    ProxyFilter.id(NAMESPACE, FILTER_A),
                    ProxyFilter.id(NAMESPACE, FILTER_B),
                    ProxyFilter.id(NAMESPACE, FILTER_C)))
            .body("data.attributes.manifest", everyItem(nullValue()))
            .body("data.type", everyItem(is("kafkaProxyFilters")));
    }

    @Test
    void testChainWithManifests() {
        createFilter(FILTER_A, TYPE_A);
        createFilter(FILTER_B, TYPE_B);
        createFilter(FILTER_C, TYPE_C);
        createVkc(FILTER_A, FILTER_B, FILTER_C);

        whenRequesting(req -> req.queryParam("fields[kafkaProxyFilters]", "name,filterType,manifest").get("", CLUSTER_ID))
            .assertThat()
            .statusCode(is(Status.OK.getStatusCode()))
            .body("data.attributes.manifest.spec.configTemplate.rules", everyItem(contains("allow")))
            .body("data.attributes.manifest.status", everyItem(nullValue()))
            .body("data.attributes.manifest.metadata.managedFields", everyItem(nullValue()));
    }

    @Test
    void testMissingFilterKeepsItsPosition() {
        createFilter(FILTER_A, TYPE_A);
        createFilter(FILTER_C, TYPE_C);
        createVkc(FILTER_A, "missing", FILTER_C);

        whenRequesting(req -> req.get("", CLUSTER_ID))
            .assertThat()
            .statusCode(is(Status.OK.getStatusCode()))
            .body("data.size()", is(3))
            .body("data[1].attributes.name", is("missing"))
            .body("data[1].attributes.filterType.status", is("404"))
            .body("data[1].attributes.filterType.meta.type", is("error"));
    }

    @Test
    void testVkcWithoutFilterRefs() {
        createVkc();

        whenRequesting(req -> req.get("", CLUSTER_ID))
            .assertThat()
            .statusCode(is(Status.OK.getStatusCode()))
            .body("data", empty());
    }

    @Test
    void testDescribeIncludesManifestByDefault() {
        createFilter(FILTER_A, TYPE_A);
        createVkc(FILTER_A, FILTER_B, FILTER_C);

        whenRequesting(req -> req.get("{filterId}", CLUSTER_ID, ProxyFilter.id(NAMESPACE, FILTER_A)))
            .assertThat()
            .statusCode(is(Status.OK.getStatusCode()))
            .body("data.attributes.manifest.spec.type", is(TYPE_A));
    }

    @Test
    void testDescribeRejectsUnknownFilters() {
        createFilter(FILTER_A, TYPE_A);
        createFilter("unreferenced", TYPE_A);
        createVkc(FILTER_A, FILTER_B, FILTER_C);

        // Exists in the namespace but not referenced by the VKC
        whenRequesting(req -> req.get("{filterId}", CLUSTER_ID, ProxyFilter.id(NAMESPACE, "unreferenced")))
            .assertThat()
            .statusCode(is(Status.NOT_FOUND.getStatusCode()));

        // Another namespace
        whenRequesting(req -> req.get("{filterId}", CLUSTER_ID, ProxyFilter.id("default", FILTER_A)))
            .assertThat()
            .statusCode(is(Status.NOT_FOUND.getStatusCode()));

        // Malformed id
        whenRequesting(req -> req.get("{filterId}", CLUSTER_ID, "not-base64%"))
            .assertThat()
            .statusCode(is(Status.NOT_FOUND.getStatusCode()));
    }

    @Test
    void testNonVirtualAndUnknownClustersAreRejected() {
        createFilter(FILTER_A, TYPE_A);
        createVkc(FILTER_A, FILTER_B, FILTER_C);

        whenRequesting(req -> req.get("", PLAIN_CLUSTER_ID))
            .assertThat()
            .statusCode(is(Status.NOT_FOUND.getStatusCode()));

        whenRequesting(req -> req.get("{filterId}", PLAIN_CLUSTER_ID, ProxyFilter.id(NAMESPACE, FILTER_A)))
            .assertThat()
            .statusCode(is(Status.NOT_FOUND.getStatusCode()));

        whenRequesting(req -> req.get("", "unknown-cluster-id"))
            .assertThat()
            .statusCode(is(Status.NOT_FOUND.getStatusCode()));
    }

    @Test
    void testInvalidFieldsParameterIsRejected() {
        createFilter(FILTER_A, TYPE_A);
        createVkc(FILTER_A, FILTER_B, FILTER_C);

        whenRequesting(req -> req.queryParam("fields[kafkaProxyFilters]", "bogus").get("", CLUSTER_ID))
            .assertThat()
            .statusCode(is(Status.BAD_REQUEST.getStatusCode()))
            .body("errors.size()", equalTo(1));
    }

    private void createFilter(String name, String type) {
        var filter = new KafkaProtocolFilterBuilder()
                .withNewMetadata().withName(name).withNamespace(NAMESPACE).endMetadata()
                .withNewSpec()
                    .withType(type)
                    .withConfigTemplate(CONFIG_TEMPLATE)
                .endSpec()
                .build();

        client.resource(filter).serverSideApply();
    }

    private void createVkc(String... filterNames) {
        var builder = new VirtualKafkaClusterBuilder()
                .withNewMetadata().withName(VKC_NAME).withNamespace(NAMESPACE).endMetadata()
                .withNewSpec()
                    .withNewProxyRef().withName("test-proxy").endProxyRef()
                    .withNewTargetKafkaServiceRef().withName("test-service").endTargetKafkaServiceRef()
                    .addNewIngress().withNewIngressRef().withName("ing").endIngressRef().endIngress();

        for (String name : filterNames) {
            builder.addNewFilterRef().withName(name).endFilterRef();
        }

        client.resource(builder.endSpec().build()).serverSideApply();

        List<String> expected = List.of(filterNames);

        await().atMost(Duration.ofSeconds(10)).until(() -> {
            VirtualKafkaCluster vkc = vkcInformer.get().getStore()
                    .getByKey(NAMESPACE + "/" + VKC_NAME);
            return vkc != null && vkc.getSpec() != null
                    && Objects.equals(filterRefNames(vkc), expected);
        });
    }

    private static List<String> filterRefNames(VirtualKafkaCluster vkc) {
        var refs = vkc.getSpec().getFilterRefs();

        if (refs == null) {
            return List.of();
        }

        return refs.stream().map(ref -> ref.getName()).toList();
    }
}
