package io.streamshub.console.api;

import java.util.List;
import java.util.Map;

import jakarta.inject.Inject;
import jakarta.inject.Named;

import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.informers.SharedIndexInformer;
import io.kroxylicious.kubernetes.api.common.Condition.Status;
import io.kroxylicious.kubernetes.api.common.Condition.Type;
import io.kroxylicious.kubernetes.api.common.Protocol;
import io.kroxylicious.kubernetes.api.v1alpha1.KafkaProxy;
import io.kroxylicious.kubernetes.api.v1alpha1.KafkaService;
import io.quarkus.test.common.http.TestHTTPEndpoint;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.streamshub.console.api.support.Holder;
import io.streamshub.console.api.support.KafkaContext;
import io.streamshub.console.kafka.systemtest.KroxyliciousVirtualClusterTestProfile;
import io.streamshub.console.kafka.systemtest.utils.VirtualClusterFixtures;

import static io.streamshub.console.test.TestHelper.whenRequesting;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;

/**
 * Covers the virtual cluster data on the cluster endpoints: status from the
 * VirtualKafkaCluster's conditions plus the managing KafkaProxy's ready
 * replicas, the pass-through conditions, the gateways, and the target
 * clusters matched from the targeted KafkaService.
 */
@QuarkusTest
@TestHTTPEndpoint(KafkaClustersResource.class)
@TestProfile(KroxyliciousVirtualClusterTestProfile.class)
class KafkaClustersVirtualClusterIT {

    static final String NAMESPACE = "vcdetails-ns";
    static final String OTHER_NAMESPACE = "vcdetails-other";
    static final String MARKED_ID = "vc-marked-id";
    static final String EXPLICIT_ID = "vc-explicit-id";
    static final String MISSING_ID = "vc-missing-id";
    static final String TARGET_ID = "target-kafka-id";

    @Inject
    KubernetesClient client;

    @Inject
    Map<String, KafkaContext> kafkaContexts;

    @Inject
    @Named("VirtualKafkaClusterInformer")
    Holder<SharedIndexInformer<io.kroxylicious.kubernetes.api.v1alpha1.VirtualKafkaCluster>> vkcInformer;

    @ConfigProperty(name = "console.test.external-bootstrap")
    String externalBootstrap;

    VirtualClusterFixtures fixtures;

    @BeforeEach
    void setup() {
        fixtures = new VirtualClusterFixtures(client, vkcInformer, kafkaContexts);

        fixtures.ensureNamespace(NAMESPACE);
        fixtures.ensureNamespace(OTHER_NAMESPACE);
        fixtures.deleteKroxyliciousResources(NAMESPACE, OTHER_NAMESPACE);
        fixtures.strimziKafka(NAMESPACE, "target-kafka", "target-kafka-cr-id", TARGET_ID);

        var accepted = List.of(
                VirtualClusterFixtures.condition(Type.Accepted, Status.TRUE),
                VirtualClusterFixtures.condition(Type.ResolvedRefs, Status.TRUE));

        fixtures.vkc(NAMESPACE, "vc-marked", "proxy-a", "svc-ref", accepted, List.of(
                VirtualClusterFixtures.statusIngress("cluster-ip", Protocol.TCP, externalBootstrap),
                VirtualClusterFixtures.statusIngress("load-balancer", Protocol.TLS, null)));
        fixtures.proxy(NAMESPACE, "proxy-a", 1);

        fixtures.vkc(OTHER_NAMESPACE, "vc-explicit", "proxy-b", "svc-bootstrap", accepted, List.of(
                VirtualClusterFixtures.statusIngress("cluster-ip", Protocol.TCP, "vc-explicit-bootstrap.vcdetails-other.svc:9292")));
        fixtures.proxy(OTHER_NAMESPACE, "proxy-b", 1);

        fixtures.kafkaService(NAMESPACE, "svc-ref", "target-kafka", null, null);
        fixtures.kafkaService(OTHER_NAMESPACE, "svc-bootstrap", "elsewhere", null, externalBootstrap);
    }

