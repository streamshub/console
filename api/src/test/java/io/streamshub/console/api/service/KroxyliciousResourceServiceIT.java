package io.streamshub.console.api.service;

import java.time.Duration;

import jakarta.inject.Inject;
import jakarta.inject.Named;

import org.junit.jupiter.api.Test;

import io.streamshub.console.api.support.Holder;
import io.streamshub.console.config.ClusterKind;
import io.streamshub.console.config.KafkaClusterConfig;
import io.streamshub.console.kafka.systemtest.KroxyliciousCrdTestProfile;

import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.informers.SharedIndexInformer;
import io.fabric8.kubernetes.client.informers.cache.Cache;
import io.kroxylicious.kubernetes.api.v1alpha1.VirtualKafkaCluster;
import io.kroxylicious.kubernetes.api.v1alpha1.VirtualKafkaClusterBuilder;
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

        var resolved = kroxyliciousResourceService.resolveVirtualKafkaCluster(config);

        assertTrue(resolved.isPresent());
        assertEquals("explicit-vkc", resolved.get().getMetadata().getName());
    }

    @Test
    void resolveVirtualKafkaClusterReturnsEmptyWhenExplicitKindNotFound() {
        var config = new KafkaClusterConfig();
        config.setName("does-not-exist");
        config.setNamespace("default");
        config.setKind(ClusterKind.KROXYLICIOUS_VIRTUAL_KAFKA_CLUSTER);

        assertTrue(kroxyliciousResourceService.resolveVirtualKafkaCluster(config).isEmpty());
    }
}
