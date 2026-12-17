package io.streamshub.console.kafka.systemtest.deployment;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import io.fabric8.kubernetes.client.KubernetesClient;

/**
 * Installs the Kroxylicious CRDs needed by the application prior to the test
 * instance being started. Unlike {@link StrimziCrdResourceManager}, which synthesizes CRDs from
 * the Strimzi {@code @Crd} annotations, this manager applies the CRD YAMLs bundled in the
 * {@code kroxylicious-kubernetes-api} jar so the live schema matches the compiled model.
 */
public class KroxyliciousCrdResourceManager extends CrdResourceManagerBase {

    private static final List<String> CRD_RESOURCES = List.of(
            "/META-INF/fabric8/kafkaproxies.kroxylicious.io-v1.yml",
            "/META-INF/fabric8/virtualkafkaclusters.kroxylicious.io-v1.yml",
            "/META-INF/fabric8/kafkaprotocolfilters.kroxylicious.io-v1.yml",
            "/META-INF/fabric8/kafkaservices.kroxylicious.io-v1.yml");

    @Override
    public Map<String, String> start() {
        KubernetesClient k8s = buildClient();

        for (String crdResource : CRD_RESOURCES) {
            try (InputStream crdStream = getClass().getResourceAsStream(crdResource)) {
                if (crdStream == null) {
                    throw new IllegalStateException("CRD not found on classpath: " + crdResource);
                }
                k8s.load(crdStream).items()
                    .forEach(crd -> k8s.resource(crd).serverSideApply());
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        return Collections.emptyMap();
    }
}