    @Test
    void testReadyClusterShowsVkcConditionsAndGateways() {
        whenRequesting(req -> req.queryParam("fields[kafkas]", "name,status,conditions,gateways").get())
            .assertThat()
            .statusCode(200)
            .body("data.find { it.id == '" + MARKED_ID + "' }.attributes.status", is("Ready"))
            .body("data.find { it.id == '" + MARKED_ID + "' }.attributes.conditions.type",
                    contains("Accepted", "ResolvedRefs"))
            .body("data.find { it.id == '" + MARKED_ID + "' }.attributes.conditions.status", everyItem(is("True")))
            .body("data.find { it.id == '" + MARKED_ID + "' }.attributes.conditions.lastTransitionTime",
                    everyItem(is("2026-12-17T10:00:00Z")))
            .body("data.find { it.id == '" + MARKED_ID + "' }.attributes.gateways.name",
                    contains("cluster-ip", "load-balancer"))
            .body("data.find { it.id == '" + MARKED_ID + "' }.attributes.gateways.protocol", contains("TCP", "TLS"))
            .body("data.find { it.id == '" + MARKED_ID + "' }.attributes.gateways.bootstrapServer",
                    contains(externalBootstrap, null));
    }

    @Test
    void testExplicitKindOutsideAutodiscoveryNamespacesReadsItsProxy() {
        // proxy-b lives in a namespace the autodiscovery namespaces do not include,
        // so a Ready status here proves the per-request `get` of the KafkaProxy
        whenRequesting(req -> req.queryParam("fields[kafkas]", "name,status").get())
            .assertThat()
            .statusCode(200)
            .body("data.find { it.id == '" + EXPLICIT_ID + "' }.attributes.status", is("Ready"));
    }

    @Test
    void testNotReadyWhenProxyHasNoReadyReplicasOrIsMissing() {
        fixtures.proxy(NAMESPACE, "proxy-a", 0);

        whenRequesting(req -> req.queryParam("fields[kafkas]", "name,status").get())
            .assertThat()
            .statusCode(200)
            .body("data.find { it.id == '" + MARKED_ID + "' }.attributes.status", is("NotReady"));

        client.resources(KafkaProxy.class).inNamespace(NAMESPACE).withName("proxy-a").delete();

        whenRequesting(req -> req.queryParam("fields[kafkas]", "name,status").get())
            .assertThat()
            .statusCode(200)
            .body("data.find { it.id == '" + MARKED_ID + "' }.attributes.status", is("NotReady"));
    }

    @Test
    void testNotAcceptedConditionIsPassedThroughUnchanged() {
        fixtures.vkc(NAMESPACE, "vc-marked", "proxy-a", "svc-ref",
                List.of(
                        VirtualClusterFixtures.condition(Type.Accepted, Status.FALSE, "Conflict", "ingress conflict"),
                        VirtualClusterFixtures.condition(Type.ResolvedRefs, Status.TRUE)),
                List.of(VirtualClusterFixtures.statusIngress("cluster-ip", Protocol.TCP, externalBootstrap)));

        whenRequesting(req -> req.queryParam("fields[kafkas]", "name,status,conditions").get())
            .assertThat()
            .statusCode(200)
            .body("data.find { it.id == '" + MARKED_ID + "' }.attributes.status", is("NotReady"))
            .body("data.find { it.id == '" + MARKED_ID + "' }.attributes.conditions.find { it.type == 'Accepted' }.status",
                    is("False"))
            .body("data.find { it.id == '" + MARKED_ID + "' }.attributes.conditions.find { it.type == 'Accepted' }.reason",
                    is("Conflict"))
            .body("data.find { it.id == '" + MARKED_ID + "' }.attributes.conditions.find { it.type == 'Accepted' }.message",
                    is("ingress conflict"));
    }

    @Test
    void testClusterWithoutVkcHasNoStatusAndOneExplanatoryCondition() {
        whenRequesting(req -> req.queryParam("fields[kafkas]", "name,status,conditions,gateways").get())
            .assertThat()
            .statusCode(200)
            .body("data.find { it.id == '" + MISSING_ID + "' }.attributes.status", nullValue())
            .body("data.find { it.id == '" + MISSING_ID + "' }.attributes.conditions.size()", is(1))
            .body("data.find { it.id == '" + MISSING_ID + "' }.attributes.conditions[0].type",
                    is("VirtualKafkaClusterResolved"))
            .body("data.find { it.id == '" + MISSING_ID + "' }.attributes.conditions[0].status", is("False"))
            .body("data.find { it.id == '" + MISSING_ID + "' }.attributes.conditions[0].reason",
                    is("VirtualKafkaClusterNotFound"))
            .body("data.find { it.id == '" + MISSING_ID + "' }.attributes.conditions[0].message",
                    is("No VirtualKafkaCluster vcdetails-ns/vc-missing exists; a virtual cluster must be configured"
                            + " with the name and namespace of its VirtualKafkaCluster"))
            .body("data.find { it.id == '" + MISSING_ID + "' }.attributes.gateways", nullValue());
    }

