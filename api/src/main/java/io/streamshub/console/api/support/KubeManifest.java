package io.streamshub.console.api.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import io.fabric8.kubernetes.api.model.HasMetadata;
import io.fabric8.kubernetes.client.utils.KubernetesSerialization;

/**
 * Produces a "clean" JSON representation of a Kubernetes resource suitable for a
 * read-only "view configuration" display. The manifest is stripped of the fields
 * the API server adds or manages so that what remains looks like something a user
 * could have authored and applied themselves.
 *
 * <p>Only server-added noise is removed. Everything a user could legitimately set
 * -- labels, annotations (other than the {@code kubectl} last-applied snapshot),
 * owner references, finalizers, name, namespace and the entire {@code spec} -- is
 * retained. The whole {@code status} subresource is dropped, as it is never
 * user-authored.
 */
public final class KubeManifest {

    /**
     * Serializer configured for Kubernetes resources (handles the fabric8 model types,
     * {@code Quantity}, etc.). Thread-safe and reusable across invocations.
     */
    private static final KubernetesSerialization SERIALIZATION = new KubernetesSerialization();

    static final String LAST_APPLIED_CONFIG = "kubectl.kubernetes.io/last-applied-configuration";

    /**
     * Fields under {@code metadata} that are added or maintained by the API server
     * and are not part of a user-authored manifest.
     */
    static final String[] METADATA_NOISE = {
        "managedFields",
        "resourceVersion",
        "uid",
        "generation",
        "selfLink",
        "creationTimestamp",
        "deletionTimestamp",
        "deletionGracePeriodSeconds",
    };

    private KubeManifest() {
    }

    /**
     * Serialize the given resource to JSON and strip Kubernetes-managed noise.
     *
     * @param resource the resource to clean (must not be {@code null})
     * @return a JSON tree representing the resource as a user could have authored it
     */
    public static JsonNode clean(HasMetadata resource) {
        ObjectNode root = SERIALIZATION.convertValue(resource, ObjectNode.class);

        root.remove("status");

        if (root.get("metadata") instanceof ObjectNode metadata) {
            for (String field : METADATA_NOISE) {
                metadata.remove(field);
            }

            if (metadata.get("annotations") instanceof ObjectNode annotations) {
                annotations.remove(LAST_APPLIED_CONFIG);
                if (annotations.isEmpty()) {
                    metadata.remove("annotations");
                }
            }
        }

        return root;
    }
}
