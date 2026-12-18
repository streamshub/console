package io.streamshub.console.api;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;

import jakarta.inject.Inject;
import jakarta.inject.Named;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.streamshub.console.api.support.Holder;
import io.streamshub.console.api.support.KafkaContext;
import io.streamshub.console.kafka.systemtest.KroxyliciousMarkingTestProfile;

import io.fabric8.kubernetes.api.model.NamespaceBuilder;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.informers.SharedIndexInformer;
import io.fabric8.kubernetes.client.informers.cache.Cache;
import io.kroxylicious.kubernetes.api.v1alpha1.VirtualKafkaCluster;
import io.kroxylicious.kubernetes.api.v1alpha1.VirtualKafkaClusterBuilder;
import io.quarkus.test.common.http.TestHTTPEndpoint;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.strimzi.api.kafka.model.kafka.Kafka;
import io.strimzi.api.kafka.model.kafka.KafkaBuilder;
import io.strimzi.api.kafka.model.kafka.listener.KafkaListenerType;

import static io.streamshub.console.test.TestHelper.whenRequesting;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;

@QuarkusTest
@TestHTTPEndpoint(KafkaClustersResource.class)
@TestProfile(KroxyliciousMarkingTestProfile.class)
class KafkaClustersAutoMarkingIT {

    static final String EXPLICIT_KIND_CLUSTER_ID = "marking-explicit-kind-id";
    static final String EXPLICIT_KIND_BOOTSTRAP = "localhost:59991";
    static final String NO_KIND_CLUSTER_ID = "marking-no-kind-id";
    static final String NO_KIND_BOOTSTRAP = "localhost:59992";
    static final String NO_KIND_NO_NS_CLUSTER_ID = "marking-no-kind-no-namespace-id";
    static final String NO_KIND_NO_NS_BOOTSTRAP = "localhost:59993";
    static final String FALLBACK_NAMESPACE = "kroxy-ns";

    @Inject
    KubernetesClient client;

    @Inject
    Map<String, KafkaContext> configuredContexts;

    @Inject
    @Named("VirtualKafkaClusterInformer")
    Holder<SharedIndexInformer<VirtualKafkaCluster>> vkcInformer;

    @Inject
    @Named("KafkaInformer")
    Holder<SharedIndexInformer<Kafka>> kafkaInformer;

    @BeforeEach
    void setup() {
        client.resources(VirtualKafkaCluster.class).inAnyNamespace().delete();
        await().atMost(Duration.ofSeconds(10)).until(() -> vkcInformer.get().getStore().list().isEmpty());
        await().atMost(Duration.ofSeconds(10)).until(() -> configuredContexts.size() == 3);

        // Kafka resources are deliberately not deleted here - deleting one that
        // matches a configured cluster removes that cluster's KafkaContext until
        // the application restarts. The collision tests re-apply theirs, and no
        // other test depends on their presence.
    }

    @Test
    void configuredClusterIsMarkedVirtualWhenBootstrapMatchesAnAcceptedVkc() {
        createAcceptedVkc(NO_KIND_BOOTSTRAP, "default");

        whenRequesting(req -> req.queryParam("fields[kafkas]", "name,kind,clusterType").get())
            .assertThat()
            .statusCode(200)
            .body("data.find { it.id == '" + NO_KIND_CLUSTER_ID + "' }.meta.kind", is("virtualkafkaclusters.kroxylicious.io"))
            .body("data.find { it.id == '" + NO_KIND_CLUSTER_ID + "' }.attributes.kind", is("virtualkafkaclusters.kroxylicious.io"))
            .body("data.find { it.id == '" + NO_KIND_CLUSTER_ID + "' }.attributes.clusterType", is("virtual"));
    }

    @Test
    void configuredClusterIsNotMarkedWhenNoVkcMatches() {
        whenRequesting(req -> req.queryParam("fields[kafkas]", "name,kind,clusterType").get())
            .assertThat()
            .statusCode(200)
            .body("data.find { it.id == '" + NO_KIND_CLUSTER_ID + "' }.meta", not(hasKey("kind")))
            .body("data.find { it.id == '" + NO_KIND_CLUSTER_ID + "' }.attributes", not(hasKey("kind")))
            .body("data.find { it.id == '" + NO_KIND_CLUSTER_ID + "' }.attributes.clusterType", is("kafka"));
    }

