package io.streamshub.console.api.service;

import java.util.Optional;
import java.util.stream.Stream;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.inject.Named;

import org.apache.kafka.clients.CommonClientConfigs;

import io.streamshub.console.api.support.Holder;
import io.streamshub.console.api.support.VirtualKafkaClusterMatcher;
import io.streamshub.console.config.ClusterKind;
import io.streamshub.console.config.KafkaClusterConfig;

import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.informers.SharedIndexInformer;
import io.fabric8.kubernetes.client.informers.cache.Cache;
import io.kroxylicious.kubernetes.api.v1alpha1.VirtualKafkaCluster;

@ApplicationScoped
public class KroxyliciousResourceService {

    @Inject
    KubernetesClient k8s;

    @Inject
    @Named("VirtualKafkaClusterInformer")
    Holder<SharedIndexInformer<VirtualKafkaCluster>> virtualKafkaClusterInformer;

    public SharedIndexInformer<VirtualKafkaCluster> informVirtualKafkaClusters() {
        return k8s.resources(VirtualKafkaCluster.class).inAnyNamespace().inform();
    }

    /**
     * Resolves the {@link VirtualKafkaCluster} backing a configured Kafka cluster, if any.
     *
     * <ul>
     *   <li>{@code kind} explicitly {@code virtualkafkaclusters.kroxylicious.io} - looked up directly
     *       in the informer store using the configured namespace/name, which per
     *       {@code ref-virtual-kafka-clusters.adoc} identify the VKC resource itself.</li>
     *   <li>{@code kind} unset - matched against discovered VKCs by comparing the configured
     *       bootstrap servers with each VKC's reported ingresses.</li>
     *   <li>any other {@code kind} - not a virtual cluster.</li>
     * </ul>
     */
    public Optional<VirtualKafkaCluster> resolveVirtualKafkaCluster(KafkaClusterConfig config) {
        if (config.getKind() == ClusterKind.KROXYLICIOUS_VIRTUAL_KAFKA_CLUSTER) {
            return virtualKafkaClusterInformer.map(informer ->
                    informer.getStore().getByKey(Cache.namespaceKeyFunc(config.getNamespace(), config.getName())));
        }

        if (config.getKind() != null) {
            return Optional.empty();
        }

        String configuredBootstrapServers = config.getProperties().get(CommonClientConfigs.BOOTSTRAP_SERVERS_CONFIG);

        if (configuredBootstrapServers == null) {
            return Optional.empty();
        }

        return virtualKafkaClusterInformer.map(informer -> informer.getStore().list().stream())
                .orElseGet(Stream::empty)
                .filter(vkc -> VirtualKafkaClusterMatcher.matches(configuredBootstrapServers, vkc))
                .findFirst();
    }
}
