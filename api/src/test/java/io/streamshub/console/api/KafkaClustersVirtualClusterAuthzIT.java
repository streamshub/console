package io.streamshub.console.api;

import java.util.List;
import java.util.Map;

import jakarta.inject.Inject;
import jakarta.inject.Named;

import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.informers.SharedIndexInformer;
import io.kroxylicious.kubernetes.api.common.Condition.Status;
import io.kroxylicious.kubernetes.api.common.Condition.Type;
import io.kroxylicious.kubernetes.api.common.Protocol;
import io.quarkus.test.common.http.TestHTTPEndpoint;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.streamshub.console.api.support.Holder;
import io.streamshub.console.api.support.KafkaContext;
import io.streamshub.console.config.ConsoleConfig;
import io.streamshub.console.config.security.GlobalSecurityConfigBuilder;
import io.streamshub.console.config.security.Privilege;
import io.streamshub.console.kafka.systemtest.KroxyliciousVirtualClusterTestProfile;
import io.streamshub.console.kafka.systemtest.utils.VirtualClusterFixtures;

import static io.streamshub.console.test.TestHelper.whenRequesting;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;

/**
 * Covers the target-cluster permission gate: the user viewing a virtual cluster
 * sees the entry's KafkaService reference, but the link to the console cluster
 * behind it appears only when the same user may view that cluster.
 */
@QuarkusTest
@TestHTTPEndpoint(KafkaClustersResource.class)
@TestProfile(KroxyliciousVirtualClusterTestProfile.class)
class KafkaClustersVirtualClusterAuthzIT {

    static final String NAMESPACE = "vcdetails-ns";
    static final String OTHER_NAMESPACE = "vcdetails-other";
    static final String MARKED_ID = "vc-marked-id";
    static final String TARGET_ID = "target-kafka-id";

    @Inject
    KubernetesClient client;

    @Inject
    ConsoleConfig consoleConfig;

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
        consoleConfig.clearSecurity();

        fixtures = new VirtualClusterFixtures(client, vkcInformer, kafkaContexts);

        fixtures.ensureNamespace(NAMESPACE);
        fixtures.ensureNamespace(OTHER_NAMESPACE);
        fixtures.deleteKroxyliciousResources(NAMESPACE, OTHER_NAMESPACE);
        fixtures.strimziKafka(NAMESPACE, "target-kafka", "target-kafka-cr-id", TARGET_ID);

        fixtures.vkc(NAMESPACE, "vc-marked", "proxy-a", "svc-ref",
                List.of(
                        VirtualClusterFixtures.condition(Type.Accepted, Status.TRUE),
                        VirtualClusterFixtures.condition(Type.ResolvedRefs, Status.TRUE)),
                List.of(VirtualClusterFixtures.statusIngress("cluster-ip", Protocol.TCP, externalBootstrap)));
        fixtures.proxy(NAMESPACE, "proxy-a", 1);

        fixtures.vkc(OTHER_NAMESPACE, "vc-explicit", "proxy-b", "svc-bootstrap",
                List.of(
                        VirtualClusterFixtures.condition(Type.Accepted, Status.TRUE),
                        VirtualClusterFixtures.condition(Type.ResolvedRefs, Status.TRUE)),
                List.of(VirtualClusterFixtures.statusIngress("cluster-ip", Protocol.TCP,
                        "vc-explicit-bootstrap.vcdetails-other.svc:9292")));
        fixtures.proxy(OTHER_NAMESPACE, "proxy-b", 1);

        fixtures.kafkaService(NAMESPACE, "svc-ref", "target-kafka", null, null);
        fixtures.kafkaService(OTHER_NAMESPACE, "svc-bootstrap", "elsewhere", null, externalBootstrap);
    }

    @AfterEach
    void tearDown() {
        consoleConfig.clearSecurity();
    }

    @Test
    void testTargetHiddenWithoutAccessToTheTargetCluster() {
        consoleConfig.setSecurity(new GlobalSecurityConfigBuilder()
                .addNewRole()
                    .withName("limited")
                    .addNewRule()
                        .withResources("kafkas")
                        .withPrivileges(Privilege.GET, Privilege.LIST)
                        .withResourceNames("vc-marked")
                    .endRule()
                .endRole()
                .addNewSubject()
                    // ANONYMOUS is a special subject name for unauthenticated requests
                    .withInclude("ANONYMOUS")
                    .withRoleNames("limited")
                .endSubject()
            .build());

        whenRequesting(req -> req.queryParam("fields[kafkas]", "name,targetClusters").get("{clusterId}", MARKED_ID))
            .assertThat()
            .statusCode(200)
            .body("data.attributes.targetClusters.size()", is(1))
            .body("data.attributes.targetClusters[0].namespace", is(NAMESPACE))
            .body("data.attributes.targetClusters[0].name", is("svc-ref"))
            .body("data.attributes.targetClusters[0].clusterId", nullValue());
    }

    @Test
    void testTargetLinkedWhenBothClustersAreViewable() {
        consoleConfig.setSecurity(new GlobalSecurityConfigBuilder()
                .addNewRole()
                    .withName("limited")
                    .addNewRule()
                        .withResources("kafkas")
                        .withPrivileges(Privilege.GET, Privilege.LIST)
                        .withResourceNames("vc-marked", "target-kafka")
                    .endRule()
                .endRole()
                .addNewSubject()
                    .withInclude("ANONYMOUS")
                    .withRoleNames("limited")
                .endSubject()
            .build());

        whenRequesting(req -> req.queryParam("fields[kafkas]", "name,targetClusters").get("{clusterId}", MARKED_ID))
            .assertThat()
            .statusCode(200)
            .body("data.attributes.targetClusters[0].clusterId", is(TARGET_ID));
    }

    @Test
    void testGetPrivilegeIsRequiredForTheTargetLink() {
        // LIST on the target is not enough: the link requires GET
        consoleConfig.setSecurity(new GlobalSecurityConfigBuilder()
                .addNewRole()
                    .withName("limited")
                    .addNewRule()
                        .withResources("kafkas")
                        .withPrivileges(Privilege.GET, Privilege.LIST)
                        .withResourceNames("vc-marked")
                    .endRule()
                    .addNewRule()
                        .withResources("kafkas")
                        .withPrivileges(Privilege.LIST)
                        .withResourceNames("target-kafka")
                    .endRule()
                .endRole()
                .addNewSubject()
                    .withInclude("ANONYMOUS")
                    .withRoleNames("limited")
                .endSubject()
            .build());

        whenRequesting(req -> req.queryParam("fields[kafkas]", "name,targetClusters").get("{clusterId}", MARKED_ID))
            .assertThat()
            .statusCode(200)
            .body("data.attributes.targetClusters[0].clusterId", nullValue());
    }
}
