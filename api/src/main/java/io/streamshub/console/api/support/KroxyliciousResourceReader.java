package io.streamshub.console.api.support;

import io.fabric8.kubernetes.api.model.HasMetadata;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.kroxylicious.kubernetes.api.v1alpha1.KafkaProxy;
import io.kroxylicious.kubernetes.api.v1alpha1.KafkaService;

/**
 * Reads single Kroxylicious resources from the Kubernetes API with one {@code get}
 * each. Never lists or watches, and caches nothing: the virtual cluster endpoints read
 * a cluster's managing KafkaProxy and its target KafkaService only when a request needs them.
 */
public class KroxyliciousResourceReader {

    private final KubernetesClient client;

    public KroxyliciousResourceReader(KubernetesClient client) {
        this.client = client;
    }

    public Result<KafkaProxy> kafkaProxy(String namespace, String name) {
        return get(KafkaProxy.class, namespace, name);
    }

    public Result<KafkaService> kafkaService(String namespace, String name) {
        return get(KafkaService.class, namespace, name);
    }

    private <T extends HasMetadata> Result<T> get(Class<T> type, String namespace, String name) {
        try {
            T resource = client.resources(type).inNamespace(namespace).withName(name).get();
            return resource == null ? new NotFound<>() : new Found<>(resource);
        } catch (RuntimeException e) {
            return new Failed<>(e);
        }
    }

    public sealed interface Result<T> permits Found, NotFound, Failed {
    }

    public record Found<T>(T resource) implements Result<T> {
    }

    public record NotFound<T>() implements Result<T> {
    }

    public record Failed<T>(RuntimeException cause) implements Result<T> {
    }
}