    @Test
    void explicitlyConfiguredKindIsNeverOverridden() {
        createAcceptedVkc(EXPLICIT_KIND_BOOTSTRAP, "default");

        whenRequesting(req -> req.queryParam("fields[kafkas]", "name,kind,clusterType").get())
            .assertThat()
            .statusCode(200)
            .body("data.find { it.id == '" + EXPLICIT_KIND_CLUSTER_ID + "' }.meta.kind", is("kafkas.kafka.strimzi.io"))
            .body("data.find { it.id == '" + EXPLICIT_KIND_CLUSTER_ID + "' }.attributes.kind", is("kafkas.kafka.strimzi.io"))
            .body("data.find { it.id == '" + EXPLICIT_KIND_CLUSTER_ID + "' }.attributes.clusterType", is("kafka"));
    }

    @Test
    void clustersCanBeSortedByClusterType() {
        createAcceptedVkc(NO_KIND_NO_NS_BOOTSTRAP, FALLBACK_NAMESPACE);

        // `kafka` sorts before `virtual`
        whenRequesting(req -> req
                .queryParam("sort", "clusterType,name")
                .queryParam("fields[kafkas]", "name,clusterType")
                .get())
            .assertThat()
            .statusCode(200)
            .body("data.id", contains(EXPLICIT_KIND_CLUSTER_ID, NO_KIND_CLUSTER_ID, NO_KIND_NO_NS_CLUSTER_ID));

        whenRequesting(req -> req
                .queryParam("sort", "-clusterType,name")
                .queryParam("fields[kafkas]", "name,clusterType")
                .get())
            .assertThat()
            .statusCode(200)
            .body("data.id", contains(NO_KIND_NO_NS_CLUSTER_ID, EXPLICIT_KIND_CLUSTER_ID, NO_KIND_CLUSTER_ID));
    }

    @Test
    void clustersSortedByClusterTypeCanBePaged() {
        createAcceptedVkc(NO_KIND_NO_NS_BOOTSTRAP, FALLBACK_NAMESPACE);

        // `virtual` sorts first when descending, so the first page's cursor carries `virtual`
        String firstPageCursor = whenRequesting(req -> req
                .queryParam("sort", "-clusterType,name")
                .queryParam("page[size]", 1)
                .queryParam("fields[kafkas]", "name")
                .get())
            .assertThat()
            .statusCode(200)
            .body("data.id", contains(NO_KIND_NO_NS_CLUSTER_ID))
            .extract()
            .path("data[0].meta.page.cursor");

        // Without restoring clusterType from the cursor, this page would be empty
        whenRequesting(req -> req
                .queryParam("sort", "-clusterType,name")
                .queryParam("page[size]", 1)
                .queryParam("page[after]", firstPageCursor)
                .queryParam("fields[kafkas]", "name")
                .get())
            .assertThat()
            .statusCode(200)
            .body("data.id", contains(EXPLICIT_KIND_CLUSTER_ID));
    }

    @Test
    void virtualClusterWithoutConfiguredNamespaceFallsBackToVkcNamespace() {
        createAcceptedVkc(NO_KIND_NO_NS_BOOTSTRAP, FALLBACK_NAMESPACE);

        whenRequesting(req -> req.queryParam("fields[kafkas]", "name,namespace").get())
            .assertThat()
            .statusCode(200)
            .body("data.find { it.id == '" + NO_KIND_NO_NS_CLUSTER_ID + "' }.meta.kind", is("virtualkafkaclusters.kroxylicious.io"))
            .body("data.find { it.id == '" + NO_KIND_NO_NS_CLUSTER_ID + "' }.attributes.namespace", is(FALLBACK_NAMESPACE));
    }

    @Test
    void virtualClusterWithConfiguredNamespaceKeepsIt() {
        createAcceptedVkc(NO_KIND_BOOTSTRAP, FALLBACK_NAMESPACE);

        whenRequesting(req -> req.queryParam("fields[kafkas]", "name,namespace").get())
            .assertThat()
            .statusCode(200)
            .body("data.find { it.id == '" + NO_KIND_CLUSTER_ID + "' }.meta.kind", is("virtualkafkaclusters.kroxylicious.io"))
            .body("data.find { it.id == '" + NO_KIND_CLUSTER_ID + "' }.attributes.namespace", is("default"));
    }