    @Test
    void testGatewaysEmptyWhenVkcReportsNoIngresses() {
        fixtures.vkc(OTHER_NAMESPACE, "vc-explicit", "proxy-b", "svc-bootstrap",
                List.of(
                        VirtualClusterFixtures.condition(Type.Accepted, Status.TRUE),
                        VirtualClusterFixtures.condition(Type.ResolvedRefs, Status.TRUE)),
                List.of());

        whenRequesting(req -> req.queryParam("fields[kafkas]", "name,gateways").get())
            .assertThat()
            .statusCode(200)
            .body("data.find { it.id == '" + EXPLICIT_ID + "' }.attributes.gateways.size()", is(0));
    }

    @Test
    void testNonVirtualClusterHasNoGateways() {
        whenRequesting(req -> req.queryParam("fields[kafkas]", "name,gateways").get())
            .assertThat()
            .statusCode(200)
            .body("data.find { it.id == '" + TARGET_ID + "' }.attributes.gateways", nullValue());
    }

    @Test
    void testGatewaysNotInDefaultListFields() {
        whenRequesting(req -> req.get())
            .assertThat()
            .statusCode(200)
            .body("data.find { it.id == '" + MARKED_ID + "' }.attributes", not(hasKey("gateways")))
            .body("data.find { it.id == '" + MARKED_ID + "' }.attributes.status", is("Ready"));
    }

    @Test
    void testTargetClustersNotAcceptedOnListEndpoint() {
        whenRequesting(req -> req.queryParam("fields[kafkas]", "name,targetClusters").get())
            .assertThat()
            .statusCode(400);
    }

    @Test
    void testDescribeDefaultsIncludeGatewaysAndTargetClusters() {
        whenRequesting(req -> req.get("{clusterId}", MARKED_ID))
            .assertThat()
            .statusCode(200)
            .body("data.attributes.gateways.name", contains("cluster-ip", "load-balancer"))
            .body("data.attributes.targetClusters.size()", is(1))
            .body("data.attributes.targetClusters[0].namespace", is(NAMESPACE))
            .body("data.attributes.targetClusters[0].name", is("svc-ref"))
            .body("data.attributes.targetClusters[0].clusterId", is(TARGET_ID));
    }

    @Test
    void testTargetClusterMatchedThroughStatusBootstrap() {
        // svc-bootstrap references a Kafka no cluster is backed by, so the match
        // falls back to the status bootstrap address; the virtual clusters sharing
        // that address are skipped
        whenRequesting(req -> req.queryParam("fields[kafkas]", "name,targetClusters").get("{clusterId}", EXPLICIT_ID))
            .assertThat()
            .statusCode(200)
            .body("data.attributes.targetClusters[0].namespace", is(OTHER_NAMESPACE))
            .body("data.attributes.targetClusters[0].name", is("svc-bootstrap"))
            .body("data.attributes.targetClusters[0].clusterId", is(TARGET_ID));
    }

    @Test
    void testTargetClusterNullWhenKafkaServiceMatchesNoCluster() {
        fixtures.kafkaService(OTHER_NAMESPACE, "svc-bootstrap", null, "elsewhere.example.com:9092", null);

        whenRequesting(req -> req.queryParam("fields[kafkas]", "name,targetClusters").get("{clusterId}", EXPLICIT_ID))
            .assertThat()
            .statusCode(200)
            .body("data.attributes.targetClusters[0].clusterId", nullValue());
    }

    @Test
    void testDeletedKafkaServiceGivesNullClusterId() {
        client.resources(KafkaService.class).inNamespace(NAMESPACE).withName("svc-ref").delete();

        whenRequesting(req -> req.queryParam("fields[kafkas]", "name,targetClusters").get("{clusterId}", MARKED_ID))
            .assertThat()
            .statusCode(200)
            .body("data.attributes.targetClusters[0].namespace", is(NAMESPACE))
            .body("data.attributes.targetClusters[0].name", is("svc-ref"))
            .body("data.attributes.targetClusters[0].clusterId", nullValue());
    }

    @Test
    void testDescribeClusterWithoutVkcHasNoVirtualData() {
        whenRequesting(req -> req.get("{clusterId}", MISSING_ID))
            .assertThat()
            .statusCode(200)
            .body("data.attributes.status", nullValue())
            .body("data.attributes.gateways", nullValue())
            .body("data.attributes.targetClusters", nullValue());
    }

    @Test
    void testTargetClustersNullForNonVirtualDescribe() {
        whenRequesting(req -> req.queryParam("fields[kafkas]", "name,targetClusters").get("{clusterId}", TARGET_ID))
            .assertThat()
            .statusCode(200)
            .body("data.attributes.targetClusters", nullValue());
    }
}
