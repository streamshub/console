package io.streamshub.console.kafka.systemtest.utils;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

import io.fabric8.kubernetes.api.model.NamespaceBuilder;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.informers.SharedIndexInformer;
import io.fabric8.kubernetes.client.informers.cache.Cache;
import io.kroxylicious.kubernetes.api.common.ConditionBuilder;
import io.kroxylicious.kubernetes.api.common.Protocol;
import io.kroxylicious.kubernetes.api.v1alpha1.KafkaProxy;
import io.kroxylicious.kubernetes.api.v1alpha1.KafkaProxyBuilder;
import io.kroxylicious.kubernetes.api.v1alpha1.KafkaService;
import io.kroxylicious.kubernetes.api.v1alpha1.KafkaServiceBuilder;
import io.kroxylicious.kubernetes.api.v1alpha1.VirtualKafkaCluster;
import io.kroxylicious.kubernetes.api.v1alpha1.VirtualKafkaClusterBuilder;
import io.kroxylicious.kubernetes.api.v1alpha1.VirtualKafkaClusterStatusBuilder;
import io.kroxylicious.kubernetes.api.v1alpha1.virtualkafkaclusterstatus.Ingresses;
import io.strimzi.api.kafka.model.kafka.KafkaBuilder;
import io.strimzi.api.kafka.model.kafka.listener.KafkaListenerType;
import io.streamshub.console.api.support.Holder;
import io.streamshub.console.api.support.KafkaContext;

import static org.awaitility.Awaitility.await;

/**
 * Creates the Kroxylicious and Strimzi resources the virtual cluster detail ITs need:
 * VirtualKafkaClusters carrying a status, KafkaProxies with ready replicas,
 * KafkaServices with a strimziKafkaRef or bootstrap servers, and the Strimzi Kafka
 * backing the configured target cluster. Creation is idempotent: each method first
 * removes an earlier resource of the same name (waiting for the informer store where
 * the resource is served from one), so tests can re-create a resource with a
 * different status.
 */
public class VirtualClusterFixtures {

    public static final Instant TRANSITION_TIME = Instant.parse("2026-12-17T10:00:00Z");

    private final KubernetesClient client;
    private final Holder<SharedIndexInformer<VirtualKafkaCluster>> vkcInformer;
    private final Map<String, KafkaContext> kafkaContexts;

    public VirtualClusterFixtures(KubernetesClient client,
            Holder<SharedIndexInformer<VirtualKafkaCluster>> vkcInformer,
            Map<String, KafkaContext> kafkaContexts) {

        this.client = client;
        this.vkcInformer = vkcInformer;
        this.kafkaContexts = kafkaContexts;
    }

    public void ensureNamespace(String namespace) {
        if (client.namespaces().withName(namespace).get() == null) {
            client.resource(new NamespaceBuilder()
                    .withNewMetadata()
                        .withName(namespace)
                    .endMetadata()
                    .build()).create();
        }
    }

    /**
     * Delete every VirtualKafkaCluster, KafkaProxy and KafkaService in the given
     * namespaces, waiting for the VKC informer store to drop them so that no status
     * created by an earlier test leaks into the next one.
     */
    public void deleteKroxyliciousResources(String... namespaces) {
        for (String namespace : namespaces) {
            client.resources(VirtualKafkaCluster.class).inNamespace(namespace).delete();
            client.resources(KafkaProxy.class).inNamespace(namespace).delete();
            client.resources(KafkaService.class).inNamespace(namespace).delete();
        }

        var inScope = Set.of(namespaces);

        await().atMost(Duration.ofSeconds(10)).until(() -> vkcInformer.get().getStore().list().stream()
                .map(v -> v.getMetadata().getNamespace())
                .noneMatch(inScope::contains));
    }

    public static io.kroxylicious.kubernetes.api.common.Condition condition(
            io.kroxylicious.kubernetes.api.common.Condition.Type type,
            io.kroxylicious.kubernetes.api.common.Condition.Status status) {
        return condition(type, status, type.getValue(), "");
    }

    public static io.kroxylicious.kubernetes.api.common.Condition condition(
            io.kroxylicious.kubernetes.api.common.Condition.Type type,
            io.kroxylicious.kubernetes.api.common.Condition.Status status,
            String reason, String message) {
        return new ConditionBuilder()
                .withType(type)
                .withStatus(status)
                .withReason(reason)
                .withMessage(message)
                .withLastTransitionTime(TRANSITION_TIME)
                .withObservedGeneration(1L)
                .build();
    }

