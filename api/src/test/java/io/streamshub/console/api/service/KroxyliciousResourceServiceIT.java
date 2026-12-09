package io.streamshub.console.api.service;

import java.time.Duration;
import java.util.Map;

import jakarta.inject.Inject;
import jakarta.inject.Named;

import org.apache.kafka.clients.CommonClientConfigs;
import org.apache.kafka.clients.admin.Admin;
import org.junit.jupiter.api.Test;

import io.streamshub.console.api.support.Holder;
import io.streamshub.console.api.support.KafkaContext;
import io.streamshub.console.config.ClusterKind;
import io.streamshub.console.config.KafkaClusterConfig;
import io.streamshub.console.kafka.systemtest.KroxyliciousCrdTestProfile;

import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.informers.SharedIndexInformer;
import io.fabric8.kubernetes.client.informers.cache.Cache;
import io.kroxylicious.kubernetes.api.v1alpha1.VirtualKafkaCluster;
import io.kroxylicious.kubernetes.api.v1alpha1.VirtualKafkaClusterBuilder;
import io.kroxylicious.kubernetes.api.v1alpha1.VirtualKafkaClusterStatusBuilder;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@QuarkusTest
@TestProfile(KroxyliciousCrdTestProfile.class)
class KroxyliciousResourceServiceIT {

    @Inject
    KubernetesClient client;

    @Inject
    @Named("VirtualKafkaClusterInformer")
    Holder<SharedIndexInformer<VirtualKafkaCluster>> vkcInformer;

    @Inject
    KroxyliciousResourceService kroxyliciousResourceService;

    @Test
    void informerPicksUpCreatedVirtualKafkaCluster() {
        var vkc = new VirtualKafkaClusterBuilder()
                .withNewMetadata().withName("test-vkc").withNamespace("default").endMetadata()
                .withNewSpec()
                    .withNewProxyRef().withName("test-proxy").endProxyRef()
                    .withNewTargetKafkaServiceRef().withName("test-service").endTargetKafkaServiceRef()
                    .addNewIngress().withNewIngressRef().withName("test-ingress").endIngressRef().endIngress()
                .endSpec()
                .build();

        client.resource(vkc).create();

        await().atMost(Duration.ofSeconds(10)).until(() ->
                vkcInformer.get().getStore().list().stream()
                        .anyMatch(v -> Cache.metaNamespaceKeyFunc(v).equals(Cache.metaNamespaceKeyFunc(vkc))));
    }

    @Test
    void resolveVirtualKafkaClusterFindsByExplicitKindAndNamespaceName() {
        var vkc = new VirtualKafkaClusterBuilder()
                .withNewMetadata().withName("explicit-vkc").withNamespace("default").endMetadata()
                .withNewSpec()
                    .withNewProxyRef().withName("test-proxy").endProxyRef()
                    .withNewTargetKafkaServiceRef().withName("test-service").endTargetKafkaServiceRef()
                    .addNewIngress().withNewIngressRef().withName("test-ingress").endIngressRef().endIngress()
                .endSpec()
                .build();

        client.resource(vkc).create();

        await().atMost(Duration.ofSeconds(10)).until(() ->
                vkcInformer.get().getStore().list().stream()
                        .anyMatch(v -> Cache.metaNamespaceKeyFunc(v).equals(Cache.metaNamespaceKeyFunc(vkc))));

        var config = new KafkaClusterConfig();
        config.setName("explicit-vkc");
        config.setNamespace("default");
        config.setKind(ClusterKind.KROXYLICIOUS_VIRTUAL_KAFKA_CLUSTER);

        var context = new KafkaContext(config, null, Map.of(Admin.class, Map.of()), null);
        var resolved = kroxyliciousResourceService.resolveVirtualKafkaCluster(context);

        assertTrue(resolved.isPresent());
        assertEquals("explicit-vkc", resolved.get().getMetadata().getName());
    }

    @Test
    void resolveVirtualKafkaClusterPicksDeterministicCandidateWhenAmbiguous() {
        createVkcWithStatusBootstrap("ambiguous", "shared-bootstrap.ns.svc:9092");
        createVkcWithStatusBootstrap("ambiguous-other", "shared-bootstrap.ns.svc:9092");

        await().atMost(Duration.ofSeconds(10)).until(() ->
                vkcInformer.get().getStore().list().stream()
                        .filter(v -> v.getMetadata().getName().startsWith("ambiguous"))
                        .count() == 2);

        var config = new KafkaClusterConfig();
        config.setName("ambiguous-cluster");
        config.setNamespace("default");

        var context = new KafkaContext(config, null,
                Map.of(Admin.class, Map.of(CommonClientConfigs.BOOTSTRAP_SERVERS_CONFIG, "shared-bootstrap.ns.svc:9092")),
                null);

        var resolved = kroxyliciousResourceService.resolveVirtualKafkaCluster(context);

        // Both virtual clusters report the same bootstrap address - the candidate
        // ordered first by namespace/name is picked deterministically. The
        // warn-once behavior for the ambiguity is covered by
        // KroxyliciousResourceServiceTest.testAmbiguousMatchWarnsOnceUntilTheCandidateSetChanges
        assertTrue(resolved.isPresent());
        assertEquals("ambiguous", resolved.get().getMetadata().getName());
    }

    private void createVkcWithStatusBootstrap(String name, String bootstrapServer) {
        var vkc = new VirtualKafkaClusterBuilder()
                .withNewMetadata().withName(name).withNamespace("default").endMetadata()
                .withNewSpec()
                    .withNewProxyRef().withName("test-proxy").endProxyRef()
                    .withNewTargetKafkaServiceRef().withName("test-service").endTargetKafkaServiceRef()
                    .addNewIngress().withNewIngressRef().withName("test-ingress").endIngressRef().endIngress()
                .endSpec()
                .build();

        var created = client.resource(vkc).create();
        created.setStatus(new VirtualKafkaClusterStatusBuilder()
                .addNewIngress().withName("test-ingress").withBootstrapServer(bootstrapServer).endIngress()
                .build());
        client.resource(created).updateStatus();
    }

    @Test
    void resolveVirtualKafkaClusterReturnsEmptyWhenExplicitKindNotFound() {
        var config = new KafkaClusterConfig();
        config.setName("does-not-exist");
        config.setNamespace("default");
        config.setKind(ClusterKind.KROXYLICIOUS_VIRTUAL_KAFKA_CLUSTER);

        var context = new KafkaContext(config, null, Map.of(Admin.class, Map.of()), null);
        assertTrue(kroxyliciousResourceService.resolveVirtualKafkaCluster(context).isEmpty());
    }
}
