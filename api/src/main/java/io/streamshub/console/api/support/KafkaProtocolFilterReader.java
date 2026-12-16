package io.streamshub.console.api.support;

import io.fabric8.kubernetes.api.model.GenericKubernetesResource;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.dsl.base.ResourceDefinitionContext;
import io.kroxylicious.kubernetes.api.v1alpha1.KafkaProtocolFilter;

/**
 * Reads a single {@code KafkaProtocolFilter} from the Kubernetes API as a generic
 * resource, one {@code get} per filter. The generic form is used so that fields added
 * to the filter schema by newer Kroxylicious versions cannot break the read. Filters
 * are never listed or watched, and are not cached: each filter is read only when the
 * virtual cluster's filters are viewed.
 */
public class KafkaProtocolFilterReader {

    static final ResourceDefinitionContext FILTER_CONTEXT =
            ResourceDefinitionContext.fromResourceType(KafkaProtocolFilter.class);

    private final KubernetesClient client;

    public KafkaProtocolFilterReader(KubernetesClient client) {
        this.client = client;
    }

    /**
     * Read the filter {@code name} from {@code namespace}.
     *
     * @param namespace the namespace of the KafkaProtocolFilter
     * @param name the name of the KafkaProtocolFilter
     * @return the read result: {@link Found} with the resource, {@link NotFound} when
     *         no such filter exists, or {@link Failed} carrying the read exception
     */
    public Result read(String namespace, String name) {
        try {
            GenericKubernetesResource resource = client.genericKubernetesResources(FILTER_CONTEXT)
                    .inNamespace(namespace)
                    .withName(name)
                    .get();
            return resource == null ? new NotFound() : new Found(resource);
        } catch (RuntimeException e) {
            return new Failed(e);
        }
    }

    public sealed interface Result permits Found, NotFound, Failed {
    }

    public record Found(GenericKubernetesResource resource) implements Result {
    }

    public record NotFound() implements Result {
    }

    public record Failed(RuntimeException cause) implements Result {
    }
}