    public static Ingresses statusIngress(String name, Protocol protocol, String bootstrapServer) {
        return new io.kroxylicious.kubernetes.api.v1alpha1.virtualkafkaclusterstatus.IngressesBuilder()
                .withName(name)
                .withProtocol(protocol)
                .withBootstrapServer(bootstrapServer)
                .build();
    }

    /**
     * Create (replacing any earlier one) a VirtualKafkaCluster whose status carries
     * the given conditions and ingresses, and wait until the informer store serves
     * the status.
     */
    public VirtualKafkaCluster vkc(String namespace, String name, String proxyName, String serviceName,
            List<io.kroxylicious.kubernetes.api.common.Condition> conditions,
            List<Ingresses> statusIngresses) {

        client.resources(VirtualKafkaCluster.class).inNamespace(namespace).withName(name).delete();
        await().atMost(Duration.ofSeconds(10)).until(() ->
                vkcInformer.get().getStore().getByKey(Cache.namespaceKeyFunc(namespace, name)) == null);

        var vkc = new VirtualKafkaClusterBuilder()
                .withNewMetadata().withName(name).withNamespace(namespace).endMetadata()
                .withNewSpec()
                    .withNewProxyRef().withName(proxyName).endProxyRef()
                    .withNewTargetKafkaServiceRef().withName(serviceName).endTargetKafkaServiceRef()
                    .addNewIngress().withNewIngressRef().withName("cluster-ip").endIngressRef().endIngress()
                .endSpec()
                .build();

        var created = client.resource(vkc).create();

        var status = new VirtualKafkaClusterStatusBuilder()
                .withConditions(conditions)
                .withIngresses(statusIngresses)
                .build();
        created.setStatus(status);
        client.resource(created).updateStatus();

        await().atMost(Duration.ofSeconds(10)).until(() -> {
            var stored = vkcInformer.get().getStore().getByKey(Cache.namespaceKeyFunc(namespace, name));
            return stored != null && stored.getStatus() != null;
        });

        return created;
    }

    /**
     * Create (idempotently) a KafkaProxy with the given ready-replica count. Call
     * again with another count to update the status; pass {@code null} for a proxy
     * without a status.
     */
    public void proxy(String namespace, String name, Integer replicas) {
        var proxy = new KafkaProxyBuilder()
                .withNewMetadata().withName(name).withNamespace(namespace).endMetadata()
                .build();

        client.resource(proxy).serverSideApply();

        if (replicas != null) {
            var withStatus = new KafkaProxyBuilder()
                    .withNewMetadata().withName(name).withNamespace(namespace).endMetadata()
                    .withNewStatus().withReplicas(replicas).endStatus()
                    .build();

            client.resource(withStatus).patchStatus();
        }
    }

    /**
     * Create (replacing any earlier one, waiting for the deletion so no status from
     * an earlier version survives) a KafkaService whose spec has exactly one of a
     * strimziKafkaRef or bootstrap servers, optionally with a status bootstrap.
     */
    public void kafkaService(String namespace, String name, String strimziKafkaName,
            String specBootstrap, String statusBootstrap) {

        client.resources(KafkaService.class).inNamespace(namespace).withName(name).delete();
        await().atMost(Duration.ofSeconds(10)).until(() ->
                client.resources(KafkaService.class).inNamespace(namespace).withName(name).get() == null);

        var builder = new KafkaServiceBuilder()
                .withNewMetadata().withName(name).withNamespace(namespace).endMetadata();

        var spec = builder.withNewSpec();

        if (strimziKafkaName != null) {
            spec.withNewStrimziKafkaRef()
                        .withNewRef().withName(strimziKafkaName).endRef()
                        .withListenerName("plain")
                    .endStrimziKafkaRef();
        } else {
            spec.withBootstrapServers(specBootstrap);
        }

        spec.endSpec();
        client.resource(builder.build()).serverSideApply();

        if (statusBootstrap != null) {
            var withStatus = new KafkaServiceBuilder()
                    .withNewMetadata().withName(name).withNamespace(namespace).endMetadata()
                    .withNewStatus().withBootstrapServers(statusBootstrap).endStatus()
                    .build();

            client.resource(withStatus).patchStatus();
        }
    }

    /**
     * Create (idempotently) the Strimzi Kafka backing the configured target-kafka
     * cluster, and wait until the Kafka context is backed by it. Never delete it:
     * deleting a configured cluster's Kafka removes its context until restart.
     */
    public void strimziKafka(String namespace, String name, String clusterId, String contextId) {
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

        var kafkaResource = client.resource(kafka);
        kafkaResource.serverSideApply();
        kafkaResource.patchStatus();

        await().atMost(Duration.ofSeconds(10)).until(() -> kafkaContexts.get(contextId).resource() != null);
    }
}
