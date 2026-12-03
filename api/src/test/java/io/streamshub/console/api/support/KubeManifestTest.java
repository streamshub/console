package io.streamshub.console.api.support;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;

import io.fabric8.kubernetes.api.model.ManagedFieldsEntryBuilder;
import io.fabric8.kubernetes.api.model.ObjectMeta;
import io.fabric8.kubernetes.api.model.ObjectMetaBuilder;
import io.fabric8.kubernetes.api.model.OwnerReferenceBuilder;
import io.kroxylicious.kubernetes.api.v1alpha1.KafkaProxy;
import io.kroxylicious.kubernetes.api.v1alpha1.KafkaProxySpec;
import io.kroxylicious.kubernetes.api.v1alpha1.KafkaProxyStatus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KubeManifestTest {

    private KafkaProxy buildProxy() {
        ObjectMeta metadata = new ObjectMetaBuilder()
                .withName("my-proxy")
                .withNamespace("prod")
                // user-authored content that must be kept
                .addToLabels("app", "kroxylicious")
                .addToAnnotations("example.io/note", "keep-me")
                .addToAnnotations(KubeManifest.LAST_APPLIED_CONFIG, "{\"spec\":{}}")
                .withFinalizers("example.io/finalizer")
                .withOwnerReferences(new OwnerReferenceBuilder()
                        .withApiVersion("v1")
                        .withKind("ConfigMap")
                        .withName("owner")
                        .withUid("owner-uid")
                        .build())
                // server-managed noise that must be stripped
                .withResourceVersion("12345")
                .withUid("abc-123")
                .withGeneration(7L)
                .withCreationTimestamp("2026-12-02T00:00:00Z")
                .withDeletionTimestamp("2026-12-03T00:00:00Z")
                .withDeletionGracePeriodSeconds(30L)
                .withManagedFields(new ManagedFieldsEntryBuilder()
                        .withManager("kubectl")
                        .withOperation("Apply")
                        .build())
                .build();

        KafkaProxySpec spec = new KafkaProxySpec();
        spec.setReplicas(3);

        KafkaProxyStatus status = new KafkaProxyStatus();
        status.setReplicas(3);

        KafkaProxy proxy = new KafkaProxy();
        proxy.setMetadata(metadata);
        proxy.setSpec(spec);
        proxy.setStatus(status);
        return proxy;
    }

    @Test
    void testStripsServerManagedNoise() {
        JsonNode manifest = KubeManifest.clean(buildProxy());
        JsonNode metadata = manifest.get("metadata");

        for (String noise : KubeManifest.METADATA_NOISE) {
            assertFalse(metadata.has(noise), "expected metadata." + noise + " to be stripped");
        }
        assertFalse(metadata.get("annotations").has(KubeManifest.LAST_APPLIED_CONFIG),
                "expected last-applied-configuration annotation to be stripped");
    }

    @Test
    void testStripsStatus() {
        JsonNode manifest = KubeManifest.clean(buildProxy());
        assertFalse(manifest.has("status"), "expected status subresource to be stripped");
    }

    @Test
    void testKeepsUserAuthoredContent() {
        JsonNode manifest = KubeManifest.clean(buildProxy());
        JsonNode metadata = manifest.get("metadata");

        assertEquals("my-proxy", metadata.get("name").asText());
        assertEquals("prod", metadata.get("namespace").asText());
        assertEquals("kroxylicious", metadata.get("labels").get("app").asText());
        assertEquals("keep-me", metadata.get("annotations").get("example.io/note").asText());
        assertEquals("example.io/finalizer", metadata.get("finalizers").get(0).asText());
        assertEquals("owner", metadata.get("ownerReferences").get(0).get("name").asText());
        // spec is user-authored and must survive
        assertEquals(3, manifest.get("spec").get("replicas").asInt());
    }

    @Test
    void testDropsAnnotationsObjectWhenOnlyLastAppliedPresent() {
        ObjectMeta metadata = new ObjectMetaBuilder()
                .withName("bare")
                .withNamespace("prod")
                .addToAnnotations(KubeManifest.LAST_APPLIED_CONFIG, "{}")
                .build();
        KafkaProxy proxy = new KafkaProxy();
        proxy.setMetadata(metadata);

        JsonNode manifest = KubeManifest.clean(proxy);
        assertFalse(manifest.get("metadata").has("annotations"),
                "expected empty annotations object to be removed");
    }

    @Test
    void testManifestIncludesApiVersionAndKind() {
        JsonNode manifest = KubeManifest.clean(buildProxy());
        assertTrue(manifest.hasNonNull("apiVersion"), "expected apiVersion to be present");
        assertEquals("KafkaProxy", manifest.get("kind").asText());
    }
}
