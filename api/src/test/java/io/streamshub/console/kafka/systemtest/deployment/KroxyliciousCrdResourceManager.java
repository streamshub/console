package io.streamshub.console.kafka.systemtest.deployment;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Collections;
import java.util.Map;

import io.fabric8.kubernetes.client.KubernetesClient;

/**
 * Installs the Kroxylicious {@code KafkaProxy} CRD needed by the application prior to the test
 * instance being started. Unlike {@link StrimziCrdResourceManager}, which synthesizes CRDs from
 * the Strimzi {@code @Crd} annotations, this manager applies the CRD YAML bundled in the
 * {@code kroxylicious-kubernetes-api} jar so the live schema matches the compiled model.
 */
public class KroxyliciousCrdResourceManager extends CrdResourceManagerBase {

    private static final String CRD_RESOURCE = "/META-INF/fabric8/kafkaproxies.kroxylicious.io-v1.yml";

    @Override
    public Map<String, String> start() {
        KubernetesClient k8s = buildClient();

        try (InputStream crdStream = getClass().getResourceAsStream(CRD_RESOURCE)) {
            if (crdStream == null) {
                throw new IllegalStateException("KafkaProxy CRD not found on classpath: " + CRD_RESOURCE);
            }
            k8s.load(crdStream).items()
                .forEach(crd -> k8s.resource(crd).serverSideApply());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }

        return Collections.emptyMap();
    }
}
