package io.streamshub.console.kafka.systemtest;

import java.util.Collections;
import java.util.List;
import java.util.Map;

import io.streamshub.console.kafka.systemtest.deployment.KroxyliciousCrdResourceManager;
import io.streamshub.console.kafka.systemtest.deployment.StrimziCrdResourceManager;

import io.quarkus.test.junit.QuarkusTestProfile;

/**
 * Minimal profile for the virtual cluster filter ITs. Two configured clusters (one
 * resolving directly to a VirtualKafkaCluster by explicit kind, one that is never
 * virtual), plus the Kroxylicious and Strimzi CRDs in the dev-services Kubernetes
 * API. A separate profile from {@link KroxyliciousMarkingTestProfile}, because
 * adding clusters to {@code config-vkcmarking.yaml} would break
 * {@code KafkaClustersAutoMarkingIT} (it asserts exactly 3 clusters). No Kafka
 * broker, Apicurio, or Keycloak is started.
 */
public class KroxyliciousFiltersTestProfile implements QuarkusTestProfile {

    @Override
    public List<TestResourceEntry> testResources() {
        return List.of(new TestResourceEntry(KroxyliciousCrdResourceManager.class, Collections.emptyMap(), true),
                new TestResourceEntry(StrimziCrdResourceManager.class, Collections.emptyMap(), true));
    }

    @Override
    public Map<String, String> getConfigOverrides() {
        return Map.of(
                "console.config-path", getClass().getResource("/config-vkcfilters.yaml").getPath(),
                // Roles are bound to the ANONYMOUS principal at runtime by the authz IT;
                // the permission cache must not pin the startup snapshot
                "console.security.cache-permissions", "false");
    }
}
