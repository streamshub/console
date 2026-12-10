package io.streamshub.console.kafka.systemtest;

import java.util.Collections;
import java.util.List;
import java.util.Map;

import io.streamshub.console.kafka.systemtest.deployment.KroxyliciousCrdResourceManager;
import io.streamshub.console.kafka.systemtest.deployment.StrimziCrdResourceManager;

import io.quarkus.test.junit.QuarkusTestProfile;

/**
 * Minimal profile for the auto-marking ITs. Three configured clusters (one with
 * an explicit {@code kind}, one without, one without a namespace), plus the
 * Kroxylicious and Strimzi CRDs in the dev-services Kubernetes API. The Strimzi
 * CRDs let tests create Kafka resources, to verify that a namespace derived
 * from a VirtualKafkaCluster is not used to associate a cluster with an
 * unrelated Kafka resource. Unlike {@link TestPlainProfile}, no Kafka broker,
 * Apicurio, or Keycloak is started.
 */
public class KroxyliciousMarkingTestProfile implements QuarkusTestProfile {

    @Override
    public List<TestResourceEntry> testResources() {
        return List.of(new TestResourceEntry(KroxyliciousCrdResourceManager.class, Collections.emptyMap(), true),
                new TestResourceEntry(StrimziCrdResourceManager.class, Collections.emptyMap(), true));
    }

    @Override
    public Map<String, String> getConfigOverrides() {
        return Map.of("console.config-path", getClass().getResource("/config-vkcmarking.yaml").getPath());
    }
}
