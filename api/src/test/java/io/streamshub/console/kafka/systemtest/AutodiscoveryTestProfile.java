package io.streamshub.console.kafka.systemtest;

import java.util.Collections;
import java.util.List;
import java.util.Map;

import io.streamshub.console.kafka.systemtest.deployment.KroxyliciousCrdResourceManager;
import io.streamshub.console.kafka.systemtest.deployment.StrimziCrdResourceManager;

import io.quarkus.test.junit.QuarkusTestProfile;

/**
 * Base profile for the KafkaProxy autodiscovery integration tests. Installs the Strimzi and
 * Kroxylicious CRDs against the devservices Kubernetes API and points the console at a
 * per-scenario configuration file (which sets {@code autodiscovery.namespaces}). Subclasses
 * supply the config resource that distinguishes the scenario (all-namespaces, scoped, off).
 */
public abstract class AutodiscoveryTestProfile implements QuarkusTestProfile {

    protected abstract String configResource();

    @Override
    public List<TestResourceEntry> testResources() {
        return List.of(
                new TestResourceEntry(StrimziCrdResourceManager.class, Collections.emptyMap(), true),
                new TestResourceEntry(KroxyliciousCrdResourceManager.class, Collections.emptyMap(), true));
    }

    @Override
    public Map<String, String> getConfigOverrides() {
        return Map.of(
                "console.config-path", getClass().getResource(configResource()).getPath(),
                "console.security.cache-permissions", "false",
                "quarkus.quinoa", "true",
                "quarkus.quinoa.dev-server", "false");
    }
}