    @Test
    void typeFilterReturnsOnlyMarkedVirtualClusters() {
        // Before the matching VKC exists, the cluster is unmarked and therefore `kafka`
        whenRequesting(req -> req
                .queryParam("filter[clusterType]", "eq,virtual")
                .queryParam("fields[kafkas]", "name")
                .get())
            .assertThat()
            .statusCode(200)
            .body("data.find { it.id == '" + NO_KIND_NO_NS_CLUSTER_ID + "' }", nullValue());

        createAcceptedVkc(NO_KIND_NO_NS_BOOTSTRAP, FALLBACK_NAMESPACE);

        whenRequesting(req -> req
                .queryParam("filter[clusterType]", "eq,virtual")
                .queryParam("fields[kafkas]", "name,namespace")
                .get())
            .assertThat()
            .statusCode(200)
            .body("data.find { it.id == '" + NO_KIND_NO_NS_CLUSTER_ID + "' }.attributes.namespace", is(FALLBACK_NAMESPACE))
            .body("data.find { it.id == '" + EXPLICIT_KIND_CLUSTER_ID + "' }", nullValue());
    }

    @Test
    void typeFilterKafkaExcludesMarkedVirtualClusters() {
        createAcceptedVkc(NO_KIND_NO_NS_BOOTSTRAP, FALLBACK_NAMESPACE);

        whenRequesting(req -> req
                .queryParam("filter[clusterType]", "eq,kafka")
                .queryParam("fields[kafkas]", "name")
                .get())
            .assertThat()
            .statusCode(200)
            .body("data.find { it.id == '" + EXPLICIT_KIND_CLUSTER_ID + "' }", not(nullValue()))
            .body("data.find { it.id == '" + NO_KIND_CLUSTER_ID + "' }", not(nullValue()))
            .body("data.find { it.id == '" + NO_KIND_NO_NS_CLUSTER_ID + "' }", nullValue());
    }

    @Test
    void typeFilterInOperatorMatchesAllTypes() {
        whenRequesting(req -> req
                .queryParam("filter[clusterType]", "in,kafka,virtual")
                .queryParam("fields[kafkas]", "name")
                .get())
            .assertThat()
            .statusCode(200)
            .body("data.size()", is(3))
            .body("data.id", containsInAnyOrder(EXPLICIT_KIND_CLUSTER_ID, NO_KIND_CLUSTER_ID, NO_KIND_NO_NS_CLUSTER_ID));
    }

    @Test
    void typeAndNamespaceFiltersComposeWithNameFilter() {
        createAcceptedVkc(NO_KIND_NO_NS_BOOTSTRAP, FALLBACK_NAMESPACE);

        whenRequesting(req -> req
                .queryParam("filter[clusterType]", "eq,virtual")
                .queryParam("filter[namespace]", "eq," + FALLBACK_NAMESPACE)
                .queryParam("fields[kafkas]", "name")
                .get())
            .assertThat()
            .statusCode(200)
            .body("data.id", contains(NO_KIND_NO_NS_CLUSTER_ID));

        whenRequesting(req -> req
                .queryParam("filter[name]", "eq,marking-no-kind-no-namespace")
                .queryParam("filter[clusterType]", "eq,virtual")
                .queryParam("fields[kafkas]", "name")
                .get())
            .assertThat()
            .statusCode(200)
            .body("data.id", contains(NO_KIND_NO_NS_CLUSTER_ID));
    }

    @Test
    void derivedNamespaceIsNotMatchedToStrimziKafkaResources() {
        // A Kafka resource sharing the derived namespace and the configured name
        // must not be associated with the cluster
        createKafkaResource("marking-no-kind-no-namespace", FALLBACK_NAMESPACE, "collision-kafka-cr-id");
        createAcceptedVkc(NO_KIND_NO_NS_BOOTSTRAP, FALLBACK_NAMESPACE);

        whenRequesting(req -> req.queryParam("fields[kafkas]", "name,namespace").get())
            .assertThat()
            .statusCode(200)
            .body("data.find { it.id == '" + NO_KIND_NO_NS_CLUSTER_ID + "' }.meta.kind", is("virtualkafkaclusters.kroxylicious.io"))
            .body("data.find { it.id == '" + NO_KIND_NO_NS_CLUSTER_ID + "' }.attributes.namespace", is(FALLBACK_NAMESPACE))
            .body("data.find { it.id == '" + NO_KIND_NO_NS_CLUSTER_ID + "' }.meta.managed", is(false));
    }

