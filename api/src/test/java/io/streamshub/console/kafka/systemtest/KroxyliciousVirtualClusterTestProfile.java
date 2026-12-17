package io.streamshub.console.kafka.systemtest;

import java.util.Collections;
import java.util.List;
import java.util.Map;

import io.streamshub.console.kafka.systemtest.deployment.KafkaResourceManager;
import io.streamshub.console.kafka.systemtest.deployment.KroxyliciousCrdResourceManager;
import io.streamshub.console.kafka.systemtest.deployment.StrimziCrdResourceManager;

import io.quarkus.test.junit.QuarkusTestProfile;

/**
 * Profile for the virtual cluster detail ITs. Four configured clusters (two
 * virtual, one of them without a VirtualKafkaCluster, and a Strimzi-kind
 * target), plus the Kroxylicious and Strimzi CRDs and a real Kafka broker in
 * the dev-services Kubernetes API: describe needs a working admin client. A
 * separate profile from {@link KroxyliciousFiltersTestProfile} because the
 * cluster set differs, and from the marking profile because the broker runs
 * here. No Keycloak or Apicurio is started.
 */
public class KroxyliciousVirtualClusterTestProfile implements QuarkusTestProfile {

    @Override
    public List<TestResourceEntry> testResources() {
        return List.of(new TestResourceEntry(KroxyliciousCrdResourceManager.class, Collections.emptyMap(), true),
                new TestResourceEntry(StrimziCrdResourceManager.class, Collections.emptyMap(), true),
                new TestResourceEntry(KafkaResourceManager.class, Collections.emptyMap(), true));
    }

    @Override
    public Map<String, String> getConfigOverrides() {
        return Map.of(
                "console.config-path", getClass().getResource("/config-vkcdetails.yaml").getPath(),
                // Roles are bound to the ANONYMOUS principal at runtime by the authz IT;
                // the permission cache must not pin the startup snapshot
                "console.security.cache-permissions", "false");
    }
}