    @Test
    void configuredNamespaceStillResolvesStrimziKafkaResources() {
        // A configured namespace still identifies a potential Kafka resource,
        // even when the cluster is automatically marked virtual
        createKafkaResource("marking-no-kind", "default", "configured-ns-kafka-cr-id");
        createAcceptedVkc(NO_KIND_BOOTSTRAP, FALLBACK_NAMESPACE);

        whenRequesting(req -> req.queryParam("fields[kafkas]", "name,namespace").get())
            .assertThat()
            .statusCode(200)
            .body("data.find { it.id == '" + NO_KIND_CLUSTER_ID + "' }.meta.kind", is("virtualkafkaclusters.kroxylicious.io"))
            .body("data.find { it.id == '" + NO_KIND_CLUSTER_ID + "' }.attributes.namespace", is("default"))
            .body("data.find { it.id == '" + NO_KIND_CLUSTER_ID + "' }.meta.managed", is(true));
    }

    @Test
    void explicitKindVirtualClusterStillMergesStrimziKafkaResource() {
        // Explicitly-configured kinds keep the existing resource lookup behavior
        createKafkaResource("marking-explicit-kind", "default", "explicit-kind-kafka-cr-id");

        whenRequesting(req -> req.queryParam("fields[kafkas]", "name,namespace").get())
            .assertThat()
            .statusCode(200)
            .body("data.find { it.id == '" + EXPLICIT_KIND_CLUSTER_ID + "' }.meta.managed", is(true));
    }

    private void createKafkaResource(String name, String namespace, String clusterId) {
        var kafka = new KafkaBuilder()
                .withNewMetadata().withName(name).withNamespace(namespace).endMetadata()
                .withNewSpec()
                    .withNewKafka()
                        .addNewListener()
                            .withName("listener0")
                            .withType(KafkaListenerType.INTERNAL)
                        .endListener()
                    .endKafka()
                .endSpec()
                .withNewStatus()
                    .withClusterId(clusterId)
                .endStatus()
                .build();

        // TestHelper.apply pattern - server-side apply, then patch the status
        // separately (the CRD declares the status subresource). Creation is
        // idempotent, so a resource left by an earlier test is re-applied.
        var kafkaResource = client.resource(kafka);
        kafkaResource.serverSideApply();
        kafkaResource.patchStatus();

        await().atMost(Duration.ofSeconds(10)).until(() ->
                kafkaInformer.get().getStore().list().stream()
                        .anyMatch(k -> Cache.namespaceKeyFunc(namespace, name)
                                .equals(Cache.metaNamespaceKeyFunc(k))));
    }

    private void createAcceptedVkc(String bootstrapServer, String namespace) {
        // The devservices Kubernetes API server requires the namespace to exist -
        // default always does, other namespaces must be created first
        if (client.namespaces().withName(namespace).get() == null) {
            client.resource(new NamespaceBuilder()
                    .withNewMetadata()
                        .withName(namespace)
                    .endMetadata()
                    .build()).create();
        }

        var vkc = new VirtualKafkaClusterBuilder()
                .withNewMetadata().withName("vkc-" + UUID.randomUUID().toString().substring(0, 8)).withNamespace(namespace).endMetadata()
                .withNewSpec()
                    .withNewProxyRef().withName("test-proxy").endProxyRef()
                    .withNewTargetKafkaServiceRef().withName("test-service").endTargetKafkaServiceRef()
                    .addNewIngress().withNewIngressRef().withName("ing").endIngressRef().endIngress()
                .endSpec()
                .withNewStatus()
                    .addNewIngress().withName("ing").withBootstrapServer(bootstrapServer).endIngress()
                .endStatus()
                .build();

        var created = client.resource(vkc).create();
        created.setStatus(vkc.getStatus());
        created = client.resource(created).updateStatus();
        var createdWithStatus = created;

        await().atMost(Duration.ofSeconds(10)).until(() ->
                vkcInformer.get().getStore().list().stream()
                        .filter(v -> Cache.metaNamespaceKeyFunc(v).equals(Cache.metaNamespaceKeyFunc(createdWithStatus)))
                        .anyMatch(v -> v.getStatus() != null && v.getStatus().getIngresses() != null));
    }
}
